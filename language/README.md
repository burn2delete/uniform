# Uniform language project

This project owns the Uniform language and the implementation of its language
contracts. It is the permanent home for source semantics, compiler passes,
runtime services, standard-library behavior, developer tools, and language
conformance fixtures.

The language project is independent of the host currently used to execute a
compiler pass. A compiler module written in `.uform` remains a
language implementation module when the temporary Clojure seed loads or runs
it. The host is an implementation detail recorded in provenance; it does not
change semantic ownership.

## Scope

- language specifications and their accepted and rejected behavior;
- compiler stages from reader through artifact emission;
- profile, effect, capability, ownership, and safety legality;
- runtime and standard-library contracts;
- diagnostics, source provenance, and compiler conformance fixtures; and
- developer tools that expose the language contracts.

The normative contracts remain in `docs/`. This directory provides project
navigation and ownership; it does not duplicate those contracts or create a
second language definition.

## Development boundary

Language development uses focused semantic tests and affected composition
tests. It may use the Clojure seed while a Uniform implementation is being
developed. A semantic change does not become a bootstrap migration merely
because the seed executes it.

The language project does not own seed retirement, stage comparison, or the
proof that a public distribution no longer depends on Clojure. Those are
bootstrap-project outcomes consumed by the release project.

## Current source paths

The permanent implementation roots are now explicit:

- `language/compiler/src/uniform/` owns the relocated compiler semantics,
  including checked core, effects, compiler contracts, and backend families.
- `language/runtime/src/uniform/` owns the relocated runtime semantics.

These roots now contain 35 byte-identical Uniform modules: 12 backend modules,
18 compiler modules, four compiler-root modules (`checked_core`, `effects`,
`macro`, and `resolution`), and one runtime module. The physical split is
real; the remaining bootstrap paths below are mixed by behavior and are not a
bulk language ownership claim.

These roots are language-owned even when the temporary Clojure seed loads or
executes the files. Legacy filenames and APIs remain compatibility surfaces;
the host does not change semantic ownership. Further reader/syntax slices join
the same language owner only as each coherent module is extracted with its
callers, fixtures, manifests, and provenance references.

The remaining bootstrap paths are mixed by behavior, not owned wholesale by a
directory:

- `bootstrap/uniform/src/uniform/bootstrap/` still contains reader, syntax,
  diagnostic, and bootstrap-adapter portions. Permanent language semantics are
  extracted separately; stage, rebuild, release, and seed-boundary portions
  remain bootstrap-owned until extracted.
- `bootstrap/uniform/src/uniform/self_hosting/` owns stage rebuild
  orchestration, equivalence, trust, provenance, and evidence, including
  `w5_stage_rebuild_orchestrator.uform` and
  `w5_stage_equivalence_verifier.uform`.
- `bootstrap/uniform/p15_s23/compiler.uform` is mixed: compiler rule
  inventories require extraction from stage inventories, rebuild orchestration,
  and seed-retirement evidence before either side can own the resulting files.
- `bootstrap/clojure/` owns the temporary Clojure seed and its adapters and
  tooling. A seed function that implements a permanent language rule moves to
  its Uniform successor's ownership; the `.clj` seed file stays here until its
  boundary is actually retired.

The project structure map records the complete behavior-based classification
and relocation order. This entrypoint records the current physical split and
behavior-based ownership; it does not claim complete language relocation,
self-hosting, or Clojure retirement.

See [the project structure map](../docs/project-structure.md) for the current
path classification and relocation order.

## Roadmap and development commands

### Public checked scalar JavaScript compiler

Ordinary hosted/safe source with canonical target `:js-ts` can compile through
the public command to Node 20 / ES2022 ESM. The current subset is I64 and Bool,
checked addition, eager local bindings, Boolean branches, fixed-arity
nonrecursive direct calls, exports and private helpers. I64 uses native
JavaScript BigInt with signed 64-bit checks.

From the repository root, prepare the Clojure source launcher and select a
fresh output directory:

```bash
clojure -P -M:uniform
bin/uniform compile examples/checked-js/acceptance.uform \
  --target js -o target/acceptance-js
node --input-type=module -e '
  import {score} from "./target/acceptance-js/program.mjs";
  console.log(score(true, 3n, 7n).toString());
'
```

The explicit source command is `clojure -J-Xmx2g -M:uniform compile` with the
same arguments. Both `js` and `js-ts` CLI aliases preserve the canonical source
target. The CLI reads profile, target, effects, capabilities and safety from
the source; Boolean modules may declare empty effects. Fresh construction,
semantic verification and source identity checks remain authoritative.

The six emitted files are `program.mjs`, `program.d.ts`, `program.mjs.map`,
`package.json`, `manifest.edn` and `provenance.edn`. Import and call the exports
to observe behavior. Compilation-time Node validation checks syntax; actual
runtime execution and standalone copying are separate acceptance steps.
Explicit `--lowering runtime-derived` preserves the legacy route. The compiler
host remains Clojure/JVM, and unsupported programs receive owned diagnostics.
Use `clojure -M:uniform help` for the current command forms.

The [compiler guide](../docs/compiler-checked-js-modules.md) covers toolchain
setup, the exported ABI, numeric errors, and emitted artifacts. Its
[verification commands](../docs/compiler-checked-js-modules.md#verification)
exercise individual lowering rules, public dispatch, and broader acceptance.

### Existing development catalogs

Use the [current implementation roadmap](../docs/current-roadmap.md),
[full-language gap map](../docs/full-language-implementation-gap-map.md),
[component roadmaps](../docs/component-roadmaps/README.md), and [compiler
architecture phase](../docs/phase-06-compiler-architecture/README.md) for
scope and ownership. The [development verification guide](../docs/development-verification.md)
is the current command authority; its task and evidence records are not
duplicated here.

Project-scoped aliases keep focused development selection explicit. The
language and compiler catalogs are selected with `--namespace` and `--exact`:

```bash
clojure -M:language-test \
  --namespace uniform.reader.normal-dispatch-test \
  --exact actual-path-provenance-does-not-change-semantic-hashes --fail-fast

clojure -M:compiler-composition-test \
  --namespace uniform.checked-core.pipeline-test \
  --exact projection-binding-input-excludes-only-the-existing-nonsemantic-envelope-fields --fail-fast
```

For the broader current-reader development command, use the existing
`:dev-test` entrypoint:

```bash
clojure -J-Xmx2g -M:dev-test \
  --namespace uniform.self-hosting.sh07-var-reference-test \
  --exact sh07-b5-qualified-var-development-kernel --fail-fast
```

The [development verification guide](../docs/development-verification.md)
remains the command authority and defines the selected catalog scope; these
aliases do not create a second task or evidence ledger.

For current-reader development, use the canonical `.uform` extension:

```bash
bin/uniform sh07-core /absolute/canonical/path/module.uform --development-current-reader
```

Run the repository language-boundary and documentation checks when the changed
paths require them; their commands remain documented in the [development
guide](../docs/development-verification.md).
