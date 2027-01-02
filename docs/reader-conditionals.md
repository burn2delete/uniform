# Reader conditionals in Uniform source

Use `#?` to select one form and `#?@` to insert the selected list or
vector's elements in order. Selection happens during compilation. The
selector has no executable form and cannot read local files, environment
variables or runtime state.

Use a `.uform` filename for conditional source, including an unsaved
snapshot such as `editor/preview.uform`. Selection checks the name and
uses the supplied text for diagnostics. The file need not exist for
in-memory analysis.

Run these examples from the checkout with the Clojure CLI. The seed runs
the current Uniform reader and compiler modules. Historical packages retain
their recorded language version and evidence.

```sh
clojure -M:uniform run examples/reader-conditionals/version.uform \
  --destination examples/reader-conditionals/jvm.edn
clojure -M:uniform run-compiled examples/reader-conditionals/version.uform \
  --destination examples/reader-conditionals/jvm.edn
```

Both commands print `exact`. The locked descriptor requests JVM 22 even
when the build machine uses a different JDK. Try changing the version in a
copy of [jvm.edn](../examples/reader-conditionals/jvm.edn) and passing its
path to `--destination`.

```clojure
#?(:jvm/v22     "exact"
   [:jvm/v21 _] "modern"
   [:jvm/v17 _] "compatible"
   :jvm         "legacy"
   :default     "portable")
```

| Requested JVM | Selected value |
| --- | --- |
| 11 | `legacy` |
| 17, 20 | `compatible` |
| 21, 23 | `modern` |
| 22 | `exact` |

A platform's simple selectors form one group at its first occurrence.
Within that group an exact version wins, then the highest eligible
inclusive minimum, then the bare name. Moving the members within a
contiguous group cannot change the result. Groups for different platforms
and individual compound selectors compete in source order. Place one
optional `:default` last. An unmatched conditional without a default is an
error even when it is a splice.

## Platform facts

[The registry](../contracts/reader-platforms.edn) assigns each name one
dimension and version scheme. Targets, runtimes, operating systems, CPU
architectures, Uniform hardware and the Uniform platform have distinct
identities. A backend lists the selectors it understands and the facts it
permits in a destination. Registered names do not automatically gain a
compiler or runtime. The source still has to authorize the target.

Version 1 reserves `:uniform-board` for hardware. No current backend
accepts that fact or selector. The [registry tests](../bootstrap/clojure/test/uniform/reader/selectors_test.clj)
exercise all six dimensions together by extending both support sets in
memory. The shipped registry still rejects a board request with
`RC-UNSUPPORTED`. The shared M1 program keeps one Checked Core payload.

An explicit destination is a UTF-8 EDN file containing a single locked map
or a nonempty vector of locked maps. The first map requests the product.
The other entries describe additional configurations to check.

```clojure
{:schema-version 1
 :registry "uniform.platforms/1"
 :target :js-ts
 :platforms {:js-ts nil :node "20.10" :linux nil :x86-64 nil}
 :locked? true}
```

Use the five fields shown above. The target and platform keys must be
plain keywords such as `:jvm`. Put the version string in the value, as in
`{:jvm "22"}`. A qualified key or a numeric value gives `RC-DESCRIPTOR`.
An unknown name gives `RC-UNKNOWN`. A registered selector or fact outside
the backend's support list gives `RC-UNSUPPORTED`. A malformed decimal
string gives `RC-VERSION`.

Use one target and at most one fact per other dimension. An omitted
platform is absent. A present platform with `nil` has an unknown version.
If a visited group needs that version, the reader points to the selector
and reports `RC-MISSING-VERSION` before any fallback. Supply the version
in the descriptor. Decimal components compare numerically, with any
trailing zeros ignored. For example `20.10` follows `20.9` and equals
`20.10.0`. Equivalent selectors of the same kind cannot be repeated.

For a local JVM, native or C request with no lock the reader uses the
known host OS and architecture. JVM requests also use the installed Java
version. A local JS build uses its Node 20 target
without guessing its OS or architecture. Explicit locks receive no extra
facts from the compiler host. For a reproducible build, commit the
descriptor alongside the source and pass it to every invocation.

