# Uniform implementation roadmap

The Clojure/JVM bootstrap runs hosted source and emits checked scalar
JavaScript that runs independently in Node 20. Building the full compiler
from its own source on the staged Linux LLVM path remains open. Each
milestone exercises a real accepted program and a real rejection through the
path it claims.
[D2 milestone contract](phase-00-foundation-and-thesis/003-d2-implementation-roadmap-and-milestones.md)

## What runs today

Run these commands from the repository root. The hosted runs, C and JVM
artifact runs, checked JavaScript export, and `self-host verify` were
exercised with compiler source at `1c2ec05e5`.

| Capability | Command and observable result |
| --- | --- |
| Run a hosted hello program | `clojure -M:uniform run examples/hello.uform` prints `Hello Uniform`. |
| Run a hosted app with local calls, collections, and a branch | `clojure -M:uniform run examples/core-app.uform` prints `core-app`, `uniform:19:2`, and `(:ok 19)` on separate lines. `clojure -M:uniform run-compiled examples/core-app.uform` prints the same lines through the bootstrap instruction-plan executor. |
| Reject an invalid hosted program | `clojure -M:uniform run bootstrap/clojure/fixtures/rejected/core-app-function-arity.uform` exits 1 with `L2-FUNCTION-ARITY` for a call with too few arguments. |
| Emit and run a C executable | `clojure -M:uniform compile examples/hello.uform --target c --lowering runtime-derived -o target/hello-c` uses the host C toolchain. `./target/hello-c` prints `Hello Uniform`. Compiling `examples/core-app.uform` through the same route with a fresh output path exits 1 with `B2-UNSUPPORTED`. |
| Emit and run a JVM JAR | `clojure -M:uniform compile examples/hello.uform --target jvm --lowering runtime-derived -o target/hello-jvm` emits `program.jar` with class files, a manifest, a source map, and provenance. `java -jar target/hello-jvm/program.jar` prints `Hello Uniform`. |
| Compile and call a checked JavaScript export | `bin/uniform compile examples/checked-js/acceptance.uform --target js -o target/acceptance-js` emits `program.mjs` and five companion files in a fresh directory. The [Node calls in the checked JavaScript guide](compiler-checked-js-modules.md#execute-the-exported-functions) print `10`, `7`, and `18014398509481987`. The [public CLI acceptance record](compiler-public-js-cli-receipt.edn) captured `C7-TYPE-MISMATCH` for a Boolean passed to an I64 parameter and `C8-UNDECLARED` when the source omitted `:error/raise`. |

The explicit runtime-derived C and JVM routes use the Stage2 plan emitter and
report `:development-unadmitted` revisions, unchecked runtime effects, and
`:clojure-seed-boundary? true`. The checked JavaScript route covers hosted/safe
I64 and Bool, checked addition, eager bindings, branches, and fixed-arity
nonrecursive calls. The emitted Node module accepts its own runtime inputs.
[Checked scalar JavaScript modules](compiler-checked-js-modules.md)

The source command [`bin/uniform prove`](formal-proof.md#try-the-examples)
replays explicit Uniform proofs of result uniqueness and arithmetic identities
through the JVM Stage2 executor. A receipt for another goal fails with
`DOM19-STALE`. The [Formal Proof plan](https://github.com/burn2delete/uniform-specs/blob/main/FORMAL-PROOF-ROADMAP.md)
tracks independent checker verification and bootstrap. The Clojure seed,
Lean gates and runtime checks remain in place.

## Uniform One integration

The [master build order](https://github.com/burn2delete/uniform-specs/blob/main/ROADMAP.md#build-order)
numbers system tests separately from [D2 milestones](implementation-roadmap.md#milestone-alignment)
and [component outcomes](component-roadmaps/README.md#integration-outcomes).
The cross-repository replays need the named sibling checkouts.

- **Steps 1-3, OS M0.** Language checks the OS startup source against
  Computer's board grant. Run `clojure -Srepro -M tools/sim_boot_test.clj`
  with those inputs. The [stage-0 projection](../proofs/sim-boot/README.md)
  emits a non-deployable receipt. Removing the interrupt provider must
  give `P7-MMIO` before assembly. Give Silicon the receipt and projection
  to reproduce the ROM and [boot traces](https://github.com/burn2delete/uniform-specs/blob/main/ROADMAP.md#first-build).
  Next compare the same image across reset on one FPGA bitstream with
  Computer and OS. Simulator output alone leaves M0 open.
- **Checked Core in parallel.** [Compile a selector](compiler-checked-core-export.md#compile-the-checked-targets)
  with the [tested compiler](https://github.com/burn2delete/uniform/commit/64629ab6ceb1b205188a866e514b4a0f1860d71d).
  WP-U06 emits a Node 20 module. WP-U08 dispatches distinct requests
  over one unchanged UC01 package. The optional Silicon driver returns a
  static ROM image. An unrelated job fails with `U07-JOB`. An unavailable driver
  fails with `U08-SILICON` and publishes nothing.
  The [joint replay](https://github.com/burn2delete/uniform-specs/blob/ba63f995451f93077ceb258d20514cb834504a5c/convergence-checked-targets/OBSERVATIONS.md#joint-execution-results)
  matched 544 JS calls across 17 sources, 16 vectors and two calendars
  to C11 and three Silicon models. All 680 invalid calls stopped before
  entry. [WP-H12](https://github.com/burn2delete/uniform-silicon/blob/8bf4a4115a01f295418b9677cf2fd7975636cfc4/inet/refinement/README.md#what-is-quantified)
  requires separate modeled transfer, readback and activation.
  These three packages are complete for `scalar-select.0`.
  [M1A and M1B remain open](https://github.com/burn2delete/uniform-specs/blob/main/ROADMAP.md#language-compiler-and-convergence).
  WP-I01 needs independent execution and refusal tests. In parallel,
  WP-I02 needs the WP-U09 proof that production compilation preserves
  bindings, source sites and branch choices through JS emission, even
  when both arms return the same value.
- **Step 6, OS M4.** Language supplies the SDK and diagnostics.
  Native Compiler supplies the compiler, runtime, library and build
  inputs. On the standalone kit from step 5, build and debug an app, reject an
  undeclared effect, rebuild the compiler twice, compare canonical
  outputs and boot the locally rebuilt OS. Repeat on U1 at steps 8-10
  with source manifests and offline recovery. The Linux rebuild below,
  on-device self-hosting and the P15/P18 release proofs each need
  their own evidence.

## What the compiler still needs to build itself

1. **Type-check, effect-check, ownership-check, safety-check, build/optimize/verify MIR, lower/verify Linux x86_64 LLVM IR, emit/verify ELF64 relocatable objects + B13 bundles, verify SH-21 meta-compiler legality, and archive/verify the SH-19 native runtime ABI + frontend library for the compiler's own frontend modules.** The
   `clojure -J-Xmx2g -M:compiler-probe` command feeds the six complete frontend
   source modules and their declared inputs through resolution, checked Core,
   Core verification, function typing, SH-09 / C8 body-effect checking,
   SH-10 / C9 module-level ownership checking, SH-11 / C10 module-level safety
   analysis and verification, SH-12 / C11 module-level MIR construction and
   verification, SH-16 / C13 module-level MIR optimization (pure DCE with
   proof-gated runtime-check and effect preservation) and verification,
   B3 / C14 module-level `x86_64-unknown-linux-gnu` LLVM IR lowering,
   verification, and Clang IR syntax/SSA verification, SH-18 / SH-20 / B13
   real `x86_64-unknown-linux-gnu` ELF64 `.o` relocatable object emission,
   ELF64 header/hash verification, and B13 provenance bundle emission and
   verification (with `--through elf` and optional `--emit-dir <dir>`),
   SH-21 live hermetic meta-compiler legality and topological dependency-closure
   verification (with `--through meta`), and SH-19 / B3 Uniform-emitted
   `x86_64-unknown-linux-gnu` native runtime ABI object (`uniform_rt.o`),
   collision-free module-namespaced LLVM symbols, POSIX `ar` static archives
   (`libuniform_rt.a` and `libuniform_compiler_frontend.a`), and independent
   `/usr/bin/nm` cross-module symbol-closure verification (with `--through archive`). The
   [archived November 13 run](../tools/seedless/evidence/2026-11-13/README.md#fresh-full-compiler-route)
   on `49eb3c580` reached verified Core for `:authenticated-envelope` and
   stopped at function typing with `C7-VERIFY` and
   `:map-keys-finite-keyword-map-type-required`. This result is bound to that
   revision. On current `.uform` source (`main`), live `compiler-probe --through archive`
   runs accept all six frontend components (`:authenticated-envelope`,
   `:bootstrap-reader`, `:bootstrap-syntax`, `:bootstrap-macro`,
   `:bootstrap-resolution`, and `:checked-core`) through `:type-verification`,
   `:body-effects`, `:effect-verification`, `:ownership-analysis`,
   `:ownership-verification`, `:safety-analysis`, `:safety-verification`,
   `:mir-construction`, `:mir-verification`, `:mir-optimization`,
   `:mir-optimization-verification`, `:llvm-lowering`,
   `:llvm-verification`, `:llvm-ir-clang-verify`, `:elf-emission`,
   `:b13-artifact-bundle`, `:b13-bundle-verification`, `:meta-legality`,
   `:meta-legality-verification`, `:runtime-abi-emission`,
   `:archive-linking`, and `:archive-symbol-verification` (6/6, 15 topological
   dependency edges, 1,089 unique defined ELF64 symbols, 0 duplicates, 0
   unresolved externals), following C7 declared
   recursive/mutually-recursive SCC checking in
   `c7_type_checker_engine.uform`, checked-datum/C7 migration in
   `resolution.uform` and `checked_core.uform`, C8 qualified-binding matching,
   checked-text predicate parity, and linear-time local indexing in
   `language/compiler/src/uniform/effects.uform` (covered by
   `bootstrap/clojure/test/uniform/self_hosting/sh09_frontend_effect_regression_test.clj`),
   SH-10 / C9 module-level ownership analysis and verification in
   `language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh10_frontend_ownership_regression_test.clj`),
   SH-11 / C10 module-level safety analysis and verification in
   `language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh11_frontend_safety_regression_test.clj`),
   SH-12 / C11 module-level MIR construction and verification in
   `language/compiler/src/uniform/compiler/c11_mir_specification.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh12_frontend_mir_regression_test.clj`),
   SH-16 / C13 module-level MIR optimization and post-pass verification in
   `language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh16_frontend_opt_mir_regression_test.clj`),
   B3 / C14 module-level `x86_64-unknown-linux-gnu` LLVM IR lowering and
   verification in
   `language/compiler/src/uniform/backend/b3_llvm_backend_design.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh17_b3_frontend_llvm_regression_test.clj`),
   SH-18 / SH-20 / B13 module-level ELF64 relocatable object emission and
   provenance/manifest bundle verification in
   `language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh20_b13_frontend_elf_regression_test.clj`),
   SH-21 live meta-compiler legality verification in
   `bootstrap/uniform/src/uniform/self_hosting/meta_compiler_legality.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh21_frontend_meta_legality_regression_test.clj`),
   SH-19 / B3 native runtime ABI object emission and cross-module ELF64 archive
   symbol-closure verification in
   `language/compiler/src/uniform/backend/b3_llvm_backend_design.uform`
   (covered by `bootstrap/clojure/test/uniform/self_hosting/sh19_native_runtime_archive_regression_test.clj`),
   executable scalar & tagged `CompilerDatum` native LLVM IR codegen plus
   Uniform-emitted scalar (`uniform_rt_native.ll`) and 109-export datum heap
   (`uniform_rt_datum.ll`, including `CHAR` tag 11, `RATIO` tag 12 with `/`
   ratio lowering and `even?`/`integer?`/`number?`, `uniform_rt_string_to_byte_vec`,
   `native-string-utf8-bytes`, UTF-8 string support in `vec`/`set`,
   `char?`/`seq?`/`second`/`subvec` with bounds exit 73, string byte indexing,
   3-arg `get`, `sort-by-pr-str`, `bootstrap-native-identical?`,
   `bootstrap-native-carrier-header`, variadic `conj`/`assoc`/comparisons/checked
   arithmetic, NIST FIPS 180-4 `@uniform_rt_sha256_hex`, growable EDN serializer
   `@uniform_rt_datum_to_edn_str`, canonical EDN v1 serializer and SHA-256
   identity (`native-canonical-edn-str`, `native-canonical-sha256-id`), UTF-8
   codepoint/char/keyword/symbol decoders (`native-codepoints->string`,
   `native-codepoints->keyword`, `native-codepoints->symbol`,
   `native-codepoint->char`), growable `realloc` file read (`> 65536` bytes),
   capability-checked fs write and datum grants
   `@uniform_rt_cap_fs_write_grant`/`@uniform_rt_cap_write_file`, CLI args
   `@uniform_rt_cli_args_init`/`@uniform_rt_cli_args`, capability-checked
   exec `@uniform_rt_cap_exec_grant`/`@uniform_rt_cap_exec`, lazy-cached
   module-level `def` getters, cross-module verified-core lowering via
   `b3-lower-verified-core-datum-module-with-imports`, and verified-core
   lowering under `:sh07-verified-core-bootstrap`)
   in `language/compiler/src/uniform/backend/b3_native_codegen.uform`
   (persistent immutable collections, UTF-8 strings, deep structural equality,
   canonical EDN printing/serialization/hashing, capability-checked file IO and
   exec, `x86_64-unknown-linux-gnu` ELF64 object/archive symbol-closure checks,
   full 6-module frontend cohort native ELF64 lowering and 7-member archive
   closure in `libuniform_compiler_frontend_native.a` with 1,214 defined symbols,
   0 duplicates, and 0 unresolved non-libc symbols via
   `tools/uniform/compiler_probe.clj --through native-archive`, full
   6-module M7A middle-end/backend ELF64 lowering across `c9_ownership_checker_engine.uform`,
   `c10_safety_analysis_pipeline.uform`, `c11_mir_specification.uform`,
   `c13_mir_optimization_passes.uform`, self-compiled `b3_native_codegen.uform`,
   and `b13_artifact_emission_and_provenance.uform` with 13-member
   `libuniform_compiler_pipeline_native.a` archive closure at 0 duplicates and
   0 unresolved non-libc symbols, M8A full 16-member semantic archive closure
   `libuniform_compiler_full_native.a` adding `effects.uform`, cross-module
   `c8_effect_checker_engine.uform`, and `c7_type_checker_engine.uform` at 0
   duplicate symbols and 0 unresolved non-libc symbols, M8B standalone Uniform
   compiler driver `language/compiler/src/uniform/backend/native_driver.uform`
   compiled through C5 -> SH07 -> `b3-lower-verified-core-datum-module-with-imports`,
   17-member Linux `x86_64` ELF64 archive closure
   `libuniform_compiler_full_native_m8b.a` (6 frontend + 3 semantic + 6
   middle/backend + `native_driver.o` + `uniform_rt_datum.o`) at 0 duplicates
   and 0 unresolved non-libc symbols, standalone zero-JVM host-linked
   `uniform-nativec` compiling raw `.uform` source end-to-end
   (`sh03 -> c3 -> sh05 -> sh06 -> sh07 -> authenticated_envelope -> c7 -> effects/c8 -> c9 -> c10 -> c11 -> c13 -> b3/b13 -> clang -> emitted.ll + emitted.o`)
   with Stage2 JVM execution parity and fail-closed rejections, host native
   execution parity against Stage2 JVM for
   `language/compiler/src/uniform/compiler/authenticated_envelope.uform`
   (62 functions + `authenticated-envelope-contract` def across predicates,
   `authenticated-envelope-build-template`, and
   `authenticated-envelope-verify-template` on accepted and rejected envelopes),
   `bootstrap/uniform/src/uniform/bootstrap/reader.uform` (281 functions +
   22 defs, reading real `.uform` files via capability-checked native IO into
   `sh03-read-source-unit` and `sh03-verify-reader-result`), self-compiled
   `b3_native_codegen.uform` (`b3-build-datum-runtime-llvm-module`,
   `b3-verify-datum-runtime-llvm-module`, `b3-lower-native-datum-module`,
   `b3-verify-native-datum-module`), chained `c9 -> c10 -> c11 -> c13 + b13`,
   chained M8A semantic checks `c7 -> effects -> c8`,
   and zero-JVM multi-stage native executable `m7b-native-pipeline`
   (`cli_args -> cap_read_file -> sha256_hex -> string_to_byte_vec -> reader.uform -> datum_to_edn_str -> cap_write_file -> c9..c13 -> self-compiled b3_native_codegen -> cap_write_file -> cap_exec clang -> ELF64 emitted.o`
   plus executing compiled target `compute-bundle`)
   under `:host-native-execution-harness` with `:linux-release-evidence? false`,
   and checked overflow exit 71 / divzero exit 72 / bounds exit 73 / capability
   exit 74 traps, covered by
   `bootstrap/clojure/test/uniform/self_hosting/sh18_native_scalar_execution_regression_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh19_native_datum_runtime_execution_regression_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh18_m6a_authenticated_envelope_native_execution_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh25_m6b_frontend_native_reader_and_archive_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh25_m7a_middle_backend_and_self_codegen_native_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh24_m7b_native_multistage_pipeline_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh25_m8a_semantic_closure_native_test.clj`,
   `bootstrap/clojure/test/uniform/self_hosting/sh24_m8b_full_native_source_to_elf_test.clj`,
   `bootstrap/clojure/test/uniform/compiler_probe_test.clj`, and
   `compile-and-run-host-native-llvm!` in `tools/uniform/compiler_probe.clj`),
   the C3 integrity-report cache CLI fix in
   `bootstrap/clojure/src/uniform/bootstrap_impl/components/compiler/00836-c3-reader-integrity-call.clj`,
   streaming stage-cache I/O in `tools/uniform/compiler_probe.clj`, and linear-time
   Stage2/carrier/SH03/C2/C3/C5/Core/SH07/C7/C8/00727 optimizations (including
   path compression and iterative Kosaraju SCC in `checked_core.clj`/`checked_core.uform`,
   request-local reader-owner and Stage2 plan emission scopes in `00884`/`00898`/`00900`,
   and streaming canonical digest in `00703`). Linux ELF executable linking,
   full SH-25 build-graph self-rebuild, and seedless release remain open. The
   [development workflow](development-verification.md#compiler-feedback-used-by-seedless)
   describes how to measure the frontier on current source.
2. **Build and run the compiler on the staged Linux LLVM path.** Carry the
   required source through native
   emission. Include the runtime, standard library, and build inputs needed to
   rebuild the compiler. Then use the emitted compiler to rebuild the next
   stage and compare artifacts, program results, and feature diagnostics with
   reproducible provenance. [Self-hosting completion plan](self-hosting-milestone-completion-plan.md)
3. **Verify the seedless public release.** `clojure -M:uniform self-host verify`
   exits 1 with `P18T04007` and reports `:clojure-seed-boundary? true`. The
   [P15 seed-retirement proof](artifacts/phase-15/bootstrap/p15-s23-final-seed-retirement-proof.edn)
   remains incomplete. The [Phase 18 release requirements](phase-18-binary-distribution-and-seedless-release/README.md#phase-completion-standard)
   call for the rebuilt `uniform` executable to check, run, and compile the
   core app using `.uform`, reject invalid source with stable
   diagnostics, and carry reproducibility, provenance, SBOM, and signing
   records.

The [full-language gap map](full-language-implementation-gap-map.md) tracks
the wider conformance work. The [phase roadmap and evidence ledger](implementation-roadmap.md)
and [2026-08-08 capability audit](roadmap-capability-audit.md) retain their
original stage claims and fixture reachability results.
