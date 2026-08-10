# Passes

Frostfuscator organizes work into passes. Obfuscation is the main group; the other groups support release protection and packaging.

## Obfuscation

- **`class-rename`**, **`field-rename`**, **`method-rename`**, **`local-variable-rename`** rename symbols.
- **`string-splitting`** replaces each eligible executable string literal with one relocated call. Unicode-safe fragments, decoys, assembly methods, and optional relay chains are injected into safe pre-existing application classes; the pass creates no recognizable carrier classes. It runs before mapping collection, so injected owners and members participate in class/method renaming and later flow, call-indirection, number, and string-encryption passes. Reflection-sensitive names are preserved by default for rename/remap compatibility.
- **`string-encryption`**, **`number-obfuscation`**, **`parameter-encryption`** protect constants and supported arguments.
- **`mixed-boolean-arithmetic`** replaces `int` and `long` arithmetic, bitwise operations, integer predicates, switch keys, and long comparisons with polymorphic multivariate expressions. Random odd-coefficient affine bijections, modular inverses, and high-degree operand-dependent zero polynomials preserve exact overflow and branch behavior while defeating shallow algebraic simplification. Configurable degree, rounds, zero terms, and conservative instruction/bytecode guards protect the JVM method-size limit. It runs after numeric constant obfuscation so both passes can contribute without rewriting each other's constants.
- **`flow-obfuscation`** provides a layered, budgeted opaque-predicate framework and adaptive flattening. Its production `hybrid` backend preserves the layout-sensitive emitter: eight predicate families use argument/object inputs and unique per-class keys, lookup data, volatile state, and synthetic helpers. The interprocedural family applies a randomized per-class bijective hash and its exact inverse across the helper-call boundary instead of returning an algebraically trivial zero. A closed-world call-graph layer also appends hidden live seeds to safe private static methods and rewrites every direct caller transactionally; predicates prefer those seeds, while method-handle/reflection/Kotlin/API boundaries are rejected. The bounded minimum is applied after safe-caller discovery, so a qualifying compact-profile class cannot randomly receive zero seed-threaded methods. Optional thread/time/environment reads are algebraically cancelled single-read camouflage. The adaptive CFG planner selects full or partial regions and lookup, table, computed, nested, or split dispatchers. Per-transition XOR/add codecs, fake states, safe decoy clones, loop-aware cost controls, ASM frame analysis, and output budgets preserve verifier correctness and bound JIT/code-size impact. If an otherwise eligible join carries operand-stack values that the direct emitter cannot flatten, `hybrid-ir-stack-normalization` sends only that method through typed Frost-IR, consumes its stack phis, and emits one grouped encoded dispatcher with shuffled layout. Every successful direct or IR flatten is the method's complete structural layer, so redundant Hybrid exception/predicate/switch/number layers are skipped instead of adding bloat and runtime cost. The basic profile ranks non-loop methods first and spends one direct compact dispatcher per class, with no IR import, fake states, clones, fields, helpers, or exception ranges; other methods retain capped guards, conditional-switch rewrites, and low-rate seed threading. Users can opt stack-phi methods into IR normalization without raising the one-method class budget. An explicit `ssa` backend runs related flow passes through one Frost-IR transaction, uses encoded state with live alias cases and grouped dispatchers, and relabels existing switch keys through collision-free multiply/add/XOR/rotate codecs.
- Basic's compact dispatcher uses one encoded state local instead of rewriting three codec locals on every edge. When an integer argument exists, one argument-selected alias key routes to the existing entry case without a fake body. This retains live state ambiguity while making the audited Basic corpus smaller than the former per-transition codec.
- **`thread-interleaved-flow`** extracts two independent branches of a proven-pure integer or long expression into randomized synthetic `Runnable` workers, launches both with `CompletableFuture.runAsync`, then joins and resumes the original operation. Inputs and partial results cross the thread boundary through volatile registers. Strict analysis rejects initializers, synchronized or monitored code, exception regions, calls, field/array access, division, remainder, floating point, references, and non-contiguous stack expressions. It is explicit opt-in in every profile because each split adds scheduling, allocation, and common-pool contention; use it only after application-specific latency profiling.
- **`flow-outliner`**, **`flow-range`**, and **`stack-manipulation`** provide additional control-flow and bytecode-layout transformations. Standalone SSA **`flow-exception`**, **`flow-condition`**, **`flow-switch`**, and **`control-flow-shuffling`** remain opt-in when hybrid flow is enabled to avoid redundant import/lowering cycles and duplicate output growth.
- **`reflection-hiding`** converts eligible public `java.io`, `java.net`, NIO file, ZIP, and JAR API calls into `invokedynamic` sites backed by `MethodHandles.publicLookup()`. Target owner, method name, and descriptor are independently encrypted in bootstrap arguments; constructors and non-public targets are deliberately skipped. It runs before the general `invoke-dynamic` and `reference-hiding` passes so each direct call is consumed once.
- **`invoke-dynamic`**, **`reference-hiding`** change the remaining call/reference structure.
- **`remove-debug`**, **`access-modifier`**, **`metadata-noise`** adjust debug and metadata output.

## License

- **`license-guard`** injects a pre-obfuscation runtime verifier for commercial licensing, trials, HWID binding, signed license tokens, feature claims, and clock rollback checks. Later obfuscation passes can rename and harden the injected runtime.

## Protection

