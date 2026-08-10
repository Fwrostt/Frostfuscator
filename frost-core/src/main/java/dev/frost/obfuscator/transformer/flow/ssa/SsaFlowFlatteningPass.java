package dev.frost.obfuscator.transformer.flow.ssa;

import dev.frost.ir.analysis.ControlFlow;
import dev.frost.ir.analysis.EdgePolicy;
import dev.frost.ir.model.BasicBlock;
import dev.frost.ir.model.ControlEdge;
import dev.frost.ir.model.CoreOps;
import dev.frost.ir.model.EdgeKind;
import dev.frost.ir.model.IrInstruction;
import dev.frost.ir.model.IrMethod;
import dev.frost.ir.model.Operation;
import dev.frost.ir.model.PhiNode;
import dev.frost.ir.model.Value;
import dev.frost.ir.pass.MethodPass;
import dev.frost.ir.pass.PassContext;
import dev.frost.ir.pass.PassResult;
import dev.frost.ir.pass.PreservedAnalyses;
import dev.frost.ir.type.ArrayType;
import dev.frost.ir.type.IrType;
import dev.frost.ir.type.PrimitiveType;
import dev.frost.ir.type.ReferenceType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/** Phase 4.4: edge-state dispatcher flattening with explicit SSA payload phis. */
public final class SsaFlowFlatteningPass implements MethodPass {
    private final int minimumBlocks;
    private final int maximumBlocks;
    private final int maximumExceptionHandlers;
    private final int fakeStates;
    private final int dispatcherGroups;

    public SsaFlowFlatteningPass(int minimumBlocks, int maximumBlocks,
                                int maximumExceptionHandlers, int fakeStates) {
        this(minimumBlocks, maximumBlocks, maximumExceptionHandlers, fakeStates, 2);
    }

    public SsaFlowFlatteningPass(int minimumBlocks, int maximumBlocks,
                                int maximumExceptionHandlers, int fakeStates, int dispatcherGroups) {
        this.minimumBlocks = Math.max(2, minimumBlocks);
        this.maximumBlocks = Math.max(this.minimumBlocks, maximumBlocks);
        this.maximumExceptionHandlers = Math.max(0, maximumExceptionHandlers);
        this.fakeStates = Math.max(0, fakeStates);
        this.dispatcherGroups = dispatcherGroups <= 1 ? 1 : dispatcherGroups <= 2 ? 2 : 4;
    }

    @Override public String id() { return "frost.flow.flatten-ssa"; }

