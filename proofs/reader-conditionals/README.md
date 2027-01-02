# Check reader selections against the Lean model

Run from the Uniform checkout with Lean 4.37.1 on the path and a sibling
[uniform-specs](https://github.com/burn2delete/uniform-specs/pull/1)
checkout containing `reader-conditionals/proofs`. The compiler itself
requires neither Lean nor a second checkout.

```sh
clojure -J-Xmx2g -J-Xss5m -M proofs/reader-conditionals/verify.clj --suite \
  ../uniform-specs "$(command -v lean)" "$(command -v leanchecker)"
```

The runner builds the shared model and the implementation proofs in a
temporary directory. [Audit.lean](Audit.lean) checks the required theorems
and the transitive axioms of every declaration in those implementation
modules. Supplying the optional final argument replays the complete import
tree of [Implementation.lean](Implementation.lean) in a fresh kernel. The
runner removes temporary inputs and build products on success or failure.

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
typed scalar JS code. A namespace without an explicit target accepts the
JVM and rejects JS. Competing errors in the namespace header, the target
request and spliced declarations must point at the first offending
occurrence in [authority order](https://github.com/burn2delete/uniform-specs/blob/3b2201842709fe5d8de735bb97dce9f9bb5677f6/reader-conditionals/README.md#namespace-authority-and-diagnostic-order).

The reader requires a complete pair list first. It then checks each
splice payload's outer container before inspecting
that pair's selector literals. A list such as `(probe)` in a selector
fails before namespace authority. A bare symbol such as `flag` reaches
the later grammar check only if the namespace passes.

The refusal cases cover unknown, unmatched and duplicate selectors, a
missing version, conditional authority, splice shape and position, selected maps and bindings
and unauthorized, unknown or unsupported declared targets. They also
cover invalid metadata, reserved keys, single-form payloads and the order
of failures in nested selections, maps and bindings. A malformed or
unknown operand must be diagnosed before backend support, and a valid
but unsupported alternative still fails even when the first one matches.
One span follows a multibyte UTF-8 comment. The selected binding cases
require the first invalid pattern or odd vector to win over an unmatched
body selector, including through metadata and conditional operators.
The [quoted namespace example](../../examples/reader-conditionals/quoted-namespace.uform)
checks that a namespace used as data cannot redefine the header.

In [syntax-quote.uform](../../examples/reader-conditionals/syntax-quote.uform)
the reader selects the initializer and splices template data. It preserves
the binding placeholder for C4, including under backtick and a selected
operator. Changing the operator to an ordinary call exposes an invalid
binding. Both spellings still reject a splice as the template itself.

In [quoted-occurrences.uform](../../examples/reader-conditionals/quoted-occurrences.uform)
both configurations must pass C2 with two distinct original occurrences.
On the JVM the selected values are equal. The [macro test](../../bootstrap/clojure/test/uniform/reader/conditionals_test.clj)
checks that conversion to quoted data then reports both locations under
D-16. On JS both values are different and expansion succeeds. The C2
proof stops before the datum equality check.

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
   to the resulting manual forms and original root IDs.
   `verified_receipt_has_valid_destination` requires descriptor admission
   even for a module with no dispatch. The checker and
   `verified_receipt_preserves_manual_authority` compare the raw namespace
   and protected occurrences retained by both projections. The suite rejects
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

## Decimal version comparison

[VersionRefinement.lean](VersionRefinement.lean) formalizes the decimal
algorithm in [the Uniform reader](../../language/compiler/src/uniform/compiler/reader_conditionals.uform).
For any two strings, `compareDecimalVersions_refines_parser` proves that
the streaming digit and dot checks, zero removal, component length and
lexicographic comparison and implicit zero padding give the shared
parser's result. This includes rejection on either side. The code has
no fixed-width limit on a numeric component.

The theorem compares two Lean functions. It takes the reader algorithm
as its subject. The Uniform source and its execution by the compiler
are outside this proof. The [selector tests](../../bootstrap/clojure/test/uniform/reader/selectors_test.clj)
exercise the actual Uniform functions with the shared corpus and long
inputs. In addition, `--suite` invokes Stage2 `rc-version-compare` for every
ordered pair of decimal spellings in the shared cases, including invalid
inputs. [VersionReceipt.lean](VersionReceipt.lean) proves that acceptance
requires the specified integer order and both canonical strings. A verified
`RC-VERSION` means at least one input fails the shared parser. The runner
changes orders, reported spellings and outcomes to check these comparisons.
The bridge supplies the actual Stage2 results and original arguments.

## Check a portable application

Run a separate comparison on the checked scalar source route. The
[example matrix](../../examples/reader-conditionals/portable-matrix.edn)
requests JS with Node 20.10 and includes JVM 22 and JVM 23.

```sh
clojure -J-Xmx2g -J-Xss5m -M proofs/reader-conditionals/verify.clj --matrix \
  examples/reader-conditionals/portable.uform \
  examples/reader-conditionals/portable-matrix.edn \
  ../uniform-specs "$(command -v lean)" "$(command -v leanchecker)"
```

1. The [matrix bridge](../../tools/uniform/reader/conditionals/matrix_bridge.clj)
   rotates the locked requests through the real current-source application
   constructor. Every destination is primary once. For this example that
   means three requests and nine checked application constructions. The
   runner never takes a saved application or receipt as input.
2. Recompute the primary application ID with and without its portable
   report. Compare every report against the independently rebuilt rows,
   including source bytes, Core and application IDs, normalized destinations
   and selected decisions. Replay both readers on each primary request.
   Require the application's entire reader receipt to equal the active
   C2 replay at the same canonical path. Check refusal when the projection
   identity, first decision's original span or selected branch ID is removed.
3. Recheck each application individually for its public signatures. Compare
   one checked application per target, then replace the representative for
   each additional version. [ReplacementSound.lean](ReplacementSound.lean)
   proves the coverage argument for the replacement loop.
   [MatrixReceipt.lean](MatrixReceipt.lean) checks these observations against
   the finite matrix model, including the common source and module, exact
   target coverage, distinct normalized descriptors and API agreement.
4. For every configuration, [ApiIndex.lean](ApiIndex.lean) builds the
   name and arity index used by
   [`rc-api-table`](../../language/compiler/src/uniform/compiler/reader_projection.uform).
   The theorem `compareIndexedExports_iff` relates successful comparison to
   two well-formed, equivalent public APIs. It compares every supplied
   name and arity, preserves parameter order and treats effects, throws
   and capabilities as sets. `verifyJson_indexed_sound` applies the result
   to the decoded rows in each accepted receipt. The model permits several
   arities per name. The [checked scalar compiler](../../docs/reader-conditionals.md#checked-builds)
   currently accepts one fixed arity per function and rejects multi-arity
   definitions before it can issue a receipt.
5. Mutate observations to check that the comparison refuses a changed
   source hash or public contract, a duplicate name and arity, a missing or
   repeated configuration and a changed comparison result. This exercise
   needs multiple configurations and a public export.

This check covers the supplied support matrix. Its input boundary includes
the production application constructor, its Core and MIR verification,
the compiler's signature extraction and the transport of checked records
to Lean. The index proof starts with decoded signatures and represents a
finite map by a list of distinct keys. It establishes the comparison rule
for these records. Execution of the Uniform compiler, its type checker,
the host implementation and generated code remain outside this proof.

## Hosted grammar reuse

[Grammar.lean](Grammar.lean) models one empty or validated entry. A key
contains the logical path, resolved path, full byte sequence and owner
policy identity. The policy includes the decoder, extractor and validator.
The model distinguishes current input, missing input and a bypass with its
own result. A hit runs validation again. A failed lookup or a bypass leaves
the slot empty. Only a stable validated table can enter the slot.

`step_eq_fresh` and `step_preserves` establish result equality and the
entry invariant. `trace_eq_fresh` lifts them to arbitrary finite sequences
of requests and downstream observations. The observer gets the current
input and the complete success or refusal at each step.
`separate_invocations` shows that starting another invocation with an empty
slot preserves that trace. No destination or selection enters the state.

For each fixture [verify.clj](verify.clj) compares the standalone table
port with two ordinary reads. It checks actual table identity on reuse,
whole reader products including metadata, raw recovery, diagnostic data
and fresh receipts. It then checks the result against authenticated SH03
and the shared model. The [hosted tests](../../bootstrap/clojure/test/uniform/reader/hosted_build_test.clj)
exercise changes of path, byte content, reader and policy, plus independent
calls, failure and thread boundaries.

The theorem assumes a current snapshot and deterministic extraction for
eligible inputs. Filesystem behavior, callback identity, the Clojure
reader, eligibility checks, scope cleanup and performance are empirical
obligations. The hosted optimization introduces no new Uniform reader
syntax or persistent key.

## Trust boundary

The independent manual projection supplies a comparison for selected
syntax and source occurrences. It checks the descriptor and declaration
positions. Only `Admission.checkModule` checks the requested target against
the module's grants. The receipt proof requires both checks to succeed.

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
Tests in Uniform separately exercise phase ordering, refusal before
publication, cache isolation and generated code.
