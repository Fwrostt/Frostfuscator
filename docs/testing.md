# Testing

Frostfuscator uses three test layers:

- Unit-style transformer tests in `frost-core/src/test/java/dev/frost/obfuscator/transformer`.
- A generated multi-class fixture source tree in `frost-core/src/test/fixtures/multiclass`.
- Full pass integration tests in `frost-core/src/test/java/dev/frost/obfuscator/integration`.

IR pipeline performance is measured with an opt-in benchmark:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Zulu\zulu-21'
.\gradlew.bat "-Dfrost.runBenchmarks=true" :frost-core:test --tests "dev.frost.obfuscator.transformer.ir.IrPipelineBenchmarkTest"
```

It compares three independent adapter round trips with the one-import `runPipeline` path and
requires at least a 1.5x improvement after warmup.

## Fixture JAR

Build the decompiler/manual-analysis input JAR with:

```powershell
.\gradlew.bat testInputJar
```

The JAR is written to:

```text
frost-core/build/test-jars/frostfuscator-test-input.jar
```

The fixture contains a manifest main class, a plugin descriptor, resources, a larger dummy database resource, annotations, lambdas, interface dispatch, branches, switches, exception paths, reflection-sensitive members, native declarations, and explicit stack-trace printing. It is meant to exercise every pass family with one realistic input artifact.

## Full Pass Matrix

Run the complete integration matrix with:

```powershell
.\gradlew.bat test --tests dev.frost.obfuscator.integration.ComprehensivePassIntegrationTest
```

`ComprehensivePassIntegrationTest` runs every registered transformer against a fresh fixture JAR and also checks that the coverage list exactly matches `TransformerRegistry.getAllNames()`. Adding a new transformer without adding an integration case fails the suite.

## Decompiler Tools

Keep bulky external GUI decompilers outside the repository under:

```text
tools/decompilers/
```

Suggested local layout:

```text
tools/decompilers/jd-gui/
tools/decompilers/bytecode-viewer/
```

Those tools should inspect `frost-core/build/test-jars/frostfuscator-test-input.jar` and any protected outputs produced during manual runs. Do not commit downloaded decompiler binaries or generated output JARs.

The pinned CFR, Vineflower, and Procyon flow-resistance audit is opt-in:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Zulu\zulu-21'
.\gradlew.bat "-Dfrost.runDecompilerAudits=true" :frost-gui:test --tests "dev.frost.obfuscator.gui.viewer.FlowDecompilerResistanceBenchmarkTest"
```

It audits Hybrid, explicit SSA, and all four production flow policies against eight fixtures:
loop/branch, switch-heavy, diamond/join, private call-chain, exception/finally, category-2 `long`,
array state, and nested-loop control flow. Every protected JAR is executed
against fixture-specific semantic oracles before CFR, Vineflower, and Procyon are invoked. Results are
written under `frost-gui/build/reports/decompiler-audit/`: `flow-corpus.tsv` contains every
fixture/decompiler row, `flow-summary.tsv` contains aggregate size and resistance metrics, and the
input/protected corpus JARs are retained for manual inspection. A Frost row passes only when the
decompiler either fails at method level or reconstructs more control-flow complexity than its own
unprotected baseline.

The Frost targets also require zero decompiler invocation failures. Across the eight-shape corpus,
resistance floors are 6/11/7/8/8/7 method-level failures for Hybrid, SSA, Basic, Balanced, Strong,
and Maximum respectively. Aggregate class-byte ceilings are `1.35x` for Basic, `2.75x` for
Balanced, `3.25x` for Strong, `3.50x` for the extreme Hybrid audit policy, `3.75x` for Maximum,
and `7.25x` for explicit SSA.
This prevents a resistance improvement from being bought with unbounded profile bloat.

To compare an external obfuscator on exactly the same fixture class names, pass one or more already
protected corpus JARs as a semicolon-separated list:

```powershell
.\gradlew.bat "-Dfrost.runDecompilerAudits=true" "-Dfrost.comparisonJars=skid=D:\audit\skid.jar;other=D:\audit\other.jar" :frost-gui:test --tests "dev.frost.obfuscator.gui.viewer.FlowDecompilerResistanceBenchmarkTest"
```

External rows are measured and semantically checked but are not used as Frost regression gates. A
comparison JAR must preserve all eight fixture class names contained in `corpus-baseline.jar`.

Use `-Dfrost.auditTargets=strong,maximum` to run only selected Frost targets during tuning.
`frost.runtimeWarmupRounds`, `frost.runtimeMeasuredRounds`, and `frost.runtimeTrials` bound the
report-only runtime sampling; all four properties are forwarded into the isolated test JVM.

When a game or launcher is active, do not start this audit if `java.exe` or `javaw.exe` is already
running. Use `--no-daemon --no-parallel --max-workers=1`, cap `GRADLE_OPTS` at 384 MB for this audit,
and confirm the disposable Gradle process exits afterward. Never kill an existing Java process to make
room for the test.

The retained production-profile pipeline audit is also opt-in:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Zulu\zulu-21'
.\gradlew.bat "-Dfrost.runProfilePipelineAudit=true" :frost-core:test --tests "dev.frost.obfuscator.integration.ProductionProfilePipelineAuditTest"
```

It runs the actual enabled Basic, Balanced, Strong, and Maximum pipelines against the 18-class
multiclass fixture, reads the remapped manifest entrypoint, executes exact application-output oracles,
parses every output class, and records transformation plus warmed runtime measurements under
`frost-core/build/reports/profile-pipeline-audit/`. `profile-summary.tsv` contains aggregate size,
runtime, and semantic results; `profile-transformers.tsv` inventories every enabled transformer; the
baseline and protected JARs are retained. Class-byte growth is gated at `1.75x`, `10.50x`, `25.00x`,
and `35.00x` respectively. Runtime measurements are evidence rather than gates because JIT scheduling
varies between runs. The same no-existing-Java-process and 384 MB safety rules apply.