    @Override
    public PassResult run(IrMethod method, PassContext context) {
        if (method.blocks().size() < minimumBlocks || method.blocks().size() > maximumBlocks
                || method.exceptionRegions().size() > maximumExceptionHandlers) return PassResult.unchanged();
        Set<BasicBlock> reachable = ControlFlow.reachable(method, EdgePolicy.NORMAL_AND_EXCEPTIONAL);
        List<ControlEdge> originals = method.edges().stream()
                .filter(edge -> !edge.kind().isExceptional() && reachable.contains(edge.source())
                        && reachable.contains(edge.target())).toList();
        if (originals.size() < 2 || originals.stream().anyMatch(edge -> !edge.values().isEmpty())) {
            return PassResult.unchanged();
        }
        Set<BasicBlock> handlers = new LinkedHashSet<>();
        method.edges().stream().filter(edge -> edge.kind().isExceptional()).map(ControlEdge::target).forEach(handlers::add);
        if (originals.stream().anyMatch(edge -> handlers.contains(edge.target()))) return PassResult.unchanged();

        List<EdgeSnapshot> snapshots = originals.stream().map(this::snapshot).toList();
        LinkedHashSet<PhiNode> targetPhis = new LinkedHashSet<>();
        snapshots.forEach(snapshot -> targetPhis.addAll(snapshot.phiInputs().keySet()));
        if (targetPhis.stream().map(phi -> phi.result().type()).anyMatch(type -> !supportsFiller(type))) {
            return PassResult.unchanged();
        }

        BasicBlock entry = method.entryBlock().orElseThrow();
        IrInstruction entryTerminator = entry.terminator().orElseThrow();
        Map<IrType, Value> fillers = new LinkedHashMap<>();
        int insertion = entry.instructions().indexOf(entryTerminator);
        for (PhiNode phi : targetPhis) {
            IrType type = phi.result().type();
            if (fillers.containsKey(type)) continue;
            IrInstruction filler = filler(method, type);
            entry.insert(insertion++, filler);
            fillers.put(type, filler.result());
        }

        SplittableRandom random = context.randomFor(id());
        Set<Integer> usedStates = new LinkedHashSet<>();
        int xorKey = nonZero(random);
        int addKey = nonZero(random);
        List<Integer> realStates = new ArrayList<>(snapshots.size());
        for (int ignored = 0; ignored < snapshots.size(); ignored++) {
            realStates.add(uniqueState(random, usedStates));
        }
        List<Integer> aliasStates = new ArrayList<>(fakeStates);
        for (int ignored = 0; ignored < fakeStates; ignored++) {
            aliasStates.add(uniqueState(random, usedStates));
        }
        Value runtimeSelector = method.parameters().stream().map(parameter -> parameter.value())
                .filter(SsaFlowSupport::isRealInt).findFirst().orElse(null);
        int liveAliases = runtimeSelector == null ? 0 : Math.min(aliasStates.size(), snapshots.size());
        BasicBlock dispatcher = method.createBlock(SsaFlowSupport.uniqueBlockName(method, "flatten$dispatch"));
        PhiNode statePhi = dispatcher.addPhi(PrimitiveType.INT, "flatten$state");
        Map<PhiNode, PhiNode> payloads = new LinkedHashMap<>();
        for (PhiNode targetPhi : targetPhis) {
            payloads.put(targetPhi, dispatcher.addPhi(targetPhi.result().type(),
                    "flatten$payload$" + targetPhi.id().value()));
        }

        List<Transition> transitions = new ArrayList<>();
        for (int index = 0; index < snapshots.size(); index++) {
            EdgeSnapshot snapshot = snapshots.get(index);
            int state = realStates.get(index);
            BasicBlock transition = method.createBlock(SsaFlowSupport.uniqueBlockName(method,
                    "flatten$set$" + index));
            int encodedState = encodeState(state, xorKey, addKey);
            IrInstruction stateValue = SsaFlowSupport.constant(method, encodedState, PrimitiveType.INT);
            transition.append(stateValue);
            Value selectedState = stateValue.result();
            if (index < liveAliases) {
                // Select between two dispatcher states that both reach the same target. The choice
                // depends on a real method parameter, so the alias case is live without changing
                // application semantics or adding a dead opaque branch.
                int encodedAlias = encodeState(aliasStates.get(index), xorKey, addKey);
                IrInstruction one = SsaFlowSupport.constant(method, 1, PrimitiveType.INT);
                IrInstruction bit = SsaFlowSupport.instruction(method, CoreOps.AND,
                        List.of(runtimeSelector, one.result()), PrimitiveType.INT, Map.of());
                IrInstruction delta = SsaFlowSupport.constant(method, encodedState ^ encodedAlias,
                        PrimitiveType.INT);
                IrInstruction maskedDelta = SsaFlowSupport.instruction(method, CoreOps.MUL,
                        List.of(bit.result(), delta.result()), PrimitiveType.INT, Map.of());
                IrInstruction selected = SsaFlowSupport.instruction(method, CoreOps.XOR,
                        List.of(stateValue.result(), maskedDelta.result()), PrimitiveType.INT, Map.of());
                transition.append(one);
                transition.append(bit);
                transition.append(delta);
                transition.append(maskedDelta);
                transition.append(selected);
                selectedState = selected.result();
            }
            transition.append(method.createInstruction(CoreOps.BRANCH, List.of(), List.of()));
            ControlEdge sourceEdge = method.connect(snapshot.edge().source(), transition, snapshot.edge().kind(),
                    snapshot.edge().label(), null, snapshot.edge().priority());
            snapshot.edge().metadata().copyPersistentTo(sourceEdge.metadata());
            ControlEdge dispatchEdge = method.connect(transition, dispatcher, EdgeKind.NORMAL,
                    "dispatch", null, 0);
            statePhi.putInput(dispatchEdge, selectedState);
            for (PhiNode targetPhi : targetPhis) {
                Value input = snapshot.phiInputs().getOrDefault(targetPhi, fillers.get(targetPhi.result().type()));
                payloads.get(targetPhi).putInput(dispatchEdge, input);
            }

            BasicBlock proxy = method.createBlock(SsaFlowSupport.uniqueBlockName(method,
                    "flatten$case$" + index));
            proxy.append(method.createInstruction(CoreOps.BRANCH, List.of(), List.of()));
            ControlEdge targetEdge = method.connect(proxy, snapshot.edge().target(), EdgeKind.NORMAL,
                    "flattened", null, snapshot.edge().priority());
            snapshot.edge().metadata().copyPersistentTo(targetEdge.metadata());
            snapshot.phiInputs().forEach((phi, ignored) -> phi.putInput(targetEdge, payloads.get(phi).result()));
            transitions.add(new Transition(snapshot, dispatchEdge, proxy));
        }

        BasicBlock invalid = method.createBlock(SsaFlowSupport.uniqueBlockName(method, "flatten$invalid"));
        invalid.append(method.createInstruction(CoreOps.BRANCH, List.of(), List.of()));
        method.connect(invalid, transitions.getFirst().proxy(), EdgeKind.NORMAL, "invalid-alias", null, 0);
        List<BasicBlock> aliases = new ArrayList<>(fakeStates);
        for (int index = 0; index < fakeStates; index++) {
            BasicBlock fake = method.createBlock(SsaFlowSupport.uniqueBlockName(method, "flatten$fake$" + index));
            fake.append(method.createInstruction(CoreOps.BRANCH, List.of(), List.of()));
            method.connect(fake, transitions.get(index % transitions.size()).proxy(), EdgeKind.NORMAL,
                    index < liveAliases ? "live-state-alias" : "state-alias", null, 0);
            aliases.add(fake);
        }
        IrInstruction add = SsaFlowSupport.constant(method, addKey, PrimitiveType.INT);
        IrInstruction withoutAdd = SsaFlowSupport.instruction(method, CoreOps.SUB,
                List.of(statePhi.result(), add.result()), PrimitiveType.INT, Map.of());
        IrInstruction xor = SsaFlowSupport.constant(method, xorKey, PrimitiveType.INT);
        IrInstruction decoded = SsaFlowSupport.instruction(method, CoreOps.XOR,
                List.of(withoutAdd.result(), xor.result()), PrimitiveType.INT, Map.of());
        dispatcher.append(add);
        dispatcher.append(withoutAdd);
        dispatcher.append(xor);
        dispatcher.append(decoded);
        int groups = realStates.size() + aliasStates.size() < 4 ? 1 : dispatcherGroups;
        appendDispatchers(method, dispatcher, decoded.result(), invalid, transitions,
                realStates, aliases, aliasStates, groups);

        snapshots.forEach(snapshot -> method.disconnect(snapshot.edge()));
        return new PassResult(true, PreservedAnalyses.none(), List.of(), Map.of(
                "flattenedMethods", 1L,
                "dispatcherEdges", (long) transitions.size(),
                "fakeStates", (long) fakeStates,
                "liveFakeStates", (long) liveAliases,
                "dispatcherGroups", (long) groups));
    }

