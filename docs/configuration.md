# Configuration

Frostfuscator uses YAML for paths, filters, mappings, and pass settings.

The key is still named `transformers:` for compatibility, but it now holds every pass: obfuscation, protection, resources, optimization, and reports.

## Example

```yaml
input: "my-app.jar"
output: "my-app-protected.jar"

dictionary: "alphabet"
libs: "libs/"
libraries:
  paths:
    - "libs"
    - "third-party/api.jar"
  recursive: true
  runtime: true
  strict: false
seed: 0
plugins:
  - "plugins"

inclusions: []
exclusions:
  - "com\\.example\\.api\\..*"

frostjni:
  enabled: false
  outputLibraryName: "frostjni_protected"
  useClang: true
  useGcc: true
  useMsvc: true
  mode: "SELECTIVE"
  compileMode: "FAST"
  unityBuild: true
  optimizationLevel: "O0"
  stripSymbols: false
  includePackages:
    - "com.example.security"
  includeClasses: []
  includeMethods: []
  includeAnnotations: []
  excludedClasses:
    - "com.example.Main"
  excludedPackages: []
  excludedMethods:
    - "com.example.security.LicenseManager#debugOverride()Z"
  excludedAnnotations: []
  resourceEmbedding: true
  keepGeneratedSources: false
  failFast: true
  continueOnFailure: false

transformers:
  license-guard:
    enabled: false
    product: "ExampleProduct"
    license-id: "customer-42"
    expires-at: "2026-12-31"
    not-before: ""
    grace-days: 0
    hwid-enabled: false
    bind-current-machine: false
    allowed-hwids: ""
    hwid-components: "mac,hostname,os,user,machine-id"
    hwid-salt: "change-me"
    token: ""
    token-public-key: ""
    required-features: ""
    clock-rollback: true
    failure-action: "throw"
    coverage: "entrypoints"
    inject-clinit: true

  class-rename:
    enabled: true
    mode: "safe"

  kotlin-metadata-remap:
    enabled: true

  condy-indirection:
    enabled: false
    probability: 45
    constants: true
    immediate-numbers: true
    class-literals: true
    bootstrap-arguments: true
    method-handles: true
    var-handles: true

  string-splitting:
    enabled: true
    min-length: 4
    min-fragments: 3
    max-fragments: 32
    max-fragment-length: 4
    carrier-classes: 4
    indirection-depth: 1
    decoys-per-string: 1
    encode-fragments: true
    preserve-reflection-strings: true
    max-strings-per-class: 256
    max-method-instructions: 6000
    max-output-method-instructions: 12000
    seed: 0

  string-encryption:
    enabled: true
    mode: "lite"

  mixed-boolean-arithmetic:
    enabled: true
    probability: 45
    rounds: 1
    polynomial-degree: 3
    zero-terms: 2
    operations: "add,sub,mul,and,or,xor,neg"
    conditionals: true
    switch-keys: true
    long-comparisons: true
    max-per-method: 48
    max-per-class: 192
    max-method-instructions: 6000
    max-ir-instructions: 768
    max-output-method-instructions: 12000
    include-synthetic: false
    seed: 0

  thread-interleaved-flow:
    enabled: false
    probability: 20
    max-per-method: 1
    max-per-class: 8
    min-branch-instructions: 3
    min-expression-instructions: 7
    max-expression-instructions: 96
    max-capture-slots: 16
    max-method-instructions: 2000
    max-output-method-instructions: 8000
    seed: 0

  reflection-hiding:
    enabled: true
    probability: 35
    owner-prefixes: "java/io,java/net,java/nio/file,java/util/zip,java/util/jar"
    excluded-owners: "java/io/PrintStream,java/io/Console"
    max-per-method: 24
    max-per-class: 96
    max-method-instructions: 6000
    include-synthetic: false
    seed: 0

  flow-obfuscation:
    enabled: true
    # hybrid keeps the layout-sensitive high-strength emitter; ssa is experimental.
    backend: "hybrid"
    ssa-shuffle-layout: true
    ssa-dispatcher-groups: 2
    mode: "heavy"
    exception-guards: true
    stack-noise: true
    scattered-predicates: true
    conditional-switch-rate: 50
    max-conditional-switches-per-method: 32
    interprocedural-seed-threading: true
    seed-threading-rate: 30
    min-seeded-methods-per-class: 1
    max-seeded-methods-per-class: 12
    seed-source-preference: 75
    flatten: true
    hybrid-ir-stack-normalization: true
    flatten-probability: 45
    flatten-min-blocks: 3
    flatten-max-blocks: 48
    flatten-min-complexity: 8
    flatten-cost-budget: 384
    dispatcher-styles: "lookup,table,computed"
    partial-flattening-rate: 45
    partial-region-rate: 55
    flatten-hot-loops: false
    compact-state-codec: false
    compact-live-state-alias: false
    state-reencode-rate: 60
    fake-dispatcher-states: 2
    block-clone-rate: 15
    max-exception-handlers: 0
    predicate-rate: 8
    max-predicates-per-method: 24
    predicate-families: "arithmetic,bitwise,reversible,modular,lookup-table,stateful,argument-derived,interprocedural"
    predicate-sources: "volatile,thread,environment,time"
    predicate-cost-budget: 96
    predicate-camouflage-rate: 25
    predicate-local-rate: 25
    heavy-predicates-in-loops: false
    hot-loop-max-predicate-cost: 2
    volatile-predicate-state: true
    min-method-instructions: 12
    max-method-instructions: 5000
    max-output-method-instructions: 12000
    include-synthetic: false
    seed: 0

  classloader-encryption:
    enabled: false
    encryptMainClass: true
    algorithm: "AES/GCM/NoPadding"
    resourcePath: "classes.db"
    compressClasses: true
    failOnError: true
    exclusions: []
    inclusions: []

  virtualization:
    enabled: false
    probability: 15
    min-method-instructions: 8
    max-method-instructions: 300
    skip-initializers: true
    encrypt-bytecode: true
    max-locals: 256
    max-stack: 512
    exclusions: []
    inclusions: []

  watermark:
    enabled: true
    owner: "Example Studios"
    id: "customer-42"

  integrity:
    enabled: true

  anti-debug:
    enabled: true
    coverage: "entrypoints"
    max-guards-per-class: 2
    failure-action: "warn"
    check-arguments: true
    check-debug-classes: true
    check-stack: true
    check-timing: true
    check-processes: false

  anti-attach:
    enabled: false
    coverage: "entrypoints"
    require-disable-attach: true
    require-dynamic-agent-disabled: false
    reject-agents: true
    reject-attach-listener: true
    failure-action: "throw"
    runtime-class: ""
    runtime-method: ""

  runtime-self-checksum:
    enabled: false
    coverage: "entrypoints"
    max-classes: 64
    failure-action: "throw"
    runtime-class: ""
    runtime-method: ""

  structural-hardening:
    enabled: true
    attributes-per-class: 4
    payload-bytes: 256
    method-attributes: true
    field-attributes: true

  archive-extraction-canary:
    enabled: false
    count: 2
    expanded-size: 1048576
    seed: 0

  junk-code:
    enabled: true
    min-methods-per-class: 1
    max-methods-per-class: 2
    min-fields-per-class: 0
    max-fields-per-class: 1

  fake-classes:
    enabled: false
    count: 12
    min-methods-per-class: 8
    max-methods-per-class: 16
    kind-ratio: "regular:70,interface:10,enum:10,inner:10"
    placement: "package-mode"
    naming: "dictionary"

  fake-application:
    enabled: false
    profiles: "minecraft-plugin,networking-stack,enterprise"
    classes-per-profile: 3

  inject-banner:
    enabled: false
    text: "Protected by Frostfuscator"

  emoji-hell:
    enabled: false

  copypasta-injector:
    enabled: false

  chinese-mode:
    enabled: false
    package-mode: "random"
    package-prefix: "冰霜/混淆器"
    large-banners: true
    quotes: true

  language-mixup:
    enabled: false
    style: "mixed"
    rename-classes: true
    rename-methods: true

  decompiler-zip-ties:
    enabled: false
    generic-depth: 96
    fields-per-class: 2
    methods-per-class: 2
    class-signature: true

  troll-stack-traces:
    enabled: false
    message: "Stack trace unavailable"

  resource-steganography:
    enabled: false
    password: "replace-this"
    extensions: "json,yml,yaml,properties,xml,conf,cfg,ini,key,pem"
    remove-originals: true

  resource-splitting:
    enabled: false
    part-size: 32768
    minimum-size: 65536
    remove-originals: true

  aggressive-inlining:
    enabled: false
    max-instructions: 12
    remove-inlined-methods: true

  dead-code-elimination:
    enabled: false
    remove-private-fields: true

  statistics-report:
    enabled: true
    format: "json"
    output: "build/frost-report.json"

mapping:
  enabled: true
  output: "mapping.yml"
  format: "yaml"
```

