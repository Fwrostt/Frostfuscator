package dev.frost.obfuscator.transformer.flow;

import dev.frost.obfuscator.engine.ClassPool;
import dev.frost.obfuscator.remapper.MappingCollector;
import dev.frost.obfuscator.util.AccessHelper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.ParameterNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/**
 * Adds a hidden live predicate seed to closed-world private static call edges.
 *
 * <p>The rewrite is deliberately whole-plan transactional: target descriptors and every known
 * direct call site are staged on cloned methods, verified, and only then published together. The
 * seed is semantically inert until flow predicates consume it, so no decoder or runtime helper is
 * required. Methods exposed through metadata, handles, reflection-like strings, Kotlin metadata,
 * varargs, annotations, or unsupported legacy control flow never enter the plan.</p>
 */
final class InterproceduralPredicateSeedThreader {
    Result apply(ClassPool pool, MappingCollector mappings, Set<String> allowedOwners,
                 Policy policy, long seed) {
        if ((policy.probability() <= 0 && policy.minimumPerClass() <= 0)
                || policy.maximumPerClass() <= 0 || allowedOwners.isEmpty()) {
            return Result.unchanged();
        }

        List<ClassNode> classes = new ArrayList<>(pool.getClasses());
        ReferenceSurface references = referenceSurface(classes);
        SplittableRandom random = new SplittableRandom(seed ^ 0x7A17C0DEC0FFEE1L);
        Map<ClassNode, List<Candidate>> eligibleByOwner = new LinkedHashMap<>();
        Map<MethodRef, Candidate> allEligible = new LinkedHashMap<>();

        for (ClassNode owner : classes) {
            if (!allowedOwners.contains(owner.name) || unsafeOwner(owner)) continue;
            List<Candidate> eligible = new ArrayList<>();
            for (MethodNode method : owner.methods) {
                MethodRef ref = ref(owner.name, method);
                if (!eligible(owner, method, ref, references, mappings, policy)) continue;
                String threadedDescriptor = appendSeed(method.desc);
                if (owner.methods.stream().anyMatch(other -> other != method
                        && other.name.equals(method.name) && other.desc.equals(threadedDescriptor))) continue;
                Candidate candidate = new Candidate(method, threadedDescriptor, argumentSlots(method.desc));
                eligible.add(candidate);
                allEligible.put(ref, candidate);
            }
            if (!eligible.isEmpty()) eligibleByOwner.put(owner, eligible);
        }
        if (allEligible.isEmpty()) return Result.unchanged();

        // Only count candidates that can be updated as a closed-world transaction. Selecting the
        // per-class minimum before this check could let caller pruning silently reduce coverage to
        // zero, especially in the compact profile where the probabilistic rate is intentionally low.
        Map<MethodRef, List<CallOwner>> eligibleCallers = directCallers(classes, allEligible.keySet());
        eligibleByOwner.forEach((owner, eligible) -> eligible.removeIf(candidate -> {
            List<CallOwner> sites = eligibleCallers.get(ref(owner.name, candidate.method()));
            return sites == null || sites.isEmpty() || sites.stream().anyMatch(site ->
                    !allowedOwners.contains(site.owner().name) || legacy(site.method()));
        }));

        Map<MethodRef, Candidate> preliminary = new LinkedHashMap<>();
        for (Map.Entry<ClassNode, List<Candidate>> entry : eligibleByOwner.entrySet()) {
            ClassNode owner = entry.getKey();
            List<Candidate> eligible = entry.getValue();
            int selected = 0;
            for (Candidate candidate : eligible) {
                if (selected >= policy.maximumPerClass()) break;
                if (random.nextInt(100) >= policy.probability()) continue;
                preliminary.put(ref(owner.name, candidate.method()), candidate);
                selected++;
            }
            for (Candidate candidate : eligible) {
                if (selected >= policy.minimumPerClass() || selected >= policy.maximumPerClass()) break;
                MethodRef ref = ref(owner.name, candidate.method());
                if (preliminary.putIfAbsent(ref, candidate) == null) selected++;
            }
        }
        if (preliminary.isEmpty()) return Result.unchanged();

        // Rebuild against the final bounded selection so only affected call sites are staged.
        Map<MethodRef, List<CallOwner>> callers = directCallers(classes, preliminary.keySet());
        Set<MethodNode> affected = Collections.newSetFromMap(new IdentityHashMap<>());
        preliminary.values().forEach(candidate -> affected.add(candidate.method()));
        callers.values().forEach(sites -> sites.forEach(site -> affected.add(site.method())));

        Map<MethodNode, StagedMethod> staged = new IdentityHashMap<>();
        for (ClassNode owner : classes) {
            for (int index = 0; index < owner.methods.size(); index++) {
                MethodNode original = owner.methods.get(index);
                if (affected.contains(original)) {
                    staged.put(original, new StagedMethod(owner, index, original, copy(original)));
                }
            }
        }

        Map<MethodNode, Candidate> candidateByMethod = new IdentityHashMap<>();
        preliminary.values().forEach(candidate -> candidateByMethod.put(candidate.method(), candidate));
        for (Candidate candidate : preliminary.values()) {
            MethodNode output = staged.get(candidate.method()).output();
            output.desc = candidate.threadedDescriptor();
            output.maxLocals = Math.max(output.maxLocals, candidate.seedLocal() + 1);
            if (output.parameters != null) {
                output.parameters.add(new ParameterNode("$frost$seed", Opcodes.ACC_SYNTHETIC));
            }
        }

        long rewrittenCallsites = 0;
        for (StagedMethod item : staged.values()) {
            Candidate callerSeed = candidateByMethod.get(item.original());
            boolean changedCaller = false;
            int edge = 0;
            for (AbstractInsnNode instruction : item.output().instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC) {
                    continue;
                }
                Candidate target = preliminary.get(new MethodRef(call.owner, call.name, call.desc));
                if (target == null) continue;
                long edgeSeed = mix(seed, item.owner().name.hashCode(), item.original().name.hashCode(),
                        item.original().desc.hashCode(), edge++);
                item.output().instructions.insertBefore(call,
                        seedExpression(item.original(), callerSeed, edgeSeed));
                call.desc = target.threadedDescriptor();
                rewrittenCallsites++;
                changedCaller = true;
            }
            if (changedCaller) item.output().maxStack = safeAdd(item.output().maxStack, 3);
        }

