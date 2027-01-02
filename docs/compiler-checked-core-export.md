# Export and replay a scalar Checked Core package

## Purpose

[The public application API](../bootstrap/clojure/src/uniform/compiler/application.clj)
can build a single target-neutral `scalar-select.0` graph from
[choose.uform](../examples/checked-core/choose.uform). The two requests name
the JavaScript and Silicon profiles separately. This is a study artifact.
The export stops after C6 through C10 and before C11, with no MIR, module,
image, runtime services or execution permission.
The [checked target driver](#compile-the-checked-targets) consumes this
same export and publishes only the requested development products.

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

### Produce and check the private evidence join

`export-checked-core-evidence` returns the same candidate as
`export-checked-core` plus a separately encoded
`uniform.checked-core.evidence-join/0.1.0` sidecar. The producer export has
already completed its fresh C6-C10 replay before this report is built. The
sidecar records that actual verifier result, including its check list and
diagnostics, and joins the producer's ordered site and binder facts to the
portable `nN` and `bN` records. It also carries the exact two ordered target
requests, producer and source identities, report digests, and owner and
builder pins. Its canonical bytes and `uniform-evidence-join` identity are
independent of the UC01 package bytes.

```clojure
(let [{:keys [checked-core evidence preauthorization authority]}
      (application/export-checked-core-evidence source-path)]
  (assert (= :none authority))
  (application/validate-checked-core-evidence checked-core evidence)
  (application/verify-checked-core-evidence!
   source-path checked-core evidence preauthorization))
```

The two-argument validator checks the supplied sidecar's exact encoding,
identity, ordered request bindings, producer report tuple, site and binder
facts, and joins to that supplied producer record and UC01 package. Its U05
record check recomputes the C6 artifact ID from the semantic record before
ID substitution, replays the single digest request and checks both target
admissions. It reconstructs the complete ordered identity report, resolver
coordinates, lexical tables and BindingReport. In particular, a different
in-scope read, literal value or child order cannot pass by rehashing a legal
package. The validator checks the physical receipt against the source and
provenance fields using its supplied path and file key. It does not access
the file or establish that those local observations are authentic.
Its result reports `:source-freshness :not-checked`. It does not
authenticate a producer record against current source. The four-argument
verifier first performs a fresh source replay, then validates the supplied
sidecar and preauthorization plan and reports `:source-freshness :passed`.
Neither API grants target or execution authority. The sidecar's
`"status" "validated"` describes these local joins. It is not a release
status, signature, compiler-correctness theorem, or execution grant.
Keep the sidecar separate from the portable study package and do not insert it
into the UC01 `evidence` ledger.

The scalar sidecar's complete site and binding tables preserve static source
order. Each row copies the actual checked producer facts for type, effects,
capabilities, exits, ownership, lifetime, safety, checks and span, and names
the producer form and syntax identities. The source digest is linked to both
the package provenance record and the checked producer's source parent. Every
request wrapper retains the unchanged request object and its exact request
identity in JS-then-Silicon order. Recomputing sidecar bytes and hashes after
changing a type, annotation, owner pin, report diagnostic, binding mapping,
request, or source digest does not make the altered sidecar match its supplied
producer and package.

### Detached preauthorization plan

The export returns a second, private companion at `:preauthorization` with
kind `uniform.checked-core.preauthorization-plan` and schema `0.1.0`. Its
closed fields are `authority`, `evidence`, `exportJoin`, `integrity`, `kind`,
`requests`, `requestIds`, `schema`, `status`, and `studyPackageDigest`. It is
not the UC01 package and does not change the 9,443 study bytes. Its status is
`proposal`. Its authority is `none`. The existing study trust remains
`design`, the evidence seal remains null, and both request seals remain null
with empty grants.

The plan projects the C6 and export rows into a copy of the study evidence
ledger, then recomputes `integrity.evidenceId = ID("evidence", evidence)`.
The C6 row names the one actual C6 digest request, its version, owner and
ordered input closure, and uses the raw verifier report ID as its digest. The
raw verifier request count is one. Its root is the exact `{:digest-ref 0}`
reference resolved to the checked artifact ID. This request is separate from
the plan's two target requests. The export row digest is the raw SHA-256
of the canonical `exportJoin` projection. That projection binds the ordered
site and binding joins, source/Core/provenance identities, producer core and
report binding, and owner/builder pins. It excludes request identities,
evidence ID, package digest, producer receipt ID, binding/identity report IDs,
MIR and target products, so its digest cannot depend on the requests it helps
authorize. The study's two complete request maps are copied in JS-then-Silicon
order. Each changes only `evidenceId`, and both request IDs are recomputed over
their full maps.

The local C6 report binding commits to the exact raw verifier report, its raw
report identity, report version, ordered resolved input closure, owner source
hashes and builder pins. The local parent registry has closed owner and builder
key sets and accepts only string digests. This check ties the producer report
to the actual C6 invocation without changing the historical report identity
used by the existing binding and identity reports.

`validate-checked-core-preauthorization` accepts three arguments and
recomputes the plan evidence, export projection, evidence ID, and both ordered
request preimages. `verify-checked-core-evidence!` accepts four arguments and
adds one fresh source replay. It returns `:status :proposal`, `:authority
:none`, source freshness, plan digest/ID, evidence ID, request IDs, and the
sidecar digest/ID. These are consistency and replay results only. They do not
seal a request, start a target driver, or claim semantic correctness. The
existing C7-C10 pass rows remain `required/unassigned`. The export join
preserves their observed facts without fabricating separate pass reports.

### Resolve producer references

The private receipt is version 2 and remains tied to the exact source digest,
owner revisions and builder pins in its parent projection. Re-export version
1 receipts from source. Earlier version 2 receipts that predate the
raw C6 report and binding fields are also insufficient for U05, so re-export
those from source. U03 compatibility controls require the current v2 producer
views. The portable schema, package bytes and request policy stay unchanged.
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

The direct package verifier checks that the request table is a vector before
counting or traversing it. A malformed non-vector returns the stable
`U02-REQUEST-COUNT` refusal with `expected: vector` and no count value, rather
than leaking a host collection exception or class name. A vector with the
wrong number of requests returns the same diagnostic with its observed count.

## Prepared multi-target job boundary

`prepare-checked-core-targets` validates the exact package and both target
entries, then returns a process-local opaque job. These calls use the JS
request (`js-ts`, profile `js.checked.0`) and the Silicon request
(`silicon-i64`, profile `silicon.inet-i64-uma64.0`) already committed by the
source policy.

```clojure
(let [prepared (application/prepare-checked-core-targets source-path)
      job (:job prepared)
      js-request {:module "convergence.scalar" :export "choose" :entry "e0"
                  :target "js-ts" :profile "js.checked.0"
                  :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}
      js (application/specialize-checked-core-js job js-request)
      replay (application/verify-checked-core-js-specialization
              job (:mir js) (:receipt js))
      silicon (application/forward-checked-core-silicon job)]
  {:core-id (:core-id prepared)
   :package-request-ids (:package-request-ids prepared)
   :evidence-request-ids (:request-ids prepared)
   :mir-verifier-status (get-in js [:mir :verification-status])
   :c11-verification-status (get-in js [:verification :status])
   :receipt-replay-status (:status replay)
   :silicon-c11-products (:c11-products silicon)
   :authority (:authority prepared)})
```

The two ordered ID vectors are separate request identity domains. The
`package-request-ids` hash the package's target requests; `request-ids` hash
the evidence-bound preauthorization plan requests. They are JS then Silicon
and are not interchangeable, even when they name the same target and profile.
The plan remains a proposal with no authority, the package request seals are
null, and target entry validation is `:validated`. The C11 MIR
builder leaves `:verification-status :pending`; a separate C11 verifier
returns `:verification :status :passed`. Receipt replay also returns
`:status :passed` only after rerunning the current C11 verifier and matching
the exact MIR and receipt. None of these results seals a package request or
grants target execution authority. Silicon forwarding returns the package
bytes with `:c11-products 0`; it does not build or verify MIR or run hardware.

The canonical ingress checks one exported root, its declaration, the
ordered parameter identities, the scalar signature and the postorder
body before construction. A missing root, renamed export or inconsistent
signature fails with `C11-MODULE` on both construction and verification.
Function and operation capability references use the builder's
`<node-id>:capability-fact` keys. The receipt binds the full current
owner source and the two scalar function records from its compiled plan,
`c11-build-scalar-functions-mir` and `c11-verify-scalar-functions-mir`.
Changing either record invalidates replay. The v2 source loader's own
generic function identities are outside this receipt.

Every consumer checks that the supplied value is the exact plain `Object`
job type before using it as a key in the private weak identity registry. `nil`,
collections, strings, keywords and objects of other classes receive
`U07-JOB` before registry access. An unrelated plain `(Object.)` passes the
class check but is absent from this process's registry, so it also receives
`U07-JOB`. The job is not serialized and conveys no authority outside the
process that created it.

The prepared job owns the source snapshot's package, evidence and
preauthorization data. Editing or deleting the application source after
preparation does not change that snapshot; run preparation again to produce a
job for the changed source. Forwarding returns a copy of the exact original
UC01 bytes and does not run C11. JS specialization and receipt replay invoke
the currently pinned C11 owner source on the prepared data; they do not reopen
or reread the application `.uform` file. Each JS receipt includes current C11
owner identities, so changing the C11 owner invalidates an old receipt for
current-owner replay; specialize and replay again against that owner. A
disposable-source regression prepares the job, deletes the application file,
then completes Silicon forwarding, JS specialization and receipt replay. The
C11 owner-source lookup remains required and is performed independently for
each C11 operation.

At C11 ingress, the canonical `:core-nodes` field must be a vector before
operation traversal, `first`, `rest` or carrier-size checks. A malformed
carrier is rejected as `C11-MODULE` / `:canonical-core-node-carrier`. The
diagnostic builder also avoids traversing a malformed carrier while deriving
source context, so direct C11 requests return the owned refusal instead of a
host collection exception.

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
recomputed hashes over malformed tables and malformed source occurrences,
process-local job identity, C11 non-vector carrier refusals, direct refusals
for unsupported `throw`, `cleanup`, `global` and `closure` operation tags, and
prepared-job target work after deletion of the application source file.
The public checkout needs no external project source or credentials.

## Compile the checked targets

Use a clean source checkout and a fresh relative output directory. Each
invocation owns one preparation and one publication. The source still
declares both targets. A command chooses which products to emit without
changing that declaration. Use `clojure -M:uniform compile --help` to
inspect current targets if a packaged launcher is selected. A plain `--target js` retains the
[hosted route](compiler-checked-js-modules.md).

### JavaScript

The JS projection needs the ordinary compiler and Node 20. The public
checkout has no dependency on the optional Silicon tools.

```sh
src=examples/checked-core/choose.uform
bin/uniform compile --help
bin/uniform compile "$src" --target js --lowering checked-core -o target/selector-js
node --input-type=module -e '
  import {choose} from "./target/selector-js/program.mjs"
  console.log(choose(true, 9007199254740993n, -3n))
  console.log(choose(false, -3n, -9223372036854775808n))'
```

Expect `9007199254740993n` and `-9223372036854775808n`. The export checks
arity before inspecting arguments, then primitive Boolean, then type and
signed range for each BigInt in order, including the unselected operand.
There is no Number coercion. The first violation throws a
`UniformABIError` before entry. Its own enumerable fields include
`name`, `kind` and `origin` (logical path and exact byte digest).
An `:arity` error adds expected and actual arities. A `:type` or
`:range` error adds zero-based `argumentIndex`, `expected` and
`actualType`. A malformed target result raises `UniformTargetError`.
The source itself is pure.

[The application adapter](../bootstrap/clojure/src/uniform/compiler/application.clj)
takes the JS projection of the live prepared job through C11 and keeps its
pending builder stamp separate from the passed verifier report. The
[backend](../bootstrap/clojure/src/uniform/backend/js_checked_mir.clj) uses
the current C14, B1 and B6 builders and their separate verifiers. It checks
the JS syntax, validates the job and C11 receipt again and rechecks all the
owners and the physical source before publication. Changing or deleting
that source invalidates emission from this job even though the pure U07
snapshot operations above can still inspect it.

A caller with a prepared job may also emit just the six JS files using
`application/checked-core-to-js-module!` with that job and
`{:output-path "target/selector-module" :target :js-ts :runtime :node20
:language :es2022 :module-format :esm}`. A descriptive handoff, MIR,
receipt or caller-supplied verifier cannot substitute for the job.

### Optional Silicon driver

Install the separately distributed driver interface
`uniform.selector.driver/0.1.0` in a trusted, isolated tool checkout.
Set `UNIFORM_SILICON_ROOT` to its absolute repository root and
`UNIFORM_SILICON_NODE` to its absolute Node executable (tested with
24.18.0). Leave Node 20 on the compiler PATH for JS. The installation
needs the matching generated board, Lean 4.37.1, Lake, the two native
importer tools and their checked source closure. Run the provider's
offline refinement check before registration. Use an installation
controlled by the caller, with no concurrent writers. These environment
variables select executable tools. Do not point them at an untrusted
source tree.

```sh
bin/uniform compile --help
bin/uniform compile "$src" --target silicon-i64 --calendar fixed -o target/selector-fixed
bin/uniform compile "$src" --target js --target silicon-i64 \
  --calendar scheduled -o target/selector-joint
```

The registered target is `silicon.inet-i64-uma64.0`, machine
`uniform-silicon-inet-i64-uma64-128b-v0`, one context, 64 GiB unified
memory. The [transport](../bootstrap/clojure/src/uniform/compiler/silicon_target.clj)
pins its script closure, both registration digests and the ABI. The selected
registration binds the registry, descriptor, board, runtime and exact
calendar configuration. The two configurations need distinct identities
even when they produce identical ROM bytes. No calendar is implicit.
The driver invokes the independent importer on the unmodified UC01 package
and source. A second process rebuilds and compares the complete static
product. The host also checks source and request identities, configuration,
ordered ports, static bounds, encoding and raw ROM digest. The Silicon-only
request makes no C11 or JS product. Local executables, child processes
and filesystem integrity remain trusted. No request contacts a device.

### Publication and refusals

The [driver API](../bootstrap/clojure/src/uniform/compiler/checked_targets.clj)
accepts exactly `:source-path`, `:targets`, `:calendar` and
`:output-path`. Supply a nonempty subset of `[:js-ts :silicon-i64]` in
that order. Use `nil` for JS alone. CLI aliases `js` and `js-ts` denote
one request. The CLI normalizes target order, rejects duplicate aliases,
conflicting lowerings, destination overrides and unsupported targets. Use
a fresh single relative name or a path below `target/`. Work in a private
directory with one writer. Publication requires an atomic directory rename.

| Files | What to inspect |
| --- | --- |
| `source.uform`, `checked-core.uc01` | Exact input and common package |
| `evidence.uc01`, `requests.uc01` | Evidence join and unsigned two-request plan |
| `program.mjs`, `program.d.ts`, `package.json`, `program.mjs.map` | JS, public types, ES module metadata, source map with exact byte spans and UTF-16 positions |
| `manifest.edn`, `provenance.edn` | JS schema 2, both request domains, C11 receipt, compiler owners and verifier reports |
| `program.rom`, `silicon.uc01` | 16 bytes per instruction, little-endian, and the verified static descriptor with image hex |
| `targets.uc01` | Closed inventory, byte digests and lengths, ordered target rows and result ID |

Only the requested rows and their artifacts are present. The result ID
uses domain `uniform.checked-targets` over the inner `result` object. The
inventory excludes its own envelope. UC01 decoding uses an explicit stack
and checks strict key order and canonical escapes as it reads. Byte limits
belong to the transport. The two request ID domains remain
distinct. Preserve checkout-specific evidence with its own job and keep
source-bearing artifacts private. The manifest records syntax validation
only. Execution, model proofs and installation require independent evidence.
Every product is unsigned with no admission, execution or deployment grant.

Try a missing calendar, a single-target source, an unavailable driver or
a pre-existing output. Expect a structured refusal and no new output.
`U08-REQUEST` covers invalid API shapes and `U08-SILICON` covers driver
refusals. Parser, source and backend failures retain their owning diagnostic.
The [publication tests](../bootstrap/clojure/test/uniform/compiler/checked_targets_test.clj)
include a synthetic transport for both calendars. They run the actual
image checks, alter the ROM and request, and force replay disagreement
after JS staging. These tests need no installed assembler. The [backend tests](../bootstrap/clojure/test/uniform/backend/js_checked_mir_test.clj)
execute Node, inspect receipts and source maps, and reject substitutions.
Run both and the existing public API suites with Node 20 on PATH.

```sh
clojure -M:dev-test --namespace uniform.compiler.checked-core-application-test \
  --namespace uniform.compiler.checked-targets-test \
  --namespace uniform.backend.js-checked-mir-test \
  --namespace uniform.compiler.application-test --namespace uniform.cli-test
```