## Global Settings

| Setting | Type | Description |
|---|---|---|
| `input` | String | Source JAR. |
| `output` | String | Output JAR. |
| `dictionary` | String | Naming dictionary for renaming passes. |
| `package-mode` | String | Package handling: `keep`, `flatten`, or `remove`. |
| `flatten-package` | String | Package name used when `package-mode` is `flatten`. |
| `libs` | String | Backward-compatible dependency path field. Accepts one path or comma/semicolon-separated paths. |
| `libraries.paths` | List<String> | Dependency JARs, ZIPs, or directories used for hierarchy and frame computation. |
| `libraries.recursive` | Boolean | Recursively scans dependency directories for `.jar` and `.zip` archives. |
| `libraries.runtime` | Boolean | Loads Java runtime module classes as library stubs, improving hierarchy and common-superclass resolution. |
| `libraries.strict` | Boolean | Fails the run when library paths or archives cannot be loaded. Use for release builds. |
| `seed` | Number | Global seed. `0` uses fresh randomness; positive values can be pushed into seed-aware passes from the CLI. |
| `plugins` | List<String> | Plugin directories scanned for Frostfuscator extension jars. |
| `exclusions` | List<String> | Regex patterns for classes to skip. |
| `inclusions` | List<String> | Regex patterns for classes to process. |

