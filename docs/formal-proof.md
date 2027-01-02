# Replay a formal proof from source

The development command `uniform prove` takes a separate request and proof.
It compiles [the Uniform checker](../language/compiler/src/uniform/formal/kernel.uform) and runs
`replay` through the JVM Stage2 instruction executor. It writes a single EDN
receipt to stdout only after checking every supplied declaration and proof.
The command has no authority to mark a program safe or remove a runtime check.
The [Formal Proof roadmap](https://github.com/burn2delete/uniform-specs/blob/main/FORMAL-PROOF-ROADMAP.md)
tracks the separate work on verification and bootstrap.

## Try the examples

From a source checkout with the Clojure CLI and JDK, run the following commands.
The [request](../bootstrap/clojure/fixtures/formal/result-unique.request.uform)
defines a two-constructor result type and a projection. For arbitrary small
types `E` and `A`, any `r : Outcome E A` and `x y : A`, if `r = success x`
and `r = success y`, then `x = y`. The
[proof](../bootstrap/clojure/fixtures/formal/result-unique.uform)
uses symmetry, transitivity and congruence of the projection. The kernel
checks those three lemmas from the constructors of equality on each run.
The two hypotheses are bound inside the proposition. There are no open
premises.

```sh
ex=bootstrap/clojure/fixtures/formal
lib=language/stdlib/src/uniform/formal
work=$(mktemp -d)
bin/uniform prove "$ex/result-unique.uform" --request "$ex/result-unique.request.uform" \
  --library "$lib/logic.uform" > "$work/result.edn"
bin/uniform prove "$ex/result-unique.uform" --request "$ex/result-unique.request.uform" \
  --library "$lib/logic.uform" --replay "$work/result.edn" > "$work/again.edn"
cmp "$work/result.edn" "$work/again.edn"

bin/uniform prove "$ex/nat-equality.uform" --request "$ex/nat-equality.request.uform" \
  --library "$lib/logic.uform" > "$work/nat.edn"
bin/uniform prove "$ex/imported-proofs.uform" --request "$ex/imported-proofs.request.uform" \
  --library "$lib/logic.uform" --library "$lib/nat.uform" \
  --library "$lib/bool.uform" --library "$lib/list.uform" > "$work/imports.edn"
```

The second example proves both zero identities for addition. Right identity
needs structural induction. The third rechecks four
[libraries](../language/stdlib/src/uniform/formal) and uses them in seven
claims. The arithmetic proof of a particular sum is a closed computation.
Commutativity ranges over all terms of the declared natural number type.

Both commands below must exit nonzero with empty stdout. The first uses a
receipt for another judgment (`DOM19-STALE`). The second changes a proof
step while keeping the exact request (`L5-TYPE-MISMATCH`).

```sh
bin/uniform prove "$ex/result-unique.uform" --request "$ex/result-unique.request.uform" \
  --library "$lib/logic.uform" --replay "$work/nat.edn"
sed 's/eq-sym/eq-trans/' "$ex/result-unique.uform" > "$work/broken.uform"
bin/uniform prove "$work/broken.uform" --request "$ex/result-unique.request.uform" \
  --library "$lib/logic.uform"
```

Run the [regressions](../bootstrap/clojure/test/uniform/formal/replay_test.clj)
with `clojure -Srepro -M:dev-test --namespace uniform.formal.replay-test`.
The CI compiler controls include these tests. They exercise the public
dispatch, actual Stage2 plan, binding errors, shadowing, invalid induction,
stale definitions even after rehashing, injected summaries, exhaustion and
the unchanged C10 safety decision.

## Source contract

This is a bounded proof facet for [P12](phase-03-profile-system/057-p12-formal-verification-profile-specification.md)
and [DOM19](phase-09-domain-specific-computing-coverage/142-dom19-formal-verification-domain-specification.md).
The [decoder](../bootstrap/clojure/src/uniform/formal/module.clj)
reads UTF-8 `.uform` sources with the current Uniform reader. Each starts
with a named namespace declaring `:profile :formal`, `:target :proof-kernel`,
`:safety :safe`, `:facets #{:uniform.facet.proof}`, empty effects and empty
capabilities. This contract excludes reader metadata and conditionals,
duplicate keys, external effects, unsafe code, axioms, holes and oracles.

* The caller controls the request. Its `:metadata` contains exactly
  `:assumptions []` and `:libraries {module "sha256:..." ...}`. It supplies
  definitions and then one or more `(claim name proposition)` forms.
* Supply a `--library` source for each direct and transitive dependency in
  dependency order. Each `(:requires [module :refer [name ...]] ...)`
  names earlier exports. A library lists every declaration and constructor
  in `:exports` in source order. Names are unqualified and globally unique.
  Missing, extra, cyclic, duplicate and changed inputs fail. Libraries may
  provide closed theorems. All definitions and proofs replay from scratch.
* The proof uses the request namespace, inherits its imports and definitions,
  and cites its exact file digest in `(:metadata {:request-sha256 "sha256:..."})`.
  Use the lower-case SHA-256 of all file bytes including the final newline.
  It supplies exactly one `(defthm name proposition term)`, `deflemma` or
  structural proof per request in order. The explicit statement, including
  binder names, must match the caller's decoded statement. The proof cannot
  change the model. Callers must choose their own trusted request source.

## What the checker accepts

The only exported function is `replay [request evidence]`. The request has
`:binding`, `:definitions`, `:claims` and `:assumptions`. Evidence has
`:binding` and `:proofs`. Both bindings identify the module, request digest
and exact policy above. The adapter computes the file identities. For direct
calls the caller supplies the actual definition and claim trees. A digest
never supplies a term or definition.

* `Prop` has sort 0 and `(Type 0)` or `Type` has sort 1. A sort at level
  `i` has type sort `i + 1`. Source levels are concrete. A dependent product
  into `Prop` remains in `Prop`. Otherwise take the maximum of the domain
  and codomain levels. There is no type-in-type rule.
* Terms use variables, earlier constants, applications, `(forall [x T ...] U)`
  (also `Pi`), `(-> T ... U)` and `(fn [x T ...] body)`. The checker infers
  a function type, checks each argument against its domain and substitutes
  without capture. Conversion uses alpha equivalence, beta reduction,
  unfolding transparent definitions and reducing constructor matches and
  guarded recursive calls. Theorems are opaque. Conversion is conservative,
  for example on stuck matches.
* `(def name type value)` is transparent. A `definductive` declares a
  parameter telescope, optional indices, sort and constructors. Fields must
  be small. A recursive field must be the unindexed family applied directly
  to its original parameters. The checker types all other fields in the
  earlier signature. It checks each constructor's result indices.
* `(match value :motive F [(constructor fields ...) body] ...)` requires
  exactly one case per constructor. Check the motive on fresh indices and
  a fresh scrutinee, then each case at its constructed value and result
  indices. A match on a proof eliminates only into `Prop`.
* `(defrec name [x T ...] {:decreasing x} return-type body)` checks with
  the declared type opaque. The body must immediately match `x`. Every
  recursive reference must be fully applied with a direct recursive field
  of that case at the decreasing position. No self-reference is allowed in
  the motive, under a binder or inside a nested match. A requested structural
  proof must return a proposition. Its receipt records the decreasing index.
* `by` can introduce named hypotheses with `intro` or `intros`, then finish
  with `exact`, `assumption`, `rfl` or, for a closed equality, `decide`.
  These shortcuts only construct explicit candidate terms. Both equality
  shortcuts emit an application of `refl`. Conversion must still establish
  the requested right-hand side.

## Receipt and trust boundary

The [command](../bootstrap/clojure/src/uniform/formal/cli.clj)
checks the compiled plan's source, module, effects and lowering boundary.
It compares the fresh result with the exact requested conclusions and
candidate proof objects. `:uniform/explicit-proof-v1` records input digests,
claim and proof spans, the definition digest, policy, terms, empty assumption
and axiom lists, checker source, plan and compiler identities, host adapter
source hashes and a receipt digest. `--replay` always derives the result again
and compares the whole printed record including its final LF. No prior EDN
record is evaluated, deserialized or granted authority. A changed printing
environment may invalidate a record. Keep the original source inputs.

A malformed object, typing or totality failure, unsupported feature or
exhausted run yields no proof. The adapter reports a host stack overflow as
`P12-RESOURCE`. Process failure or a truncated transcript is never success.
Only a complete successful invocation is evidence.

The proof terms and checking rules are written in Uniform. The current
Clojure seed builds the plan and the JVM executor runs it. Trust still
includes the caller's model and statement, the reader, decoder, checker,
compiler, runtime, primitives and platform. Source hashes identify inputs,
without attesting to the loaded host or proving soundness. There is no
independent bootstrap, full calculus conformance, release certification,
safety discharge, JS check elision or Lean retirement here.
[SAFE15](phase-02-safety/044-safe15-safety-proof-and-certificate-model.md)
and [C10](phase-06-compiler-architecture/089-c10-safety-analysis-pipeline-design.md)
continue to govern compiler decisions.

## Provenance

The implementation adapts selected proof code from the local series
`22024ade77af485ae9ed2cd5fd2fae2b68deadd8..6416bd1887bd7fd29df4ed4cb39f15b410afbcef`.
The term format and rules derive from M1 and M5. The checked scripts draw
from M2 and M8, the source command from M3, and the libraries from M6.
The port uses main's reader and Stage2 path. It omits apostrophe-suffixed
identifiers refused by that reader. The series' host checker, imported
certificates, extended inference and recursion, interactive services,
solver bridges, C7/C10 hooks and JS elision are outside this contract.
Each future consumer must derive the exact obligation for the actual program
and check it under the authorized policy before making a decision.
