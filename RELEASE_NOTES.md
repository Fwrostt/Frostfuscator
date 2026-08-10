Frostfuscator's latest update strengthens the hybrid and SSA control-flow pipeline, improves production-profile efficiency, and expands verification coverage while keeping unsupported bytecode changes transactional and safe.

## Added

- Added a production-ready hybrid flow backend with compact per-class flattening budgets, encoded dispatcher states, live state aliases, bounded structural predicates, and optional Frost-IR stack normalization.
- Added interprocedural predicate seed threading for eligible private static call chains, with atomic signature and call-site publication.
- Added grouped SSA dispatchers, shuffled IR layouts, collision-free switch-key codecs, and live alias states for stronger decompiler resistance.
- Added configurable benchmark, decompiler-audit, and production-profile audit controls through Gradle system properties.
- Added regression and integration coverage for transformer profiles, anti-debug behavior, interprocedural seeds, SSA flow lowering, IR optimization, and decompiler resistance.

## Improved

- Improved flow obfuscation so a successful direct or IR dispatcher acts as the complete structural layer instead of accumulating redundant exception, switch, predicate, number, and stack-noise rewrites.
- Improved partial flattening with compact reinforcement for retained direct regions while preserving strict output and predicate budgets.
- Improved the bytecode optimizer with validated Frost-IR constant folding, copy propagation, common-subexpression elimination, dead-code elimination, unreachable-block elimination, and critical-edge splitting.
- Improved SSA lowering with safer stack-phi handling, deterministic dispatcher grouping, switch-selector encoding, and transactional fallback for unsupported methods.
- Improved Basic, Balanced, Strong, and Maximum profiles to reduce bytecode expansion and transformation cost without weakening their selected flow policy.
- Improved anti-debug protection with cached, bounded entrypoint probes that avoid repeated hot-path checks.

## Changed

- `flow-obfuscation.backend` now defaults to `hybrid`; `legacy` remains a compatibility alias and `ssa` remains an explicit development backend.
- Standalone flow-condition, flow-exception, flow-switch, and control-flow-shuffling passes are disabled by default because hybrid flow supplies equivalent protection in one bounded transaction.
- Strong and Maximum profiles now use JVM-cached Condy string encryption without string splitting to avoid generating and reprotecting large numbers of fragment methods.
- Thread-interleaved flow is now opt-in in every production profile because task scheduling can materially affect application latency and resource usage.
- Maximum keeps fake classes, resource compression, resource encryption, and process enumeration as explicit opt-ins to avoid multiplicative output growth and runtime-loader compatibility issues.
- Anti-debug defaults to bounded entrypoint coverage with a non-terminating warning action; fail-closed behavior remains configurable.

## Fixed

- Fixed stack-carrying control-flow joins blocking hybrid flattening by selectively normalizing eligible methods through one typed Frost-IR transaction.
- Fixed duplicate protection layers increasing method size and runtime dispatch cost after a method had already been successfully flattened.
- Fixed unsupported or unverifiable SSA transformations risking partial publication by retaining the original method unless validation and lowering both succeed.
- Fixed optimizer ordering so original application bytecode is optimized before protection transformers generate deliberate hostile structures.