## Mapping export

`mapping.format` accepts `yaml`, `proguard`, or `tiny`. YAML preserves Frostfuscator's structured format, ProGuard produces a standard `mapping.txt` suitable for crash symbolication tools, and Tiny emits Tiny v2 mappings for JVM remapping toolchains. The GUI exposes the same selector and updates the suggested output filename automatically.

## Plugins

Frostfuscator scans `plugins/` by default and also scans directories listed in `plugins:`. Plugin jars can expose transformers through `META-INF/services/dev.frost.obfuscator.transformer.Transformer` and may include `frost-plugin.yml` for name/version metadata and an optional `main` plugin entrypoint.

## FrostJNI Native Protection

`frostjni:` is a top-level section, not a transformer. It runs after Java obfuscation passes and before the final output jar is written. Selected methods are translated to C++, compiled into a native library, replaced with Java `native` declarations, and loaded through an injected runtime loader.

| Setting | Type | Description |
|---|---|---|
| `enabled` | Boolean | Enables the native protection pipeline. |
| `outputLibraryName` | String | Base library name passed to the loader, default `frostjni_protected`. |
| `useClang` / `useGcc` / `useMsvc` | Boolean | Allows Clang, GCC/MinGW, or MSVC compiler backends. |
| `mode` | String | `SELECTIVE` converts only chosen classes/packages/methods/annotations. `FULL` converts every eligible original input class. |
| `compileMode` | String | `FAST` uses fast dev settings. `RELEASE` uses configured optimization/stripping. |
| `unityBuild` | Boolean | Compiles a generated unity source for much faster MinGW/Clang builds. |
| `optimizationLevel` | String | Reserved compiler optimization preference. |
| `stripSymbols` | Boolean | Strips native symbols in release-oriented builds when the backend supports it. |
| `generateHeaders` | Boolean | Legacy compatibility switch. Defaults to `false`; FrostJNI registers native methods internally and does not need public method headers. |
| `includePackages` | List<String> | Packages eligible for native conversion. In `SELECTIVE` mode, choose at least one class, package, method, or annotation. |
| `includeClasses` | List<String> | Exact classes eligible for native conversion. |
| `includeMethods` | List<String> | Method names, `owner#method` entries, or exact `owner#name(descriptor)` overloads eligible for conversion. |
| `includeAnnotations` | List<String> | Annotation descriptors/classes that opt classes or methods into native conversion. |
| `excludedClasses` | List<String> | Exact classes that must stay Java. |
| `excludedPackages` | List<String> | Packages that must stay Java. |
| `excludedMethods` | List<String> | Methods that must stay Java. Use `owner#name(descriptor)` for an exact overload, or `owner#name` for every overload. |
| `excludedAnnotations` | List<String> | Annotation descriptors/classes that force Java output. |
| `temporaryDirectory` | String | Optional native work directory. Defaults beside the output jar. |
| `keepGeneratedSources` | Boolean | Keeps generated C++ sources for inspection. |
| `resourceEmbedding` | Boolean | Embeds native libraries under `native/{os}/{arch}/` in the jar. |
| `debugMode` | Boolean | Reserved for verbose native diagnostics. |
| `failFast` | Boolean | Fails the build if native conversion/compilation fails. |
| `continueOnFailure` | Boolean | Keeps Java output if native protection fails. |

