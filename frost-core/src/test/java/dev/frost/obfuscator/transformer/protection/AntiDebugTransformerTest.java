package dev.frost.obfuscator.transformer.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frost.obfuscator.engine.ClassPool;
import dev.frost.obfuscator.engine.ProtectionStats;
import dev.frost.obfuscator.remapper.MappingCollector;
import dev.frost.obfuscator.transformer.Context;
import dev.frost.obfuscator.transformer.TransformerConfig;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

class AntiDebugTransformerTest {
    @Test
    void productionPolicyUsesACachedNonTerminatingEntrypointGuard() {
        ClassNode subject = new ClassNode();
        subject.version = Opcodes.V17;
        subject.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER;
        subject.name = "fixture/GameEntrypoint";
        subject.superName = "java/lang/Object";
        MethodNode main = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "main", "([Ljava/lang/String;)V", null, null);
        main.instructions.add(new InsnNode(Opcodes.RETURN));
        main.maxLocals = 1;
        MethodNode hotPath = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "tick", "(I)I", null, null);
        hotPath.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        hotPath.instructions.add(new InsnNode(Opcodes.IRETURN));
        hotPath.maxLocals = 1;
        hotPath.maxStack = 1;
        subject.methods.add(main);
        subject.methods.add(hotPath);

        ClassPool pool = new ClassPool();
        pool.addClass(subject.name, subject);
        TransformerConfig config = new TransformerConfig();
        config.setOptions(new LinkedHashMap<>(Map.ofEntries(
                Map.entry("coverage", "entrypoints"),
                Map.entry("max-guards-per-class", 2),
                Map.entry("failure-action", "warn"),
                Map.entry("shared-helper", true),
                Map.entry("check-arguments", false),
                Map.entry("check-debug-classes", false),
                Map.entry("check-stack", false),
                Map.entry("check-timing", false),
                Map.entry("check-processes", false)
        )));

        new AntiDebugTransformer().transform(new Context(pool, null, new MappingCollector(), config,
                new ProtectionStats(), null, null));

        assertTrue(main.instructions.getFirst() instanceof MethodInsnNode,
                "The recognized game entrypoint should call the shared guard");
        assertFalse(hotPath.instructions.getFirst() instanceof MethodInsnNode,
                "A hot-path method must not pay an anti-debug helper call on every invocation");
        ClassNode helper = pool.getClasses().stream()
                .filter(node -> !node.name.equals(subject.name))
                .findFirst().orElseThrow();
        assertTrue(helper.fields.stream().anyMatch(field -> "I".equals(field.desc)
                        && (field.access & Opcodes.ACC_VOLATILE) != 0),
                "The expensive probe result should be cached in volatile state");
        MethodNode guard = helper.methods.stream()
                .filter(method -> "()V".equals(method.desc))
                .findFirst().orElseThrow();
        assertTrue(hasOpcode(guard, Opcodes.GETSTATIC));
        assertTrue(hasOpcode(guard, Opcodes.PUTSTATIC));
        assertFalse(hasOpcode(guard, Opcodes.ATHROW),
                "The production warning response must not throw into application code");
        assertEquals(0, countCalls(guard, "java/lang/System", "exit"));
        assertEquals(0, countCalls(guard, "java/lang/Runtime", "halt"));
        assertEquals(1, countCalls(main, helper.name));
        assertEquals(0, countCalls(hotPath, helper.name));
    }

    private boolean hasOpcode(MethodNode method, int opcode) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction.getOpcode() == opcode) return true;
        }
        return false;
    }

    private int countCalls(MethodNode method, String owner) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner)) count++;
        }
        return count;
    }

    private int countCalls(MethodNode method, String owner, String name) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals(owner) && call.name.equals(name)) count++;
        }
        return count;
    }
}