    private void appendDispatchers(IrMethod method, BasicBlock dispatcher, Value decodedState,
                                   BasicBlock invalid, List<Transition> transitions,
                                   List<Integer> realStates, List<BasicBlock> aliases,
                                   List<Integer> aliasStates, int groups) {
        if (groups == 1) {
            method.connect(dispatcher, invalid, EdgeKind.SWITCH_DEFAULT, "default", null, 0);
            for (int index = 0; index < transitions.size(); index++) {
                method.connect(dispatcher, transitions.get(index).proxy(), EdgeKind.SWITCH_CASE,
                        Integer.toString(realStates.get(index)), null, 0);
            }
            for (int index = 0; index < aliases.size(); index++) {
                method.connect(dispatcher, aliases.get(index), EdgeKind.SWITCH_CASE,
                        Integer.toString(aliasStates.get(index)), null, 0);
            }
            dispatcher.append(method.createInstruction(new Operation(CoreOps.SWITCH),
                    List.of(decodedState), List.of()));
            return;
        }

        int maskValue = groups - 1;
        IrInstruction mask = SsaFlowSupport.constant(method, maskValue, PrimitiveType.INT);
        IrInstruction bucketSelector = SsaFlowSupport.instruction(method, CoreOps.AND,
                List.of(decodedState, mask.result()), PrimitiveType.INT, Map.of());
        dispatcher.append(mask);
        dispatcher.append(bucketSelector);
        List<BasicBlock> buckets = new ArrayList<>(groups);
        for (int group = 0; group < groups; group++) {
            BasicBlock bucket = method.createBlock(SsaFlowSupport.uniqueBlockName(method,
                    "flatten$dispatch$" + group));
            buckets.add(bucket);
            method.connect(dispatcher, bucket, EdgeKind.SWITCH_CASE, Integer.toString(group), null, 0);
        }
        method.connect(dispatcher, invalid, EdgeKind.SWITCH_DEFAULT, "default", null, 0);
        dispatcher.append(method.createInstruction(new Operation(CoreOps.SWITCH),
                List.of(bucketSelector.result()), List.of()));

        for (int index = 0; index < transitions.size(); index++) {
            int state = realStates.get(index);
            method.connect(buckets.get(state & maskValue), transitions.get(index).proxy(), EdgeKind.SWITCH_CASE,
                    Integer.toString(state), null, 0);
        }
        for (int index = 0; index < aliases.size(); index++) {
            int state = aliasStates.get(index);
            method.connect(buckets.get(state & maskValue), aliases.get(index), EdgeKind.SWITCH_CASE,
                    Integer.toString(state), null, 0);
        }
        for (BasicBlock bucket : buckets) {
            boolean populated = bucket.outgoingEdges().stream()
                    .anyMatch(edge -> edge.kind() == EdgeKind.SWITCH_CASE);
            if (populated) {
                method.connect(bucket, invalid, EdgeKind.SWITCH_DEFAULT, "default", null, 0);
                bucket.append(method.createInstruction(new Operation(CoreOps.SWITCH),
                        List.of(decodedState), List.of()));
            } else {
                // A random state partition can leave a bucket empty. Lower it as a normal invalid
                // branch: HotSpot rejects the zero-pair LOOKUPSWITCH that a default-only IR switch
                // would otherwise produce, even though ASM's analyzer accepts the structure.
                method.connect(bucket, invalid, EdgeKind.NORMAL, "empty-dispatch-group", null, 0);
                bucket.append(method.createInstruction(new Operation(CoreOps.BRANCH), List.of(), List.of()));
            }
        }
    }