For a local R2 inspection with no requested target, a single declared
target determines the selection. A namespace without a target clause
authorizes only the JVM. A headerless expression can use the requested
destination, with JVM as the default. For a declaration with multiple
targets, give `inspect`, `read` or `check` a destination. The compiler
cannot infer the view from a preceding command. Local `run` and
`compile` request the JVM by default. `fmt` can preserve alternatives
without making a choice.

## Combining selectors and splicing

A flat vector of atoms means all must match. A vector of groups means
any group may match. Evaluation proceeds left to right and stops once the
result is known. The pair `[:platform/vN _]` counts as one atom before
this distinction is made. The underscore is literal and binds nothing.

```clojure
#?([[:macos :arm64] [:linux :x86-64]] :supported-pair
   [[:node] [:bun] [:deno]]           :script-runtime
   [[:jvm/v21 _] :linux]              :modern-linux-jvm
   :default                            :other)
```

Separate an atom and a group into alternatives explicitly. For example,
use `[[:linux] [:macos :arm64]]` for Linux or ARM64 macOS. A mixed vector
such as `[:linux [:macos :arm64]]` is ambiguous and rejected.

### Select a provider once

When the destination fixes which library to use, select it in `:requires`
and keep one alias. Callers can use `(impl/encode value)` on every target.
See [Select the platform difference once](https://github.com/burn2delete/uniform-specs/blob/2e83c2f0b1db944cc813bcb754daee0a7a54dcd8/IDIOMATIC-LISP.md#1-select-the-platform-difference-once)
for the shared Lisp rule and its review checklist.

```clojure
(ns example.codec
  (:profile :hosted)
  (:targets #{:jvm :js-ts})
  (:requires
    #?([:jvm/v21 _] [example.codec.jvm21 :as impl]
       :jvm          [example.codec.jvm :as impl]
       :default      [example.codec.portable :as impl])
    #?@(:jvm [[example.extra :as extra]]
        :default [])))
```

Here, `:default []` explicitly inserts zero entries. Only the selected
dependencies reach resolution. This fragment illustrates the namespace
grammar.

Inspect the [codec fixture](../examples/reader-conditionals/codec.uform),
which also has an exact JVM 22 provider and a JVM-only import.

```sh
clojure -M:uniform inspect examples/reader-conditionals/codec.uform \
  --destination examples/reader-conditionals/jvm.edn
clojure -M:uniform inspect examples/reader-conditionals/codec.uform \
  --destination examples/reader-conditionals/node.edn
```

Compare `:selected-dependencies` and `:exports`. JVM 22 selects
`example.codec.jvm22` and imports `example.jdk`. Node selects
`example.codec.portable` with no imports. Both export `encode`.
Inspection shows the reader's choice. To verify the portable API,
[check the entire build matrix](#checked-builds).

The [Stage2 bundle example](../examples/reader-conditionals/dependencies/main.uform)
uses an actual provider and leaves the missing provider unselected.
The development Stage2 module adapter asks its provider resolver for
selected Uniform requirements only. Foreign imports remain interop
edges in C5. The adapter does not grant admission to a compiled bundle.
The checked scalar JS producer requires a self-contained module.

### Splice into a sequence

Splice only into a position that accepts multiple forms, including a
top-level sequence. Each alternative must supply a list or vector. The
selected map must contain pairs, and bindings must still be valid after
insertion. Quotation preserves the selected data. For example,
`'[:a #?@(:jvm [:b :c] :default [])]` reads as `'[:a :b :c]` for a JVM
destination. A quote operand itself accepts exactly one form. If a
selection or splice introduces equal quoted set members or equal quoted
map keys, the compiler reports both original locations. Equal members
in dormant alternatives remain available to editors.

In a [syntax-quoted macro template](../examples/reader-conditionals/syntax-quote.uform)
the reader selects branches and inserts `#?@` elements before expansion.
For example, in `(syntax-quote (let [(unquote name) #?(:jvm 1 :default 2)] body))`
the JVM reader selects `1`. The placeholder `(unquote name)` survives until
C4 supplies the name. Backtick uses the same rule. A template takes
one form and its selected maps must still have complete pairs.

In executable code the first operand of a selected `let` or `loop` must be a vector of
pattern and initializer pairs. The reader checks this operand before
choosing any body alternatives. In `(let [#?@(:jvm [x])] #?(:js-ts lost))`
on JVM, `RC-BINDING` points at the odd vector. An invalid pattern points
at the pattern itself. Symbols, vectors and maps pass this initial check,
including [annotated bindings](../examples/reader-conditionals/annotated-bindings.uform).
Each compiler path retains its ordinary rules for destructuring.

Parameter vectors, the name bound by `catch`, the expression tested by
`match` or `when` and the initial operand of `->` each take one form.
Use `#?` to choose an entire parameter vector. Splicing into the vector
or into the subsequent function body is legal when the result is valid.
An optional function name or attribute map can itself be selected. The
reader uses that selected prefix to locate the parameter vector. See
[parameter-prefix.uform](../examples/reader-conditionals/parameter-prefix.uform).

Metadata also has two single-form positions. For example,
`^{:label #?(:jvm :active :default :other)} name` attaches
`{:label :active}` to `name` on the JVM. The reader selects both operands
before checking the annotation and its target. `C2-METADATA` points to
an invalid selected operand, including an attempt to overwrite a reserved
reader or macro identity. See the [metadata example](../examples/reader-conditionals/metadata.uform).

## Checked builds

A module with a singular `:target` can expose a platform-specific API.
For a portable module use `:targets` and supply all declared targets in
the matrix. Every additional version in the matrix receives its own check.
The compiler compares public names, argument and return types, arities,
effects, exceptions and capabilities from independently checked programs.
Every version must identify the same source snapshot and module, even if
the matrix covers just one target. See the
[three-destination example](../examples/reader-conditionals/portable-matrix.edn)
for a JS product with JVM 22 and JVM 23 as additional checks.
Private implementations can differ. A missing configuration, unchecked
product or public difference stops publication. A finite matrix establishes
compatibility for the configurations it covers.

The comparison uses each exported name and arity as a key. Reordering
the clauses of an API cannot hide a missing arity or a different contract.
The current checked scalar constructor accepts one fixed arity per
function. It rejects multi-arity definitions before returning a portable
product. The reader can still retain and select their clauses for tools.

The private Stage2 plan for a single destination is an input to checking.
It carries the selected occurrences. Once all the checked applications
exist, the outer build compares the public API and records the results
under `:portable-api`. A standalone compiler plan for a portable module
also requires this check. When target signatures differ, the diagnostic
lists the descriptors in `:compared-destinations`. A difference between
versions of the same target identifies `:descriptor` and
`:reference-descriptor`.

```sh
clojure -M:uniform compile examples/reader-conditionals/portable.uform \
  --destination examples/reader-conditionals/node.edn -o target/portable-js
clojure -M:uniform compile examples/reader-conditionals/hosted-c.uform \
  --destination examples/reader-conditionals/c.edn -o target/hosted-c
clojure -M:uniform compile examples/reader-conditionals/version.uform \
  --target jvm --lowering runtime-derived \
  --destination examples/reader-conditionals/jvm.edn -o target/conditional-jvm
java -jar target/conditional-jvm/program.jar
```

Use Node 20 for the [checked JavaScript producer](compiler-checked-js-modules.md).
Its hosted, safe scalar policies still apply. To check the separate
runtime-derived JS path with a portable entrypoint, run

```sh
clojure -M:uniform compile examples/reader-conditionals/runtime-js.uform \
  --target js --lowering runtime-derived \
  --destination examples/reader-conditionals/node.edn -o target/conditional-js
node target/conditional-js/program.mjs
```

The [entrypoint](../examples/reader-conditionals/runtime-js.uform) returns
`7` for the requested Node 20.10 and `8` for the JVM 22 check. The command
exits successfully without writing to stdout. The module declares no
output capability. The executable Node version used to check the package
can differ from the requested minor version. Both JS paths require a
Node 20 destination. Runtime-derived R2 packages record the authenticated
development comparison, reader selection and portable API checks. R1
keeps its pinned compiler packet and its own diagnostics.

The hosted C command requires a local C compiler. Cross-selection can
produce C source, but the native compiler cannot link a requested foreign
OS or CPU. The JVM command
builds a Java 21 modular JAR. A declared JVM version below 21 receives
`B5-TARGET` at this emitter. Reader selection for an older version still
works independently. These commands produce local development artifacts.
Reader support for `:native` does not enable an
additional public emitter.

Keep namespace identity, profile, authorized targets, provider grants,
capabilities and safety outside conditionals. Even a hidden declaration
in an inactive alternative is invalid. After checking the raw pairs,
splice bodies and selector literals, the reader checks namespace identity
and header clauses, the requested target and the remaining declarations.
It visits alternatives and splice children in source order.

The shared M1 Checked Core contract remains unchanged. A `:core`
declaration for the shared `#{:js-ts :silicon-i64}` program cannot select
different implementations.
The existing target-policy command retains its separate authority.

## Reading, formatting and diagnostics

```sh
clojure -M:uniform inspect examples/reader-conditionals/portable.uform \
  --destination examples/reader-conditionals/node.edn
clojure -M:uniform fmt examples/reader-conditionals/version.uform \
  --destination examples/reader-conditionals/jvm.edn
clojure -M:uniform compiler-c2-reader examples/reader-conditionals/version.uform \
  --destination examples/reader-conditionals/jvm.edn
clojure -M:uniform compiler-c5-resolution examples/reader-conditionals/version.uform \
  --destination examples/reader-conditionals/jvm.edn
```

`read` and `compiler-c2-reader` expose the selected reader artifact and
the authenticated full source. Use `module`, `macro`, `core` and `typed`
with the same option to inspect the selected implementation.
`compiler-c3-syntax`, `compiler-c4-macro` and `compiler-c5-resolution`
carry the selected C2 view through the syntax, expansion and resolution
artifacts. The macro cache key includes the reader selection identity.
These commands inspect the first destination of a supplied matrix. To
check the public API on every listed destination, build the portable
application with that matrix.

`fmt` writes source to standard output. It preserves order, comments,
string content and line endings, then checks the complete occurrence
tree and token sequence. `inspect` returns EDN with both form trees,
the target descriptor, dispatch spans, active IDs, selected dependencies,
exports, REPL forms, semantic tokens and editor diagnostics. The
`--destination` option also reports the requested destination for an
ordinary source file. This does not create a reader selection receipt.
The [`uniform.tooling.reader-conditionals` adapter](../bootstrap/clojure/src/uniform/tooling/reader_conditionals.clj)
also accepts an existing reader view. Selection precedes expansion, even
under quotation. The following fields serve different callers.

| Field | Use |
| --- | --- |
| `:editor-data` | Display dispatch tokens, selectors, branch state and reader errors at zero-based UTF-16 positions. Compiler spans continue to identify the original bytes. |
| `:lint-input` | Read diagnostics, the destination and active root IDs. Resolve those IDs against `:selected-form-tree` so semantic rules see only active definitions. |
| `:repl-forms` | Inspect the selected body. An interactive evaluator must still apply the ordinary compiler and capability checks. |
| `:documentation-input` | Read the selected namespace's `:doc` string and exported definitions' `:doc` metadata, occurrence IDs and source spans. Obtain checked signatures, effects and capability requirements from compiler artifacts. |

When an editor supplies a lossless conditional tree before requesting
selection, `inspect-view` returns `:unresolved`. If selection fails, it
returns `:rejected` with diagnostics. In both cases it keeps the raw tree
when available and marks the alternatives unresolved. Neither view has
active roots, definitions for documentation or forms to evaluate. These source
views are inputs to the Phase 13 tools. They do not start a separate
language server, REPL or publication process.

Structural errors anywhere in the source still fail. Unknown selectors,
malformed pairs, duplicate normalized selectors and illegal splices
receive reader diagnostics. A well-formed unresolved symbol in an inactive
branch is never sent to name resolution. Fix `RC-TARGET` by matching the
unconditional source declaration. Fix `RC-PORTABILITY` by checking both
the matrix coverage and the reported export differences.

For R2, [C5 resolution](phase-06-compiler-architecture/084-c5-name-resolution-and-namespace-analyzer-design.md)
receives only the selected dependencies and references. Stage2 routes a
reference to its module using the enclosing syntax span and verifies the
selected occurrence within it.

On a selected source reference such as the operator in
`#?(:jvm (score x) :js-ts (other x))`, C5 reports the original token
when it can trace the occurrence through the expanded syntax. The
`:reader-occurrence` entry in `:source-span` records the C2 form ID,
expanded path and enclosing C4 span. Parameter and return-type references
retain the selected type symbol's location even when `defn` moves a
return annotation. C5 rechecks the reference at its original ordinal
before reporting the macro origin. Generated syntax without a direct
transfer retains the macro site. C7 reports the offending expression.
For a function whose inferred effects exceed its declaration, C8 reports
the function and identifies the missing effect in the diagnostic facts.

The separate `build --reader-inputs` command runs a sealed, effectful
`:meta` reader policy. It cannot load a resource through a conditional.
The [closed extension test](../bootstrap/clojure/test/uniform/reader/closed_extension_conditionals_test.clj)
checks rejection before any provider read, including when the resource
appears in an inactive branch. Use `compile` to build pure R2 source.

## Implementation and replay

The Uniform [selector](../language/compiler/src/uniform/compiler/reader_conditionals.uform)
and [projection](../language/compiler/src/uniform/compiler/reader_projection.uform)
run as Stage2 compiler modules. The temporary Clojure bridge transports
validated occurrence data, preserves the full syntax tree and supplies
the requested destination. The complete C2 product is reusable before
selection. Active products bind original occurrence IDs, decisions,
the normalized destination and the identities of both owners and the
registry. The selector module validates a destination once for a group
of conditional occurrences. Each malformed selector fails the request.
Only active occurrences can demand a match or missing platform version.
Generated instructions contain no conditional syntax or platform decision.

The [SH03 reader](../bootstrap/uniform/src/uniform/bootstrap/reader.uform)
recognizes dispatch tokens outside strings and comments. Ordinary files
keep their original namespace checks. For a conditional file the raw
product can hold unresolved clauses. The active C2 handoff checks the
selected namespace, including on a raw cache hit. An invalid selected
clause still prevents compilation.

Adding `--destination` to an ordinary file preserves the pinned C2 and
C3 reader and syntax bindings, including their refusal when a pin differs.
The bootstrap lexer can flag a possible dispatch in a source snapshot.
Only a verified SH03 product with an active selection can change the
binding for that command. The cached reader uses the same snapshot for
the routing decision, cache key and any fresh read. The explicit
development reader APIs remain available for current-source comparisons.

The hosted compatibility reader can share one [validated grammar
table](../bootstrap/clojure/src/uniform/reader/grammar.clj) across reads in
one synchronous compiler invocation. The table belongs to
[`reader.uform`](../bootstrap/uniform/src/uniform/bootstrap/reader.uform).
For each lookup the reader resolves that owner again, opens the current
file, compares all bytes and runs the existing validator. An edit anywhere
in the file, a different logical or canonical path, or a different owner
forces a fresh read. A miss extracts the table from the bytes just read.
A failed lookup clears the entry before the diagnostic propagates.

Nested commands share the enclosing grammar scope. Each build still gets
its own selection receipts. The grammar entry contains no program text,
occurrences, destination, dependency, grant or selected product. Formatting
still parses both snapshots. A refused inspection still reads the raw tree
for recovery. The scope ends on return or exception, and does not travel
with a bound function or future. The standalone table loader, interposed
reader callbacks and authenticated inputs retain their existing behavior.
The [replay checker](../proofs/reader-conditionals/README.md#hosted-grammar-reuse)
compares full observations before sending them to Lean.
The [hosted grammar measurements](reader-grammar-reuse.md) compare warm
and cold CPU, elapsed time, allocation, retained memory and invalidation.
They include the cases that got slower and the load-order controls.

Replay the [R2 contract and reference](https://github.com/burn2delete/uniform-specs/tree/3b2201842709fe5d8de735bb97dce9f9bb5677f6/reader-conditionals)
with sibling repositories. The test suite also contains a pinned copy of
the shared cases for a standalone checkout. Set `UNIFORM_SPECS_ROOT` to the
specs checkout if it has a different name or location, for example
`export UNIFORM_SPECS_ROOT=../formal-specs`.

```sh
specs=${UNIFORM_SPECS_ROOT:-../uniform-specs}
(cd "$specs" && clojure -Srepro -M reader-conditionals/reference/verify.clj)
clojure "-J-Duniform.specs.root=$specs" -M:dev-test \
  --namespace uniform.reader.selectors-test \
  --namespace uniform.reader.conditionals-test \
  --namespace uniform.reader.hosted-build-test \
  --namespace uniform.tooling.reader-conditionals-test
clojure -M -m uniform.reader.conditionals.differential "$specs" 190029 5000
(cd "$specs/reader-conditionals/proofs" && ./replay.sh)
clojure -J-Xmx2g -J-Xss5m -M proofs/reader-conditionals/verify.clj --suite \
  "$specs" "$(command -v lean)" "$(command -v leanchecker)"
clojure -J-Xmx2g -J-Xss5m -M proofs/reader-conditionals/verify.clj --matrix \
  examples/reader-conditionals/portable.uform examples/reader-conditionals/portable-matrix.edn \
  "$specs" "$(command -v lean)" "$(command -v leanchecker)"
```

The executable cases exercise the actual Stage2 bridge, including all
24 declaration orders across six JVM versions and another 24 orders
across seven versions with both exact 21 and minimum 21. The generated
comparison uses seed 190029 to check 5,000 selector and destination
combinations against the reference. The
[shared Lean proofs](https://github.com/burn2delete/uniform-specs/tree/3b2201842709fe5d8de735bb97dce9f9bb5677f6/reader-conditionals/proofs)
establish properties of the model. The [decimal comparison proof](../proofs/reader-conditionals/VersionRefinement.lean)
compares a Lean implementation of the digit algorithm against that model
for arbitrary strings. The [compiler receipt checker](../proofs/reader-conditionals/README.md)
checks individual seed and SH03 results against that model and an
independently projected input. It also checks the live Stage2 decimal
comparison results, including rejected inputs. Its
[portable application check](../proofs/reader-conditionals/README.md#check-a-portable-application)
rotates the support matrix so that every configuration becomes primary.
It compares the application records with fresh builds and checks the
complete set of typed exports. The
[index proof](../proofs/reader-conditionals/ApiIndex.lean) relates
comparison by name and arity to the shared public API rule, starting
from decoded signatures. Runtime and emitted-code comparisons exercise
later stages separately.

## Reproduce the comparisons

Run these commands from the checkout with Node 20 available. The checked
build tests use temporary output directories, execute the JavaScript and
test rejection before publication. The runtime comparisons require a
JDK 21 or later and a local C compiler. They execute both versions and
compare the generated JAR or C source byte for byte. The runtime-derived
JS test checks the six emitted files, reader selection, portable API report
and Node output. It also checks rejection of a changed reader receipt
and rehashed manifests with unapproved effects or capabilities.

```sh
clojure -J-Xmx2g -M:dev-test \
  --namespace uniform.reader.compiler-source-test \
  --namespace uniform.reader.checked-build-test
clojure -J-Xmx2g -J-Xss5m -M:dev-test \
  --namespace uniform.reader.runtime-artifacts-test \
  --namespace uniform.reader.runtime-js-test
for run in 1 2 3; do
  clojure -J-Xmx1392m -J-Xss5m -J-XX:ActiveProcessorCount=1 -J-XX:+UseSerialGC \
    -M -m uniform.reader.conditionals.measure
  clojure -J-Xmx1392m -J-Xss5m -J-XX:ActiveProcessorCount=1 -J-XX:+UseSerialGC \
    -M -m uniform.reader.conditionals.measure --c2
done
```

### Compilation and cache costs

[The measurement program](../tools/uniform/reader/conditionals/measure.clj)
compares [version.uform](../examples/reader-conditionals/version.uform)
with the hand-selected JVM 22 module. Both measurements include reading,
macro expansion and hosted plan lookup. After two warm-up pairs each
process alternates which module goes first for 11 pairs. Each pair starts
with fresh source contexts and empty plan caches. Each module must miss
once, hit once, return the identical plan on the hit and print `exact`.

Measurements of [compiler revision f1de7fd78](https://github.com/burn2delete/uniform/commit/f1de7fd787f651702e9d4ae855ea561516e7a694)
used a shared arm64 macOS host running OpenJDK 26.0.1. Each time is the
median of three process medians in milliseconds. CPU time covers the
calling thread. Other builds ran concurrently.

| Measurement | Manual | R2 |
| --- | ---: | ---: |
| Source bytes | 226 | 511 |
| Cold plan CPU / elapsed | 215.638 / 467.740 | 243.379 / 530.727 |
| Warm plan CPU / elapsed | 159.618 / 346.325 | 214.601 / 462.300 |
| Stored cache preimage bytes | 241,575 | 255,762 |
| Canonical plan bytes | 67,689 | 72,308 |
| Selection receipt bytes | 0 | 4,582 |
| Canonical function table bytes | 1,595 | 1,595 |

On this input R2 added 12.9% cold and 34.4% warm calling-thread CPU
time. Across the three runs the increases ranged from 8.7% to 12.9%
cold and 23.4% to 35.7% warm. The warm path still reads and validates
the source. The instruction tables matched in all 33 pairs. The stored
plan preimage grew 5.9%. Canonical sizes measure serialized encodings.

Each of the three separate `--c2` processes used fresh on-disk SH03
pass caches. The median size of the six files was 608,439 bytes for
the manual program and 913,491 for R2, an increase of 50.1%. Both first
reads stored the raw tree. The second reads hit and reproduced the active
products. Reusing the conditional entry for JVM 21 hit the same raw key
and left its size unchanged. Its selected forms and active artifact ID
changed. JVM 22 matched the manual forms. The cache retains inactive
occurrences. Its exact size also depends on source paths.

| SH03 pass cache | Manual CPU / elapsed, ms | R2 CPU / elapsed, ms |
| --- | ---: | ---: |
| First store | 6,841.821 / 17,105.504 | 7,046.123 / 19,229.050 |
| Replay | 4,062.110 / 9,528.012 | 4,010.100 / 7,791.602 |

These SH03 times are medians of three paired samples. First-store CPU
time rose by 3.0%. Replay CPU time ranged from 6.2% lower to 15.0%
higher than manual replay. The samples do not establish a speedup.

### Generated artifacts

* The checked [scalar example](../examples/reader-conditionals/scalar.uform)
  and [manual program](../examples/checked-js/acceptance.uform) returned
  `10n` and `7n` for the two Boolean choices with inputs `7n` and `3n`.
  Overflow in the R2 build identified `(+ left right)` at line 14,
  column 20 of the original source. The source map retained the full
  source. After accounting for origin records and digests, executable
  operations and guards were identical. Neither the omitted function
  nor a runtime platform test appeared in `program.mjs`.
* A local arm64 C build of `hosted-c.uform` and its
  [hand-selected version](../examples/reader-conditionals/manual/hosted-c.uform)
  produced identical 178-byte C sources. Both executables occupied 33,520
  bytes and printed `hosted-c`. Their disassembly, symbol tables and
  constant sections matched. The binary files had different hashes.
  Repeating the comparison with `--lowering runtime-derived` produced
  identical 304-byte C sources. The two 33,560-byte executables differed
  only in the Mach-O UUID and code signature region. Both wrote the same
  eight bytes and a newline with `fwrite`.
* The runtime-derived JVM 22 build and the
  [manually selected version](../examples/reader-conditionals/manual/version.uform)
  produced byte-identical 1,149-byte JARs. Each printed `exact`. The
  disassembled entrypoint wrote the five selected bytes and a newline.
  The manifests retained distinct source and artifact identities.
* The compiler-source test uses an in-memory variant of the actual
  C4 macro-expansion module. It compares the manual function table with
  two locked versions that choose the same branch. The plans have distinct
  IDs even though their instructions agree. Equivalent versions `21` and
  `21.0` share the same ID.

To compare the JS package sizes, choose two fresh paths under `target/`.
Both builds use the canonical `js-ts` spelling. The command `wc -c`
counts the module, its declarations, its source map and all metadata.

```sh
clojure -J-Xmx2g -M:uniform compile examples/checked-js/acceptance.uform \
  --target js-ts -o target/manual-js
clojure -J-Xmx2g -M:uniform compile examples/reader-conditionals/scalar.uform \
  --target js-ts --destination examples/reader-conditionals/scalar.edn -o target/selected-js
wc -c target/manual-js/*
wc -c target/selected-js/*
```

The measured sizes vary with path length. For these sources the six
files grew by 7,482 bytes in total (2.5%).

| File | Manual bytes | R2 bytes |
| --- | ---: | ---: |
| `program.mjs` | 8,838 | 8,944 |
| `program.d.ts` | 294 | 294 |
| `program.mjs.map` | 33,104 | 33,406 |
| `manifest.edn` | 215,180 | 218,736 |
| `provenance.edn` | 40,143 | 43,661 |
| `package.json` | 215 | 215 |
| Total | 297,774 | 305,256 |