- **`watermark`** embeds owner/build identifiers into class metadata and writes `META-INF/frostfuscator/watermark.properties`.
- **`integrity`** writes a SHA-256 index for classes and resources.
- **`anti-debug`** injects JVM argument, debugger-agent class, stack trace, timing, and optional process checks behind a volatile one-time cache. Production profiles guard recognized application/plugin/mod entrypoints and warn on detection, avoiding repeated hot-path probes or an uncaught exception that closes the application. Explicit `all-methods` coverage and fail-closed `throw` remain opt-in.
- **`anti-attach`** injects entrypoint or all-class startup checks for attach exposure. It can require `-XX:+DisableAttachMechanism`, optionally require `-XX:-EnableDynamicAgentLoading`, reject launch agents, and reject a visible JVM Attach Listener thread. Its helper class and public guard method are randomized and relocated by default.
- **`runtime-self-checksum`** injects class initializer checks that hash the emitted `.class` resource bytes at runtime and compare them with `META-INF/frostfuscator/runtime-checksums.tsv`. This protects normal raw class entries; it is not a JVM-internal memory scanner. Its helper class and public guard method are randomized and relocated by default.
- **`anti-decompiler`** adds verifier-safe bytecode traps aimed at CFR, FernFlower, Procyon, and JADX output.
- **`structural-hardening`** adds JVM-valid opaque class, method, and field attributes with bounded payloads. It intentionally avoids malformed constant pools, invalid lengths, and illegal flags because those are rejected by the JVM before the program can run.
- **`archive-extraction-canary`** adds bounded, highly compressible dummy resources and a metadata index. It is a safe extraction canary, not an unbounded zip bomb.
- **`classloader-encryption`** encrypts eligible application classes into a compressed AES database, removes their raw `.class` entries, and injects a decrypting runtime loader. Standalone jars are launched through `dev.frost.loader.Bootstrap`; Bukkit/Paper plugin jars keep the plugin entry shell loadable and only encrypt plugin-compatible same-package classes that can be defined safely from the plugin main lookup.
- **`virtualization`** translates eligible methods into a randomized VM instruction set, stores encoded VM bytecode in synthetic fields, and injects `FrostVM` to execute the protected methods at runtime. It skips handlers, invokedynamic, synchronized code, oversized methods, and loader classes for verifier and API compatibility.
- **`junk-code`** adds bounded synthetic fields and methods to real classes.
- **`fake-classes`** generates verifier-safe decoy classes. Placement can follow package mode, reuse existing packages, use a specific package, or remove packages; names can follow the active dictionary, a custom pattern, confusable text, or Chinese text.

## Funsies

- **`inject-banner`** injects custom text or ASCII banners into every class.
- **`emoji-hell`** injects emoji noise strings into classes.
- **`copypasta-injector`** injects noisy joke/error strings into classes.
- **`fake-application`** generates inert but believable themed classes for profiles such as Minecraft plugins, Spring Boot, networking, AI, SCP, quantum, and enterprise code.
- **`chinese-mode`** remaps classes, methods, and fields to random Chinese identifiers and injects Chinese banner/noise members after other generated classes exist. Package mode can use one global package, random Chinese package paths, existing packages, or no package.
- **`language-mixup`** remaps eligible classes and methods to legal JVM identifiers resembling C++ mangling, Kotlin synthetic accessors, Scala adapters, or a mixture of all three.
- **`decompiler-zip-ties`** adds bounded, deeply nested recursive generic signatures to synthetic fields and methods, plus a cyclic type-variable class signature trap by default. The pass does not emit cyclic inheritance because the JVM rejects inheritance cycles before application code can run.
- **`troll-stack-traces`** rewrites explicit `Throwable.printStackTrace` calls to print a configured ASCII banner. It leaves the caught exception object and normal exception-table behavior intact.

## Resources

- **`resource-compression`** stores compressed resource copies and writes an index. Frostfuscator metadata is skipped so generated ownership/integrity files are not recursively protected.
- **`resource-encryption`** stores XOR-encrypted resource copies and writes an index. Keep originals unless the application has a matching runtime resource loader.
- **`resource-steganography`** AES-GCM encrypts selected resource extensions, stores the ciphertext in PNG RGB least-significant bits, and injects `dev.frost.runtime.StegoResourceLoader`. When originals are removed, use `StegoResourceLoader.read(name, password)` or `open(name, password)` at runtime.
- **`resource-splitting`** breaks resources above `minimum-size` into `part-size` fragments, records a SHA-256 checksum, and injects `dev.frost.runtime.SplitResourceLoader`. When originals are removed, use `SplitResourceLoader.read(name)` or `open(name)`.

## Optimization

- **`bytecode-optimizer`** runs constant folding, copy propagation, unreachable-block elimination, common-subexpression elimination, dead-code elimination, and critical-edge splitting through one validated Frost-IR transaction. It has the earliest normal-phase weight, so it optimizes application bytecode before string splitting, salting, anti-decompiler traps, or other generated protection scaffolding; unsupported methods remain unchanged transactionally.
- **`jar-shrinker`** removes debug tables, line numbers, and source metadata.
- **`aggressive-inlining`** inlines tiny private static no-argument straight-line methods. It rejects branches, handlers, locals, synchronization, native code, and recursion, and can remove methods whose call sites were fully inlined.
- **`dead-code-elimination`** computes method reachability from externally callable roots and removes unreachable private methods. It can also remove unused private fields; disable that option for reflection-heavy applications.

## Reporting

- **`statistics-report`** writes JSON or HTML metrics for classes, methods, resources, mappings, and pass counters.

## Plugins

Plugin passes extend `Transformer` and override `transform(Context context)`. Frostfuscator discovers plugin jars from `plugins/`, extra `plugins:` config entries, or `--plugins`.
