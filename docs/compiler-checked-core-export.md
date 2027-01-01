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

### Read the local identity reports

The producer receipt retains two canonical records. Inspect them in memory
after a successful replay. Their digests cover the UC01 bytes of each report.
Neither record is added to the portable package.

| Producer key | What to follow |
| --- | --- |
| `:identity-report` | `uniform.export.subjects.0` joins the verified scalar function, definitions and expression occurrences to their semantic subjects and origins. The three roots identify the module `m0`, declaration `d0` and entry `e0`. |
| `:binding-report` | `uniform.export.bindings.0` links C5 definitions and uses to their checked scalar records. Each binder retains all its local reads, ranked across the expression in static order, including the other arm of an `if`. An unused binder has no reads. |

For `choose`, follow the initializer of `b3` to `n1`. It tests `n2` (a read of
`b0`) and selects `n3` or `n4` (reads of `b1` and `b2`). The body `n5` reads
`b3`. The [identity projection](../bootstrap/clojure/src/uniform/compiler/checked_core_identity.clj)
accounts for eleven producer rows, including `f0`, four binders and six
expression sites. This scalar producer consumes a checked Bool directly.
It has no separate generated truth conversion. Its local digests cannot
authenticate a different compiler path or an earlier single-target export.

The [binding projection](../bootstrap/clojure/src/uniform/compiler/checked_core_binding_report.clj)
uses source coordinates and resolved identities, so repeated spellings and
identical values can still name different binders. Report indices are
producer coordinates. Portable identities use their own namespaces. Keep
the reports with the exact source and compiler receipt for local replay.
Changing either report and recomputing the hashes still fails fresh replay.

### Resolve producer references

The local receipt is now version 2. Re-export version 1 receipts from source.
The portable schema, package bytes and request policy stay unchanged.
`:binding-producer-tables` holds the two versioned views below. Each
`artifact` in a typed producer reference names the corresponding view,
whose header binds it to the original verified producer.

| Reference | Table and key |
| --- | --- |
| C5 definition | In `:resolution-index-projection`, look up `ordinal` in the complete `definitions` vector and match `bindingId`. This includes built-ins. |
| C5 use | In the same view, look up `symbolIndex` in `rows` and match `syntaxId` and the target binding. This is the unfiltered SH07 resolution vector position. It makes no historical symbol-index claim. |
| C6 definition | In `:subject-index-projection`, look up the local class index in `bindings` and compare the node digest. |
| C6 read | In the same view, index `expressions` including all non-read sites. Check the node digest and the link to the C5 use. |

The two UC01 identity domains are
`uniform.c5-sh07-resolution-index-projection.v1` and
`uniform.scalar-c6-index-projection.v1`. C6 also records the `functions`
class. The checked function uses the C5 declaration syntax under the
enclosing form. Ordinary occurrences use the SH07 form coordinate. Both
retain the enclosing syntax digest. Node and origin identities use
`scalar-producer-node` and `scalar-producer-origin` before the portable join.

Expression records are built in reverse preorder so each immediate child
already has a producer digest. Each conditional commits to its test, then
arm and else arm in order. Each let records its ordered definitions,
initializer digests and body digest. Binding records identify their
initializer when present. The function records parameter digests and the
body digest. No row embeds a descendant tree. The returned table stays in
preorder, including dead arms and unused binders.

Subject inputs are ordered by source, C2, C3, C4, C5, projection binding,
semantic projection, checked producer, fresh verifier, C5 view and C6 view.
Binder and read rows append the binding report digest. A local read's
`sourceOrder` counts just the reads across all branches. None of these
vectors includes execution inputs or an export result digest.

The local `:physical` map binds the source and provenance identities to the
source directory, canonical path, observed filesystem key and content
digest. The `physical` domain produces `:physical-id`. Replay the receipt
against the same file. Moving or replacing it requires a new receipt.
The [secure source reader](../bootstrap/clojure/src/uniform/c2_pass_cache/source_snapshot.clj)
returns the key checked around the double read with those exact bytes.
The requested and canonical spellings must agree on that identity at
capture and recheck. Filesystem keys are host-specific. A missing key fails
closed. The normal cache snapshot and semantic key stay unchanged. This
relies on the host and filesystem checks during those reads. It does not
assert continuous monitoring of the directory.
Keep the map and its digest out of distributed packages and diagnostics.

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

## Explicit consumer entry validation

`uniform.compiler.application/verify-checked-core-entry` exposes the WP-U04
consumer check over the decoded package alone. It does not accept or inspect
the local producer receipt or the U03 reports. The package descriptor used
for this check includes an explicit entry request. It is a closed map with
string values and an ordered vector of types. A Silicon request looks like
this.

```clojure
{:module "convergence.scalar"
 :export "choose"
 :entry "e0"
 :target "silicon-i64"
 :profile "silicon.inet-i64-uma64.0"
 :parameter-types ["Bool" "I64" "I64"]
 :result-type "I64"}
```

The JavaScript request uses `:target "js-ts"` and `:profile "js.checked.0"`.
The two-argument form recanonicalizes the decoded package. Keep the original
bytes and use the three-argument form to check exact canonical encoding.

```clojure
(application/verify-checked-core-entry package request)
(application/verify-checked-core-entry package-bytes package request)
```

Validation explicitly follows the requested module export, declaration,
function, entry and case. It compares the entry, case and function type
signatures and their parameter bindings in order. It independently checks the
nominal node and binding tables, all static node references, both conditional
branches and sequential `let` scopes. The returned `:graph` lists every
static site in table order, each site's ordered references, and each local
read's binding ID and type. `:parameters` records each ordinal and its binding
ID, defining case and type. A let site also lists each `{binding, initializer}`
pair in source order. A literal site names its constant. The result includes
the selected request ID, Core ID and package digest. These are static sites,
and one static site may be reached in many dynamic invocations.

The check rejects an unknown or mismatched selection with a stable `U04-*`
diagnostic. Structural, scope and type failures retain the package validator's
`U02-*` diagnostic. It reports validation facts with `:authority :none` and
does not compile, lower, install or run the program. This package-only check
cannot tie a same-typed in-scope read to the source spelling. Source-to-Core
identity correspondence remains a separate producer/source proof obligation.
When using the two-argument form, the caller's decoder must already have
enforced strict canonical UC01 decoding.

## Regression checks

```sh
clojure -J-Xmx2g -M:dev-test --progress \
  --namespace uniform.compiler.checked-core-application-test \
  --namespace uniform.compiler.checked-core-identity-test \
  --namespace uniform.compiler.checked-core-binding-report-test \
  --namespace uniform.compiler.checked-core-export-test \
  --namespace uniform.compiler.scalar-source-test
```

These checks exercise exact bytes and identities, source policy, binding
shadowing, stale products, invalid branches, tampered digest requests,
recomputed hashes over malformed tables and malformed source occurrences.
The public checkout needs no external project source or credentials.
