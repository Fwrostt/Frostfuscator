package dev.frost.obfuscator.transformer.flow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frost.obfuscator.engine.ClassPool;
import dev.frost.obfuscator.remapper.MappingCollector;
import java.lang.reflect.Method;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

class InterproceduralPredicateSeedThreaderTest {
    @Test
    void appendsAndPropagatesALiveSeedAcrossAClosedPrivateCallEdge() throws Exception {
        ClassNode owner = fixture();
        ClassPool pool = new ClassPool();
        pool.addClass(owner.name, owner);

        var result = new InterproceduralPredicateSeedThreader().apply(pool, new MappingCollector(), Set.of(owner.name),
                new InterproceduralPredicateSeedThreader.Policy(100, 1, 4, 1, 100), 0x51eedL);

        assertTrue(result.changed(), result.message());
        assertEquals(1, result.methods());
        assertEquals(1, result.callsites());
        MethodNode target = owner.methods.stream().filter(method -> method.name.equals("target"))
                .findFirst().orElseThrow();
        MethodNode run = owner.methods.stream().filter(method -> method.name.equals("run"))
                .findFirst().orElseThrow();
        assertEquals("(II)I", target.desc);
        assertEquals(1, result.seedLocals().get(target).intValue());
        MethodInsnNode call = calls(run, owner.name, "target");
        assertEquals("(II)I", call.desc);
        assertTrue(calls(run, "java/lang/Integer", "rotateLeft") != null);

        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        owner.accept(writer);
        byte[] bytecode = writer.toByteArray();
        Class<?> generated = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define() { return defineClass(owner.name.replace('/', '.'), bytecode, 0, bytecode.length); }
        }.define();
        Method reflected = generated.getMethod("run", int.class);
        for (int value = -30; value <= 30; value++) {
            assertEquals(value * 3 + 1, reflected.invoke(null, value));
        }
    }

    @Test
    void rejectsMethodsReferencedByHandlesWithoutPartiallyChangingCallers() {
        ClassNode owner = fixture();
        MethodNode run = owner.methods.stream().filter(method -> method.name.equals("run"))
                .findFirst().orElseThrow();
        run.instructions.insertBefore(run.instructions.getFirst(), new LdcInsnNode(new Handle(
                Opcodes.H_INVOKESTATIC, owner.name, "target", "(I)I", false)));
        run.instructions.insert(run.instructions.getFirst(), new InsnNode(Opcodes.POP));
        String originalCallDescriptor = calls(run, owner.name, "target").desc;
        ClassPool pool = new ClassPool();
        pool.addClass(owner.name, owner);

        var result = new InterproceduralPredicateSeedThreader().apply(pool, new MappingCollector(), Set.of(owner.name),
                new InterproceduralPredicateSeedThreader.Policy(100, 1, 4, 1, 100), 0x51eedL);

        assertFalse(result.changed());
        assertEquals("(I)I", owner.methods.stream().filter(method -> method.name.equals("target"))
                .findFirst().orElseThrow().desc);
        assertEquals(originalCallDescriptor, calls(run, owner.name, "target").desc);
    }

    @Test
    void rejectsMethodsPreservedByReflectionOrApiAnalysis() {
        ClassNode owner = fixture();
        ClassPool pool = new ClassPool();
        pool.addClass(owner.name, owner);
        MappingCollector mappings = new MappingCollector();
        mappings.preserveMethod(owner.name, "target", "(I)I");

        var result = new InterproceduralPredicateSeedThreader().apply(pool, mappings, Set.of(owner.name),
                new InterproceduralPredicateSeedThreader.Policy(100, 1, 4, 1, 100), 0x51eedL);

        assertFalse(result.changed());
        assertEquals("(I)I", owner.methods.stream().filter(method -> method.name.equals("target"))
                .findFirst().orElseThrow().desc);
    }

    @Test
    void minimumCoverageStillThreadsASafelyCallableMethodWhenProbabilityIsZero() {
        ClassNode owner = fixture();
        MethodNode orphan = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "orphan", "(I)I", null, null);
        orphan.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        orphan.instructions.add(new InsnNode(Opcodes.IRETURN));
        orphan.maxStack = 1;
        orphan.maxLocals = 1;
        owner.methods.add(0, orphan);
        ClassPool pool = new ClassPool();
        pool.addClass(owner.name, owner);

        var result = new InterproceduralPredicateSeedThreader().apply(pool, new MappingCollector(), Set.of(owner.name),
                new InterproceduralPredicateSeedThreader.Policy(0, 1, 4, 1, 100), 0x51eedL);

        assertTrue(result.changed(), result.message());
        assertEquals(1, result.methods());
        assertEquals("(I)I", orphan.desc, "uncalled candidates must not consume minimum coverage");
        assertEquals("(II)I", owner.methods.stream().filter(method -> method.name.equals("target"))
                .findFirst().orElseThrow().desc);
    }

    private ClassNode fixture() {
        ClassNode owner = new ClassNode();
        owner.version = Opcodes.V17;
        owner.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER;
        owner.name = "fixture/ThreadedPredicateSeed";
        owner.superName = "java/lang/Object";

        MethodNode target = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "target", "(I)I", null, null);
        target.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        target.instructions.add(new InsnNode(Opcodes.ICONST_3));
        target.instructions.add(new InsnNode(Opcodes.IMUL));
        target.instructions.add(new InsnNode(Opcodes.ICONST_1));
        target.instructions.add(new InsnNode(Opcodes.IADD));
        target.instructions.add(new InsnNode(Opcodes.IRETURN));
        target.maxStack = 2;
        target.maxLocals = 1;
        owner.methods.add(target);

        MethodNode run = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "run", "(I)I", null, null);
        run.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        run.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                owner.name, target.name, target.desc, false));
        run.instructions.add(new InsnNode(Opcodes.IRETURN));
        run.maxStack = 1;
        run.maxLocals = 1;
        owner.methods.add(run);
        return owner;
    }

    private MethodInsnNode calls(MethodNode method, String owner, String name) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals(owner) && call.name.equals(name)) return call;
        }
        return null;
    }
}
