# Export and replay a scalar Checked Core package

## Purpose

[The public application API](../bootstrap/clojure/src/uniform/compiler/application.clj)
can build a single target-neutral `scalar-select.0` graph from
[choose.uform](../examples/checked-core/choose.uform). The two requests name
the JavaScript and Silicon profiles separately. This is a study artifact.
The export stops after C6 through C10 and before C11, with no MIR, module,
image, runtime services or execution permission.

## Inputs and dependencies

Use the Clojure seed from a complete checkout. The only API argument is a
regular UTF-8 `.uform` source path. Source must declare the core profile,
both targets, no effects, no capabilities, safe mode, and the single export
`convergence.scalar/choose`. Its parameters have types Bool, I64, I64 in
that order. Its result has type I64. The body admits Boolean and signed
64-bit integer literals, resolved parameter and local reads, sequential
`let` and three-operand `if`. This export path checks the exact source
token for an integer against its minimal signed decimal text. Use `7` and
`42` here. The reader can also parse `+7` and `0x2a`, but those spellings
fail the export check with `U02-SOURCE-SPELLING`.

Both arms must check even when the condition
is constant. A binding becomes visible after its initializer and can shadow
a previous binding. The [L1 symbol rules](phase-01-core-language/011-l1-surface-syntax-specification.md)
allow `/` itself as a local spelling. Reading that local performs no division.
Qualified names such as `a/b` remain invalid here.
Unsupported code, imports, services, arbitrary target
policies and caller-supplied intermediate products do not enter this route.

Run this at the repository root. The last expression writes a new file
without replacing a prior artifact.

```sh
clojure -J-Xmx2g -J-Xss5m -M -e '
(require (quote [uniform.compiler.application :as app]))
(let [p "examples/checked-core/choose.uform"
      product (app/export-checked-core p)
      check (app/verify-checked-core-export! p product)
      file (.toPath (java.io.File. "choose.uc01"))]
  (prn (select-keys check [:status :authority :digest]))
  (prn (get-in product [:package "integrity"]) (:request-ids product))
  (java.nio.file.Files/write
   file ^bytes (:bytes product)
   (into-array java.nio.file.OpenOption
               [java.nio.file.StandardOpenOption/CREATE_NEW])))'
```

## Outputs and identity

| Field | Meaning |
| --- | --- |
| `:package` | String-keyed object with `kind`, `schema`, `status`, `core`, `provenance`, `evidence`, `requests` and `integrity`. |
| `:bytes`, `:digest` | Exact UC01 interchange file and its SHA-256. Write only these bytes, with no newline. |
| `:request-ids` | Two identities in fixed order, `js-ts` then `silicon-i64`. Each covers the full request including its null seal. |
| `:producer`, `:producer-id` | Local replay record and identity. These bind compiler owners, front-end parents, verification, sealed Core, source admissions and both request commitments. Keep these local. |

The example emits **9,443 bytes**. These values serve as public regression
vectors for schema `0.1.0` with operation registry revision `0.2.0`.

```text
file  sha256:9e60dc893b01747397133b50226f410bb7d0ade36e0b209050f143b32af94bd7
core  sha256:111fe477debd3218e4b9dce79e907780a4e1aa0b351ee558f13168f79185eed9
```

[UC01](../bootstrap/clojure/src/uniform/compiler/uc01.clj) encodes exact
UTF-8 strings, Boolean values, null, arrays and objects. Keys sort by
unsigned UTF-8 bytes. Integers use canonical decimal strings, including
both I64 limits. Arrays preserve occurrence order. Identities use separate
domains for Core, source closure, provenance, evidence, requests and
authorization inputs. A fresh checkout can change local owner identities.
Moving identical source bytes preserves the portable package. Changing only
private names or spacing preserves the normalized Core, with changes to
the affected source and provenance records. Swapping the operands of this
selector changes the Core.

## Construction and trust

1. The [source-only constructor](../bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00744a-selector-checked-core-export.clj)
   snapshots the source, checks each target independently, and obtains fresh
   reader, syntax, expansion and resolution products. The private scope key
   for dual-target expansion never grants a backend permission.
2. The pinned [Uniform scalar builder and verifier](../language/compiler/src/uniform/compiler/scalar_select_checked_core.uform)
   check parameter and local identities, both branches, types and the closed
   pure copy-only facts. The host seals the digest request and reconstructs
   the parents for a second pass. The verifier checks the supplied template
   and request graph against the rebuilt result.
3. [Evidence projection](../bootstrap/clojure/src/uniform/compiler/selector_evidence.clj)
   joins the resolved reads to definitions and compares them with
   [reader occurrences](../bootstrap/clojure/src/uniform/compiler/scalar_source.clj).
   The [exporter](../bootstrap/clojure/src/uniform/compiler/checked_core_export.clj) numbers the checked tree and its
   bindings, checks closed tables and links, and serializes the package.
   Each authorization commitment includes the header and exact request
   with null seal, binding all four identities, target and grants.
   Both requests require an empty grant array. The function span must
   enclose its body, and each expression span must enclose its children.
4. `verify-checked-core-export!` checks the candidate against a fresh
   export of the specified source, including the local producer record.
   Use it for offline reproduction. The in-memory package check alone
   cannot authenticate origin or replace an independent byte decoder.

The portable status is `proposal`. Pending pass records, empty grants and
null seals are deliberate. A digest or a successful replay confers no
authority. The host, pinned compiler sources and current-source checks
remain trusted. Compiler preservation and target execution remain open.
The [existing MIR](compiler-compositional-scalar-mir.md) and
[JavaScript module](compiler-checked-js-modules.md) APIs retain their
single-target requirements.

## Regression checks

```sh
clojure -J-Xmx2g -M:dev-test --progress \
  --namespace uniform.compiler.checked-core-application-test \
  --namespace uniform.compiler.checked-core-export-test \
  --namespace uniform.compiler.scalar-source-test
```

These checks exercise exact bytes and identities, source policy, binding
shadowing, stale products, invalid branches, tampered digest requests,
recomputed hashes over malformed tables and malformed source occurrences.
The public checkout needs no external project source or credentials.