    private boolean supportsFiller(IrType type) {
        return type instanceof PrimitiveType primitive && primitive != PrimitiveType.VOID
                || type instanceof ReferenceType || type instanceof ArrayType;
    }

    private IrInstruction filler(IrMethod method, IrType type) {
        if (type instanceof PrimitiveType primitive) return SsaFlowSupport.constant(method, 0, primitive);
        return SsaFlowSupport.nullConstant(method);
    }

    private EdgeSnapshot snapshot(ControlEdge edge) {
        Map<PhiNode, Value> inputs = new LinkedHashMap<>();
        edge.target().phis().forEach(phi -> phi.input(edge).ifPresent(value -> inputs.put(phi, value)));
        return new EdgeSnapshot(edge, inputs);
    }

    private int uniqueState(SplittableRandom random, Set<Integer> used) {
        int value;
        do value = random.nextInt(); while (!used.add(value));
        return value;
    }

    private int encodeState(int state, int xorKey, int addKey) {
        return (state ^ xorKey) + addKey;
    }

    private int nonZero(SplittableRandom random) {
        int value;
        do value = random.nextInt(); while (value == 0);
        return value;
    }

    private record EdgeSnapshot(ControlEdge edge, Map<PhiNode, Value> phiInputs) {
        private EdgeSnapshot {
            phiInputs = Collections.unmodifiableMap(new LinkedHashMap<>(phiInputs));
        }
    }
    private record Transition(EdgeSnapshot original, ControlEdge dispatcherEdge, BasicBlock proxy) {}
}
