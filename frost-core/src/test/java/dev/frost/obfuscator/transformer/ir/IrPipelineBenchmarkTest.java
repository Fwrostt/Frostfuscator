package dev.frost.obfuscator.transformer.ir;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frost.ir.pass.MethodPass;
import dev.frost.obfuscator.transformer.flow.ssa.SsaControlFlowShufflingPass;
import dev.frost.obfuscator.transformer.flow.ssa.SsaFlowConditionPass;
import dev.frost.obfuscator.transformer.flow.ssa.SsaFlowSwitchPass;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

class IrPipelineBenchmarkTest {
    private static final String OWNER = "fixture/IrPipelineBenchmark";

    @Test
    void oneRoundTripOutperformsThreeIndependentAdapterRuns() {
        Assumptions.assumeTrue(Boolean.getBoolean("frost.runBenchmarks"),
                "Timing benchmarks are opt-in; run with -Dfrost.runBenchmarks=true");
        List<MethodPass> passes = List.of(
                new SsaFlowConditionPass(100, 4, 31),
                new SsaFlowSwitchPass(100),
                new SsaControlFlowShufflingPass());

        for (int index = 0; index < 8; index++) {
            runSeparate(passes, index);
            runPipeline(passes, index);
        }
        long separate = timed(() -> {
            for (int index = 0; index < 40; index++) runSeparate(passes, index);
        });
        long pipelined = timed(() -> {
            for (int index = 0; index < 40; index++) runPipeline(passes, index);
        });
        double speedup = (double) separate / Math.max(1L, pipelined);
        System.out.printf("Frost IR one-round-trip pipeline: %.2fx (%d ms separate, %d ms pipelined)%n",
                speedup, TimeUnit.NANOSECONDS.toMillis(separate), TimeUnit.NANOSECONDS.toMillis(pipelined));
        assertTrue(speedup >= 1.5,
                () -> "Expected at least 1.5x from one import/lowering transaction, measured " + speedup + "x");
    }

    private void runSeparate(List<MethodPass> passes, long seed) {
        IrMethodPassAdapter adapter = new IrMethodPassAdapter();
        MethodNode method = fixture();
        for (MethodPass pass : passes) {
            var result = adapter.run(OWNER, method, pass, seed++);
            if (result.changed()) method = result.output().orElseThrow();
        }
    }

    private void runPipeline(List<MethodPass> passes, long seed) {
        var result = new IrMethodPassAdapter().runPipeline(OWNER, fixture(), passes, seed);
        assertTrue(result.changed(), () -> result.status() + ": " + result.message());
    }

    private long timed(Runnable action) {
        long started = System.nanoTime();
        action.run();
        return System.nanoTime() - started;
    }

    private MethodNode fixture() {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "compute", "(I)I", null, null);
        LabelNode negative = new LabelNode(new Label());
        LabelNode even = new LabelNode(new Label());
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        method.instructions.add(new JumpInsnNode(Opcodes.IFLT, negative));
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        method.instructions.add(new InsnNode(Opcodes.ICONST_1));
        method.instructions.add(new InsnNode(Opcodes.IAND));
        method.instructions.add(new JumpInsnNode(Opcodes.IFEQ, even));
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        method.instructions.add(new InsnNode(Opcodes.ICONST_3));
        method.instructions.add(new InsnNode(Opcodes.IMUL));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        method.instructions.add(even);
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        method.instructions.add(new InsnNode(Opcodes.ICONST_2));
        method.instructions.add(new InsnNode(Opcodes.IADD));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        method.instructions.add(negative);
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        method.instructions.add(new InsnNode(Opcodes.INEG));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        method.maxLocals = 1;
        method.maxStack = 2;
        return method;
    }
}