## Notes

- Production profile policy is deliberately non-monotonic where stacking transforms would weaken efficiency or compatibility. Basic uses one compact direct dispatcher per class and no typed-IR import by default. Balanced retains bounded string splitting with heavy string encryption. Strong and Maximum disable string splitting because Condy already hides and JVM-caches strings; splitting first created hundreds of fragment methods that later passes protected again. Maximum keeps fake classes, resource compression, and resource encryption explicit opt-ins: downstream-protecting decoy classes caused multiplicative method/predicate growth, while transformed resource paths are not transparent to ordinary game/plugin class loaders. `jar-shrinker` remains enabled in Maximum.
- Balanced spends its flow state budget on live `lookup`/`nested`/`split` dispatcher topology and uses no dead fake states or cloned decoy blocks. On the retained corpus this adds a CFR call-chain failure while reducing output versus the former lookup/table/computed plus two-fake-state policy.
- Strong also selects the measured `lookup`/`nested`/`split` topology while retaining its bounded fake/clone budget; this raised its eight-shape result from seven to eight method failures. Maximum retains all five dispatcher families because removing its fake/clone budget reduced resistance from seven failures to four.
- `bytecode-optimizer` runs first within the normal phase, before protection generators such as string splitting, method salting, or anti-decompiler. Optimizing the generated scaffolding afterward can change protection invariants and erase deliberate hostile structures; the optimizer is intended for original application bytecode only.
- Keep exclusions for reflection, JNI, serialization, plugin entry points, and public APIs.
- Keep `kotlin-metadata-remap` enabled whenever class, field, or method renaming is enabled for Kotlin applications. It synchronizes writable `kotlin.Metadata` class, callable, property, and type references with the emitted mappings.
- `condy-indirection` requires Java 11 bytecode. It encrypts strings, numeric constants, class literals, method types, method handles, field metadata, and eligible `invokedynamic`/nested-Condy bootstrap arguments behind authenticated nested `ConstantDynamic` key/value chains. `immediate-numbers` also covers `ICONST`, `BIPUSH`, and related compact numeric opcodes. Constants resolve once on first use and are then cached by the JVM; constructor calls and final-field writes remain direct to preserve verifier semantics.
- `mixed-boolean-arithmetic` generates randomized affine bijections and operand-dependent polynomial zero terms over Java's modular `int` and `long` rings. It covers add, subtract, multiply, bitwise operations, negation, integer branches, switch keys, and long comparisons. `rounds` is capped at 3, `polynomial-degree` at 5, and output is guarded by a 20,000-instruction ceiling plus a conservative 56 KB bytecode estimate to leave room below the JVM's 64 KB method limit. Floating-point expressions and reference comparisons are deliberately excluded because equivalent-looking rewrites can change IEEE-754 or identity semantics.
- `thread-interleaved-flow` is explicit opt-in in every production profile. It parallelizes only independent, side-effect-free primitive expression branches and rejoins before the original operation, with volatile capture/result registers providing explicit cross-thread visibility. `max-capture-slots` bounds generated constructor signatures as well as state-copying overhead. Each split still schedules two common-pool tasks, so enabling it can materially change latency and resource use even when values are identical. Methods containing synchronization, monitors, exception handlers, impure operations, division/remainder, floating point, or reference expressions are deliberately retained unchanged; never enable it on latency-sensitive event loops or real-time paths without application profiling.
- `reflection-hiding.owner-prefixes` and `excluded-owners` use JVM internal names such as `java/nio/file`. The transformer validates public methods against the build JVM before converting a site, skips constructors, and leaves non-public APIs direct. Keep `java/io/PrintStream` excluded unless hiding console output is worth the startup and diagnostic overhead.
- `reflection-hiding` uses encrypted MethodHandle bootstraps rather than `Method.invoke`, preserving primitive signatures and avoiding reflective argument arrays. It is ordered before general invokedynamic/reference hiding and remains compatible when those passes are enabled.
- `flow-obfuscation.backend` accepts `hybrid`, `legacy`, or `ssa`. `hybrid` is the production default and retains the layout-sensitive encoded dispatcher/predicate emitter; `legacy` is its compatibility alias. `ssa` is an explicit development backend that runs related flow passes through one Frost-IR import/lowering transaction. `ssa-shuffle-layout` randomizes final IR block order, while `ssa-dispatcher-groups` selects one, two, or four keyed second-level dispatch groups. Existing SSA switch selectors are encoded with a randomly selected collision-free multiply/add/XOR/rotate bijection and their case keys are relabeled by the same codec. The standalone `flow-condition`, `flow-exception`, `flow-switch`, and `control-flow-shuffling` passes remain opt-in because hybrid already supplies stronger equivalents without repeated SSA round trips.
- `hybrid-ir-stack-normalization` selectively sends only an otherwise flattenable method whose control-flow join carries JVM operand-stack values through the typed Frost-IR flattener. SSA consumes the stack phis directly and emits one grouped encoded dispatcher with shuffled layout and live alias states. Ordinary empty-stack methods remain on the direct ASM path. Stronger profiles use this whenever adaptive flattening selects such a method. Basic leaves it disabled to stay on the zero-import path, but users may explicitly enable it under the same one-method compact budget.
- Any successfully flattened Hybrid method treats its encoded dispatcher as the complete structural layer. Frost does not stack exception, opaque-jump, number, conditional-switch, or scattered-predicate rewrites on top of either a direct or IR dispatcher; unflattened methods retain those bounded layers. This reduces transformation work, class growth, and runtime dispatch/predicate cost without lowering the selected method's flattening policy.
- Explicit SSA likewise treats a successful grouped flattener as the structural layer and does not append a synthetic caught-null region or post-lowering ASM number/stack noise. Unflattened handler methods retain those layers. On the eight-shape corpus this reduced SSA output from `7.55x` to `7.16x` while retaining 11 method failures.
- A non-compact partial dispatcher that deliberately leaves hot-loop blocks direct receives only a compact reinforcement: at most two argument-derived guarded gotos, one conditional-switch rewrite, and one scattered guard. It performs no thread, environment, time, field, helper, or exception work. Compact/basic dispatchers remain dispatcher-only under their stricter size budget. This prevents decompilers from simplifying a constant-time wrapper back to baseline structure without restoring the former repeated hot-path layers.
- `compact-flattening` lets a lite/compact policy use the same dispatcher machinery under a strict class budget. `max-flattened-methods-per-class` caps successful applications; candidates without hot loops are ranked first, and failed/unsupported candidates do not consume the budget. The basic profile protects at most one directly flattenable method per class with one lookup dispatcher and no fake states or block clones. Its `compact-state-codec` stores one encoded state instead of rewriting three codec locals on every edge, while `compact-live-state-alias` uses a real integer argument bit to choose a second encoded key that routes to the same entry case. The alias adds no fake body and blocks constant initial-state propagation while keeping the compact output smaller than the former per-transition codec. A compactly flattened method treats that dispatcher as its complete structural layer instead of accumulating the ordinary lite rewrites. Enabling `hybrid-ir-stack-normalization` extends the same budget to stack-phi methods through one grouped IR transaction.
- `scattered-predicates` and `conditional-switch-rate` enable bounded structural guards independently of heavy mode. `max-predicates-per-method`, `predicate-cost-budget`, `max-conditional-switches-per-method`, and the method output limit cap their growth. Outside its single compactly flattened method, the basic profile uses at most two scattered predicates and two conditional-switch rewrites per method; it adds no exception ranges, fields, or helper methods.
- `flow-obfuscation.predicate-families` accepts `arithmetic`, `bitwise`, `reversible`, `modular`, `lookup-table`, `stateful`, `argument-derived`, and `interprocedural`. The interprocedural family crosses a synthetic-helper boundary with one of several per-class keyed bijective hashes and emits the exact modular inverse at the caller, so its invariant is live but not the textbook `(x ^ k) ^ k ^ x` zero pattern. Lightweight families receive higher selection weight, while the per-method cost budget limits table and helper-based variants.
- `interprocedural-seed-threading` adds a hidden trailing integer seed to a bounded sample of closed-world private static methods and rewrites every direct caller in one transaction. Each edge rotates and keys a live caller value; flow predicates preferentially consume the threaded parameter. `seed-threading-rate`, `min-seeded-methods-per-class`, `max-seeded-methods-per-class`, and `seed-source-preference` control coverage without adding fields, generated helpers, allocation, or exception flow. The minimum is applied only to eligible methods with safe direct callers, so a low sampling rate cannot randomly leave a qualifying class unprotected. Frost rejects public/overridable/native/synthetic/varargs/annotated/Kotlin methods, anything marked preserved by the authoritative reflection/JNI/API mapping analysis, reflection-like string references, method handles, invokedynamic references, method-type constants, descriptor collisions, excluded callers, and legacy `jsr`/`ret` before changing anything.
- Predicate inputs prefer existing primitive/reference arguments or `this`, optionally route them through randomized locals, and fall back to unique per-class material. Each class receives unique keys, optional volatile state, an optional lookup table, and an optional synthetic interprocedural helper.
- `predicate-sources` accepts `volatile`, `thread`, `environment`, and `time`. A source is read once and cancelled with `x ^ x` or `x - x`; it is camouflage only and can never decide correctness. Real race-dependent outcomes are intentionally not generated.
- Hot-loop detection is based on backward CFG edges. Heavy predicates and runtime camouflage are suppressed in those ranges unless `heavy-predicates-in-loops` is enabled.
- `dispatcher-styles` accepts `lookup`, `table`, `computed`, `nested`, and `split`. Non-compact transitions store state through reversible per-transition XOR/add codecs, with `state-reencode-rate` controlling how often fresh codec material is selected. `compact-state-codec` instead fixes randomized method keys and stores only the encoded state, avoiding two key-local writes on every compact edge.
- Partial flattening protects branch-heavy non-hot regions while leaving excluded loop blocks direct. The adaptive planner also considers CFG complexity, block limits, a flattening cost budget, and output size.
- Hybrid fake states and cloned decoy blocks are structurally reachable to the verifier but never selected by legitimate encoded transitions. The SSA backend instead makes a bounded subset of alias states runtime-selectable from live integer parameters and routes both aliases to the same semantic target. Decoy cloning remains restricted to empty-stack, exception-free straight-line blocks.
- Control-flow flattening requires empty operand stacks at dispatcher case boundaries. ASM frame analysis verifies this and initializes compatible non-argument locals before dispatch. Constructors, handler-bearing methods, legacy `jsr`/`ret`, incompatible reused local slots, and excessive growth remain unchanged.
- `license-guard` runs before normal obfuscation, then later rename/string/flow passes can harden the injected verifier. It supports direct expiry/not-before rules, HWID hashes, current-machine binding, optional RSA/HMAC signed license tokens, feature checks, and clock rollback state.
- For Bukkit/Paper plugins, `license-guard.coverage: entrypoints` injects into `onLoad`/`onEnable` and class initialization when those methods/classes exist, without depending on the Bukkit API at build time.
- Use `license-guard.bind-current-machine: true` only for customer-specific builds. For reusable releases, prefer `token` with `token-public-key` and put customer/HWID/feature/expiry claims in the signed token.
- `resource-compression.remove-originals` removes protected resource originals after compressed copies are written.
- `resource-encryption.remove-originals` should stay `false` unless your application knows how to decrypt resources at runtime.
- `resource-steganography.remove-originals` requires resource reads to go through the injected `StegoResourceLoader`; change the default password for release builds.
- `resource-splitting.remove-originals` requires resource reads to go through the injected `SplitResourceLoader`.
- `dead-code-elimination` intentionally removes only private members, but reflection by string name is not statically visible; use transformer exclusions or leave the pass disabled for reflection-heavy code.
- `decompiler-zip-ties.generic-depth` is capped at 512 to keep generated class metadata bounded. The GUI exposes the same cap.
- `anti-debug` caches its JVM argument, class, stack, timing, and optional process probes in a generated volatile state, so expensive checks run only on the first guarded call. `coverage: entrypoints` guards recognized `main`, agent, Bukkit/Paper, and Fabric lifecycle methods instead of every application method. Production profiles use `failure-action: warn` and keep process enumeration disabled, so detection cannot throw into, terminate, or inspect unrelated game/launcher processes; `check-processes`, `all-methods`, and `throw` are explicit opt-ins.
- `anti-attach.require-disable-attach` expects production launch scripts to include `-XX:+DisableAttachMechanism`. `require-dynamic-agent-disabled` expects `-XX:-EnableDynamicAgentLoading` on JVMs that support it.
- `anti-attach.runtime-class`, `anti-attach.runtime-method`, `runtime-self-checksum.runtime-class`, and `runtime-self-checksum.runtime-method` can pin helper names for reproducible tests. Leave them blank for randomized relocated helpers.
- `runtime-self-checksum` hashes emitted `.class` resource bytes. It is best for normal raw class entries and should not be combined with classloader encryption for classes whose raw `.class` entries are removed.
- `structural-hardening` only writes verifier-safe opaque attributes; malformed classfile structures are intentionally not emitted because the JVM rejects them.
- `archive-extraction-canary` is capped at bounded sizes and is intended as an extraction canary, not an unbounded resource exhaustion payload.
- `classloader-encryption` runs after remapping and native protection. Standalone jars get a bootstrap main class and encrypted classes are removed from the raw JAR. Bukkit/Paper plugin jars keep the plugin main class and its startup signature dependencies loadable, and only encrypt same-package classes that can be defined safely from the plugin main lookup.
- `classloader-encryption` accepts both camelCase and kebab-case aliases for common options, including `resourcePath`/`resource-path`, `failOnError`/`fail-on-error`, and `compressClasses`/`compress-classes`.
- `virtualization` skips methods with exception handlers, invokedynamic, synchronized bytecode, oversized local/stack usage, and loader/runtime classes. Raise `max-locals` and `max-stack` only after testing the protected output with your target API.
- `anti-debug.check-processes` is intentionally opt-in because enumerating processes has compatibility and privacy costs. Under the default `warn` response it cannot terminate the application.
- `anti-debug.shared-helper` keeps heavy debug checks in one generated helper class to reduce per-class decompiler bloat.
- `fake-classes.placement` supports `package-mode`, `existing`, `specific`, and `none`.
- `chinese-mode.package-mode` supports `random`, `global`, `existing`, and `none`; `global` uses `package-prefix`, while `random` creates fresh Chinese package paths.
- `fake-classes` and `fake-application` run before normal obfuscation, so enabled rename/string/flow passes also affect generated classes.
- `fake-classes.seed`, `junk-code.seed`, and `resource-encryption.seed` use fresh randomness when set to `0`.
- FrostJNI skips Frostfuscator runtime/loader classes and generated fake/helper classes by default. Exclusions always take priority over includes.
- FrostJNI requires a local C++ compiler such as Clang, MinGW GCC, or MSVC Build Tools. On Windows, MSYS2 UCRT64 MinGW works well when `g++` is available.
- Keep FrostJNI in `SELECTIVE` mode for real applications. Commercial protectors usually native-protect only high-value code such as licensing, authentication, HWID checks, or decryptors.
- After analyzing an input JAR, the GUI can search and multi-select packages, classes, and exact method overloads from a hierarchy. The same package/class picker is available for project-wide and per-transformer inclusion/exclusion rules.
- FrostJNI registers converted methods internally through `JNI_OnLoad`; protected jars do not expose a `native/native-methods.txt` method map.
- `FAST` mode defaults to `O0`, no symbol stripping, and unity builds. The compiler log shows how many translation units were merged and prints periodic heartbeat messages during long native compiles.