        if (rewrittenCallsites == 0) return Result.unchanged();
        try {
            for (StagedMethod item : staged.values()) {
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(item.owner().name, item.output());
            }
        } catch (Exception verificationFailure) {
            return new Result(Map.of(), 0, 0, false,
                    "staged seed-threading verification failed: " + verificationFailure.getMessage());
        }

        Map<MethodNode, Integer> publishedSeeds = new IdentityHashMap<>();
        Set<String> dirtyOwners = new LinkedHashSet<>();
        for (StagedMethod item : staged.values()) {
            item.owner().methods.set(item.index(), item.output());
            dirtyOwners.add(item.owner().name);
            Candidate candidate = candidateByMethod.get(item.original());
            if (candidate != null) publishedSeeds.put(item.output(), candidate.seedLocal());
        }
        dirtyOwners.forEach(pool::markFramesDirty);
        return new Result(Collections.unmodifiableMap(publishedSeeds), publishedSeeds.size(),
                rewrittenCallsites, true, "");
    }

    private boolean eligible(ClassNode owner, MethodNode method, MethodRef ref,
                             ReferenceSurface references, MappingCollector mappings, Policy policy) {
        if (AccessHelper.isInitializer(method) || method.instructions == null
                || method.instructions.size() < policy.minimumInstructions()
                || method.instructions.size() > policy.maximumInstructions()) return false;
        int forbidden = Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE | Opcodes.ACC_SYNTHETIC
                | Opcodes.ACC_BRIDGE | Opcodes.ACC_VARARGS;
        if ((method.access & forbidden) != 0
                || !AccessHelper.isPrivate(method.access)
                || !AccessHelper.isStatic(method.access)) return false;
        if (method.signature != null || annotated(method) || legacy(method)) return false;
        if (mappings != null && mappings.isMethodPreserved(owner.name, method.name, method.desc)) return false;
        if (argumentSlots(method.desc) >= 254) return false;
        if (references.handles().contains(ref)
                || references.reflectionNames().contains(method.name)
                || references.methodTypes().contains(method.desc)) return false;
        return owner.methods.stream().noneMatch(other -> other != method
                && other.name.equals(method.name) && other.desc.equals(appendSeed(method.desc)));
    }

    private boolean annotated(MethodNode method) {
        return present(method.visibleAnnotations) || present(method.invisibleAnnotations)
                || present(method.visibleTypeAnnotations) || present(method.invisibleTypeAnnotations)
                || present(method.visibleParameterAnnotations) || present(method.invisibleParameterAnnotations)
                || method.visibleAnnotableParameterCount > 0 || method.invisibleAnnotableParameterCount > 0;
    }

    private boolean present(List<? extends AnnotationNode> annotations) {
        return annotations != null && !annotations.isEmpty();
    }

    private boolean present(List<AnnotationNode>[] annotations) {
        if (annotations == null) return false;
        for (List<AnnotationNode> value : annotations) {
            if (value != null && !value.isEmpty()) return true;
        }
        return false;
    }

    private boolean unsafeOwner(ClassNode owner) {
        if ((owner.access & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ANNOTATION | Opcodes.ACC_ENUM
                | Opcodes.ACC_RECORD)) != 0) return true;
        if (owner.name.equals("module-info") || owner.name.endsWith("/package-info")) return true;
        return hasAnnotation(owner.visibleAnnotations, "Lkotlin/Metadata;")
                || hasAnnotation(owner.invisibleAnnotations, "Lkotlin/Metadata;");
    }

    private boolean hasAnnotation(List<AnnotationNode> annotations, String descriptor) {
        return annotations != null && annotations.stream().anyMatch(annotation -> descriptor.equals(annotation.desc));
    }

    private Map<MethodRef, List<CallOwner>> directCallers(List<ClassNode> classes, Set<MethodRef> targets) {
        Map<MethodRef, List<CallOwner>> callers = new LinkedHashMap<>();
        for (ClassNode owner : classes) {
            for (MethodNode method : owner.methods) {
                if (method.instructions == null) continue;
                for (AbstractInsnNode instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC) {
                        MethodRef ref = new MethodRef(call.owner, call.name, call.desc);
                        if (targets.contains(ref)) {
                            callers.computeIfAbsent(ref, ignored -> new ArrayList<>())
                                    .add(new CallOwner(owner, method));
                        }
                    }
                }
            }
        }
        return callers;
    }

    private ReferenceSurface referenceSurface(List<ClassNode> classes) {
        Set<MethodRef> handles = new LinkedHashSet<>();
        Set<String> reflectionNames = new LinkedHashSet<>();
        Set<String> methodTypes = new LinkedHashSet<>();
        for (ClassNode owner : classes) {
            for (MethodNode method : owner.methods) {
                if (method.instructions == null) continue;
                for (AbstractInsnNode instruction : method.instructions) {
                    if (instruction instanceof LdcInsnNode constant) {
                        collectReference(constant.cst, handles, reflectionNames, methodTypes);
                    } else if (instruction instanceof InvokeDynamicInsnNode dynamic) {
                        collectReference(dynamic.bsm, handles, reflectionNames, methodTypes);
                        for (Object argument : dynamic.bsmArgs) {
                            collectReference(argument, handles, reflectionNames, methodTypes);
                        }
                    }
                }
            }
        }
        return new ReferenceSurface(Set.copyOf(handles), Set.copyOf(reflectionNames), Set.copyOf(methodTypes));
    }

    private void collectReference(Object value, Set<MethodRef> handles,
                                  Set<String> reflectionNames, Set<String> methodTypes) {
        if (value instanceof String text) {
            reflectionNames.add(text);
        } else if (value instanceof Handle handle) {
            if (handle.getTag() >= Opcodes.H_INVOKEVIRTUAL) {
                handles.add(new MethodRef(handle.getOwner(), handle.getName(), handle.getDesc()));
            }
        } else if (value instanceof Type type && type.getSort() == Type.METHOD) {
            methodTypes.add(type.getDescriptor());
        } else if (value instanceof ConstantDynamic dynamic) {
            collectReference(dynamic.getBootstrapMethod(), handles, reflectionNames, methodTypes);
            for (int index = 0; index < dynamic.getBootstrapMethodArgumentCount(); index++) {
                collectReference(dynamic.getBootstrapMethodArgument(index), handles, reflectionNames, methodTypes);
            }
        }
    }

    private InsnList seedExpression(MethodNode caller, Candidate threadedCaller, long edgeSeed) {
        int xor = (int) edgeSeed;
        int add = (int) (edgeSeed >>> 32) ^ 0x9E3779B9;
        int rotate = ((int) edgeSeed >>> 27 & 30) + 1;
        InsnList expression = new InsnList();
        if (threadedCaller != null) {
            expression.add(new VarInsnNode(Opcodes.ILOAD, threadedCaller.seedLocal()));
        } else {
            int local = firstIntegerArgumentLocal(caller);
            if (local >= 0) {
                expression.add(new VarInsnNode(Opcodes.ILOAD, local));
            } else if ((caller.access & Opcodes.ACC_STATIC) == 0 && !AccessHelper.isInitializer(caller)) {
                expression.add(new VarInsnNode(Opcodes.ALOAD, 0));
                expression.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/System",
                        "identityHashCode", "(Ljava/lang/Object;)I", false));
            } else {
                expression.add(new LdcInsnNode((int) mix(edgeSeed, caller.name.hashCode(), caller.desc.hashCode())));
            }
        }
        expression.add(new LdcInsnNode(xor));
        expression.add(new InsnNode(Opcodes.IXOR));
        expression.add(new LdcInsnNode(rotate));
        expression.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Integer",
                "rotateLeft", "(II)I", false));
        expression.add(new LdcInsnNode(add));
        expression.add(new InsnNode(Opcodes.IADD));
        return expression;
    }

    private int firstIntegerArgumentLocal(MethodNode method) {
        int local = (method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        for (Type argument : Type.getArgumentTypes(method.desc)) {
            if (argument.getSort() >= Type.BOOLEAN && argument.getSort() <= Type.INT) return local;
            local += argument.getSize();
        }
        return -1;
    }

    private int argumentSlots(String descriptor) {
        int slots = 0;
        for (Type argument : Type.getArgumentTypes(descriptor)) slots += argument.getSize();
        return slots;
    }

    private String appendSeed(String descriptor) {
        Type method = Type.getMethodType(descriptor);
        Type[] current = method.getArgumentTypes();
        Type[] threaded = java.util.Arrays.copyOf(current, current.length + 1);
        threaded[current.length] = Type.INT_TYPE;
        return Type.getMethodDescriptor(method.getReturnType(), threaded);
    }

    private MethodNode copy(MethodNode source) {
        MethodNode output = new MethodNode(Opcodes.ASM9, source.access, source.name, source.desc,
                source.signature, source.exceptions == null ? null : source.exceptions.toArray(String[]::new));
        source.accept(output);
        return output;
    }

    private boolean legacy(MethodNode method) {
        if (method.instructions == null) return false;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction.getOpcode() == Opcodes.JSR || instruction.getOpcode() == Opcodes.RET) return true;
        }
        return false;
    }

    private int safeAdd(int value, int increment) {
        return Math.min(65535, Math.max(0, value) + increment);
    }

    private long mix(long seed, int... values) {
        long value = seed;
        for (int element : values) {
            value ^= Integer.toUnsignedLong(element) + 0x9E3779B97F4A7C15L + (value << 6) + (value >>> 2);
            value ^= value >>> 30;
            value *= 0xBF58476D1CE4E5B9L;
            value ^= value >>> 27;
            value *= 0x94D049BB133111EBL;
            value ^= value >>> 31;
        }
        return value;
    }

    private MethodRef ref(String owner, MethodNode method) {
        return new MethodRef(owner, method.name, method.desc);
    }

    record Policy(int probability, int minimumPerClass, int maximumPerClass,
                  int minimumInstructions, int maximumInstructions) {
        Policy {
            probability = Math.max(0, Math.min(100, probability));
            maximumPerClass = Math.max(0, maximumPerClass);
            minimumPerClass = Math.max(0, Math.min(minimumPerClass, maximumPerClass));
            minimumInstructions = Math.max(1, minimumInstructions);
            maximumInstructions = Math.max(minimumInstructions, maximumInstructions);
        }
    }

    record Result(Map<MethodNode, Integer> seedLocals, long methods, long callsites,
                  boolean changed, String message) {
        Result {
            seedLocals = Collections.unmodifiableMap(new IdentityHashMap<>(seedLocals));
        }

        private static Result unchanged() {
            return new Result(Map.of(), 0, 0, false, "");
        }
    }

    private record MethodRef(String owner, String name, String descriptor) {}
    private record Candidate(MethodNode method, String threadedDescriptor, int seedLocal) {}
    private record CallOwner(ClassNode owner, MethodNode method) {}
    private record StagedMethod(ClassNode owner, int index, MethodNode original, MethodNode output) {}
    private record ReferenceSurface(Set<MethodRef> handles, Set<String> reflectionNames,
                                    Set<String> methodTypes) {}
}
