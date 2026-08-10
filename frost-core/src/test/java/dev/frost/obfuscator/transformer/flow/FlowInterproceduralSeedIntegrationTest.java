package dev.frost.obfuscator.transformer.flow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frost.obfuscator.engine.ClassPool;
import dev.frost.obfuscator.remapper.MappingCollector;
import dev.frost.obfuscator.transformer.TransformerConfig;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

class FlowInterproceduralSeedIntegrationTest {
    @Test
    void hybridFlowConsumesTheThreadedSeedAsLivePredicateData() throws Exception {
        ClassNode owner = fixture();
        ClassPool pool = new ClassPool();
        pool.addClass(owner.name, owner);
        TransformerConfig config = new TransformerConfig();
        config.setOptions(new LinkedHashMap<>(Map.ofEntries(
                Map.entry("backend", "hybrid"),
                Map.entry("mode", "lite"),
                Map.entry("flatten", false),
                Map.entry("exception-guards", false),
                Map.entry("stack-noise", false),
                Map.entry("scattered-predicates", true),
                Map.entry("predicate-rate", 100),
                Map.entry("max-predicates-per-method", 2),
                Map.entry("conditional-switch-rate", 0),
                Map.entry("interprocedural-seed-threading", true),
                Map.entry("seed-threading-rate", 100),
                Map.entry("max-seeded-methods-per-class", 4),
                Map.entry("seed-source-preference", 100),
                Map.entry("predicate-families", "argument-derived"),
                Map.entry("predicate-sources", "thread"),
                Map.entry("predicate-cost-budget", 16),
                Map.entry("predicate-camouflage-rate", 0),
                Map.entry("volatile-predicate-state", false),
                Map.entry("min-method-instructions", 1),
                Map.entry("max-method-instructions", 5000),
                Map.entry("max-output-method-instructions", 8000),
                Map.entry("seed", 0x51eedL)
        )));

        new FlowObfuscationTransformer().transform(pool, new MappingCollector(), config);

        MethodNode target = owner.methods.stream().filter(method -> method.name.equals("target"))
                .findFirst().orElseThrow();
        MethodNode run = owner.methods.stream().filter(method -> method.name.equals("run"))
                .findFirst().orElseThrow();
        assertEquals("(II)I", target.desc);
        assertTrue(countLoads(target, 1) > 0,
                "The hidden call-graph seed must feed emitted opaque predicate bytecode");
        MethodInsnNode targetCall = call(run, owner.name, "target");
        assertNotNull(targetCall);
        assertEquals("(II)I", targetCall.desc);
        assertNotNull(call(run, "java/lang/Integer", "rotateLeft"));

        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        owner.accept(writer);
        byte[] bytecode = writer.toByteArray();
        Class<?> generated = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define() { return defineClass(owner.name.replace('/', '.'), bytecode, 0, bytecode.length); }
        }.define();
        Method reflected = generated.getMethod("run", int.class);
        for (int value = -40; value <= 40; value++) {
            int expected = value == 0 ? 7 : value * 3;
            assertEquals(expected, reflected.invoke(null, value));
        }
    }

    private ClassNode fixture() {
        ClassNode owner = new ClassNode();
        owner.version = Opcodes.V17;
        owner.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER;
        owner.name = "fixture/FlowThreadedPredicateSeed";
        owner.superName = "java/lang/Object";
        LabelNode zero = new LabelNode(new Label());
        LabelNode join = new LabelNode(new Label());
        MethodNode target = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "target", "(I)I", null, null);
        target.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        target.instructions.add(new JumpInsnNode(Opcodes.IFEQ, zero));
        target.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        target.instructions.add(new InsnNode(Opcodes.ICONST_3));
        target.instructions.add(new InsnNode(Opcodes.IMUL));
        target.instructions.add(new JumpInsnNode(Opcodes.GOTO, join));
        target.instructions.add(zero);
        target.instructions.add(new IntInsnNode(Opcodes.BIPUSH, 7));
        target.instructions.add(join);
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

    private int countLoads(MethodNode method, int local) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof VarInsnNode variable
                    && variable.getOpcode() == Opcodes.ILOAD && variable.var == local) count++;
        }
        return count;
    }

    private MethodInsnNode call(MethodNode method, String owner, String name) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals(owner) && call.name.equals(name)) return call;
        }
        return null;
    }
}
