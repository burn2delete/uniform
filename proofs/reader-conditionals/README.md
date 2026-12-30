# Check reader selections against the Lean model

Run from the Uniform checkout with Lean 4.37.1 on the path and a sibling
[uniform-specs](https://github.com/burn2delete/uniform-specs/pull/1)
checkout containing `reader-conditionals/proofs`. The compiler itself
requires neither Lean nor a second checkout.

```sh
clojure -J-Xmx2g -J-Xss5m -M proofs/reader-conditionals/verify.clj --suite \
  ../uniform-specs "$(command -v lean)" "$(command -v leanchecker)"
```

The suite builds the shared model and [Receipt.lean](Receipt.lean) once
in a temporary directory. [Audit.lean](Audit.lean) checks the eleven required
theorems and the transitive axioms of every declaration in the receipt
module. Supplying the optional final argument replays the compiled module
and its imports in a fresh kernel. The runner removes temporary inputs
and build products on success or failure.

To validate one source under a locked descriptor or the first destination
in a matrix, supply its source path, descriptor file, backend, build mode,
specs checkout and Lean executable.

```sh
clojure -J-Xmx2g -J-Xss5m -M proofs/reader-conditionals/verify.clj \
  examples/reader-conditionals/portable.uform examples/reader-conditionals/node.edn \
  js-ts reproducible ../uniform-specs "$(command -v lean)"
```

## What the checker compares

The suite requires a specific outcome for every
[fixture](../../examples/reader-conditionals). Positive cases exercise JVM
and JS namespace dependencies, two implementations of a portable module,
nested bindings, version selection, quoted data, attached metadata and
typed scalar JS code. The refusal
cases cover unknown, unmatched and duplicate selectors, a missing version,
conditional authority, splice shape and position, selected maps and bindings
and unauthorized, unknown or unsupported declared targets. They also
cover invalid metadata, reserved keys, single-form payloads and the order
of failures in nested selections, maps and bindings. One span follows a
multibyte UTF-8 comment.

1. The runner invokes `read-views!` and the current SH03 entrypoint
   `compiler-c2-reader-file-artifact-current` on the same source under
   one build request with a fresh receipt scope for each invocation.
2. For each accepted path the checker runs `Admission.checkModule` on
   the raw occurrences, registry, descriptor, backend and mode. It requires
   target, declared targets, portability, selected tree, decision rows,
   spans, original IDs, child order and occurrence edges to agree. It also
   requires a separate compilation of the manually projected module.
3. The soundness proofs turn successful comparisons into equalities.
   `verifyAcceptedInput_agreement` proves that two verified receipts for
   the same raw syntax and configuration agree on the selected syntax,
   decisions, occurrence relationships and authority. The runner compares
   both complete records except for the additional authenticated C2 binding.
   `verified_receipt_matches_manual_compilation` relates an accepted receipt
   to the resulting manual forms and original root IDs. The suite rejects
   changes to selected syntax, a decision index, occurrence IDs or edges,
   a substituted lock bit and a different well-formed active artifact ID.
   The bridge also rejects a change to just the metadata on a selected
   value, which ordinary structural equality would miss.
4. For a refusal, the runner catches each entrypoint's exception and
   requires both receipt scopes to be empty for that source. The adapter
   encodes the lossless seed occurrences and an empty selection. Lean compares the diagnostic codes
   and exact byte spans against the model. For no match and missing
   versions it also checks both reported destinations and enclosing
   dispatch spans, including the platform whose version was missing.
   It rejects a mutation that removes the requested platform facts.
   Empty fields in the adapter record establish its shape. Tests check
   for absence of dependency loads, macro execution and artifact publication
   at the corresponding compiler boundaries.

## Trust boundary

The [bridge](../../tools/uniform/reader/conditionals/proof_bridge.clj)
checks the source digest, revision bindings and complete normalized
invocation descriptor. For active C2 it recomputes the source artifact,
selected products, selection receipt and active view IDs with Uniform's
canonical hash functions. It checks that the selected C2 data matches the
active artifact's product record. Lean checks the supplied identities and
structural relationships, including admissibility of selected annotations
and their targets. The bridge checks that the host value actually carries
the metadata specified by those two selected children. Lean relies on the
runner for the origin of those products and on Uniform for canonical hashes
and the byte-to-C2 parse.

This is translation validation for individual compiler invocations.
The general laws of selection and projection live in the shared model.
Tests in Uniform separately exercise phase ordering, portable checking,
cache isolation and generated code.
