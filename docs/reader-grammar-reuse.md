# Hosted Stage1 grammar measurements

The [compatibility reader](reader-conditionals.md) takes its grammar from
[Uniform source](../bootstrap/uniform/src/uniform/bootstrap/reader.uform).
Each lookup resolves the owner and reads the full file. A hit saves the
work of parsing the entire owner to extract one table. It still validates
the table. The experiment covers synchronous hosted compilation on a shared
arm64 macOS machine. It says nothing about native builds or seed retirement.

## What changed

[One entry](../bootstrap/clojure/src/uniform/reader/grammar.clj) lives on
the calling thread until the outer source, plan, build or tool scope exits.
The entry contains the logical and resolved paths, current bytes, owner
identity and validated table. A miss decodes the bytes just read. It can
populate the entry only for stable grammar data. A read that could depend
on host tag readers, alias resolution or generated symbols takes the fresh
path. Failure and fallback clear the slot. Nested reader calls do not gain
authority from the slot. The SH03 reader and its own authentication and
cache boundaries are unchanged.

The [installed port](../bootstrap/clojure/src/uniform/bootstrap_impl/components/compiler/00819-c2-reader-products-clojure-oracle.clj)
checks the default operations and reader bindings on every call. Injected
consumers still receive the original table Var. The [hosted tests](../bootstrap/clojure/test/uniform/reader/hosted_build_test.clj)
exercise same-length replacement with a restored timestamp, equal decoded
text with different bytes, changes outside the table, missing, malformed
and redirected owners, caller substitutions, stale receipts and exit
through exceptions. Restoration must produce a fresh table.

The [Lean proof and replay](../proofs/reader-conditionals/README.md#hosted-grammar-reuse)
distinguish the model law for a sequence of lookups from the concrete
checks on the host reader, current owner and scope cleanup.

## Behavior and proof checks

On [63306454a](https://github.com/burn2delete/uniform/commit/63306454a968fcdfe6277068becfcbee9f1e0646)
we ran the original and optimized reader suites at the same path with the
same [reference model](https://github.com/burn2delete/uniform-specs/tree/2e83c2f0b1db944cc813bcb754daee0a7a54dcd8/reader-conditionals).
Both passed fresh kernel replay. The optimized audit required 66 theorems
in eight modules, including eleven new grammar laws. All 98 case labels
and 117 JSON lines matched byte for byte, including 116 model comparisons
and one version summary. Filtering each suite's stdout with
`grep -E '^(#|\{")'` gave the same SHA-256 value
`eb9fcc13133a2e7aba46934fda66a0e9a765f6902a69d2e3dd29ed3ac4e8156b`.
The seeded differential check passed 5,000 samples with seed 190029.
The separate matrix replay rotated all three primary destinations,
checked the application receipts against the corresponding ordinary
and authenticated reads and rejected six mutations. The same filter on
the two matrix runs gave ten identical lines with SHA-256 value
`6b944a217e1f250b10ec4424bbe84a64db8721e42ae3710d8a93e08ed8817b71`.

The full [SH03 adapter namespace](../bootstrap/clojure/test/uniform/self_hosting/sh03_reader_adapter_test.clj)
has baseline failures. Both trees reported the same ten failures and
21 errors, including expectations for removed extensions, pinned reader
sources, archived occurrence data and host error handling. We compared
test names, expected and actual messages after normalizing checkout
roots, and diagnostic fields. Five current-source checks passed separately
with 82 assertions covering reader plan priority, envelope binding,
source selection, owner freshness and C3 intake.

## Results

In the direct comparison, the conditional provider and both alternating
warm plans cleared their CPU thresholds in six of six paired processes.
The median cold plan cost increased 4.07%, below the 5% limit.
The third and fourth cold pairs took
6.97% and 5.37% more CPU. First use in fresh JVMs used 6.20% less CPU
and took 1.19% more elapsed time.

Each cell gives baseline then optimized. Allocation is total calling-thread
allocation in decimal MB. The [process medians](../proofs/reader-conditionals/grammar-measurements.edn)
include the controls, CPU differences by pair and observation fingerprints.

| Workload | CPU ms | Elapsed ms | Allocated MB | CPU gain |
| --- | ---: | ---: | ---: | ---: |
| Provider, R2 | 29.58 / 14.61 | 57.57 / 25.09 | 21.96 / 9.51 | 50.60% |
| Provider, manual | 21.00 / 5.36 | 42.51 / 7.59 | 16.80 / 4.32 | 74.49% |
| Warm JVM 22/23, R2 | 180.95 / 167.85 | 505.67 / 428.80 | 235.15 / 222.69 | 7.24% |
| Warm JVM 22/23, manual | 167.81 / 152.93 | 461.31 / 411.32 | 222.53 / 210.08 | 8.87% |
| Warm JVM 21/23, R2 | 181.09 / 166.86 | 487.70 / 450.96 | 235.15 / 222.69 | 7.86% |
| Warm JVM 21/23, manual | 144.54 / 149.59 | 417.55 / 439.41 | 207.05 / 207.05 | -3.50% |
| Warm fixed JVM 22, R2 | 187.00 / 167.79 | 488.44 / 446.82 | 235.14 / 222.68 | 10.27% |
| Warm fixed JVM 22, manual | 152.35 / 152.27 | 446.88 / 345.76 | 207.05 / 207.05 | 0.06% |
| Cold JVM 22, R2 | 205.98 / 214.36 | 505.50 / 505.46 | 267.38 / 267.82 | -4.07% |
| Cold JVM 22, manual | 189.17 / 191.96 | 440.83 / 455.00 | 252.91 / 253.35 | -1.47% |
| First use JVM 22, R2 | 2407.79 / 2258.51 | 11684.93 / 11823.78 | 1255.37 / 1215.27 | 6.20% |

The target was at least 20% lower conditional provider CPU and 5% lower
conditional warm CPU for each alternating pair, with at least five of six
pairs meeting each warm target. The cold threshold applies to the median.
Neither every build nor elapsed time is guaranteed to improve. Manual
JVM 21/23 and fixed-22 hits already avoid the grammar lookup. Their
allocation medians were unchanged. The conditional inputs still pay for
source identity, occurrence construction, projection and validation.

### Whole compilers and the order control

One additional check used a single compiler tree in each of 24 fresh
JVMs. It required the same aggregate CPU thresholds. Each trial used
four JVMs in ABBA or BAAB order. It pooled the two processes per arm.
Each process primed, ran six blocks for both alternating cases and two
cold blocks, then two provider blocks. It used the same sample counts
per arm as the direct comparison. This series includes no temporary
function replacements or class loader isolation.

| Whole compiler | CPU ms | Elapsed ms | Allocated MB | CPU gain | Pairs meeting target |
| --- | ---: | ---: | ---: | ---: | ---: |
| Provider, R2 | 29.16 / 11.68 | 60.26 / 18.75 | 21.92 / 9.46 | 59.95% | 6/6 |
| Warm JVM 22/23, R2 | 180.54 / 160.73 | 443.71 / 420.81 | 234.60 / 222.10 | 10.97% | 3/6 |
| Warm JVM 21/23, R2 | 179.41 / 164.57 | 395.58 / 419.58 | 234.61 / 222.12 | 8.27% | 4/6 |
| Cold JVM 22, R2 | 195.06 / 200.31 | 445.53 / 474.16 | 266.73 / 267.17 | -2.69% | 4/6 |

The fresh processes confirmed the aggregate CPU targets, with lower
repeatability than the direct warm comparison.
The unchanged manual 21/23 control varied from 17.95% slower to 7.11%
faster. The slowest individual conditional cold pair took 13.23% more CPU.

With the two compilers in separate class loaders, the JVM 22/23 CPU
gain was only 1.66%, below target. The other alternating case saved
6.45%, the provider saved 50.01% and cold CPU rose 4.23%. Just two and
four of the six alternating pairs respectively met 5%. The unchanged
manual JVM 21/23 control ranged from 22.12% slower to 25.24% faster.
These results show how sensitive the measurement is to load order.
The allocation reduction in the direct and fresh-process comparisons
was about 12.5 MB for each conditional warm plan.

For a given driver and input, baseline and optimized observation hashes
matched. The Clojure CLI enables namespace-map shorthand. The Java entry
point used for isolated class loaders leaves it off. Rendering each
unchanged observation under both settings of `*print-namespace-maps*`
reproduced the two sets of hashes for all eleven cases in both orders.
The printer setting changes the benchmark's textual fingerprint only.

## Invalidation and memory

Each loader row covers twelve samples per arm in each of six paired
processes. The timer covers acquisition or the resulting diagnostic.
File edits, replacement and comparison of diagnostic data are outside
the interval. The full record also covers a second failed lookup and
a redirect to another root.

| Grammar lookup | CPU ms | Elapsed ms | Allocated MB |
| --- | ---: | ---: | ---: |
| First | 17.185 / 17.246 | 47.550 / 29.620 | 12.731 / 13.175 |
| Unchanged | 16.927 / 0.369 | 38.403 / 0.381 | 12.731 / 0.322 |
| Same size and time, new file | 16.721 / 18.161 | 28.104 / 35.075 | 12.731 / 13.175 |
| Changed in place | 17.389 / 16.666 | 44.846 / 28.124 | 12.731 / 13.181 |
| Edit outside definition | 16.597 / 17.167 | 41.088 / 27.705 | 12.731 / 13.176 |
| Truncated definition | 0.751 / 0.863 | 0.970 / 0.913 | 0.092 / 0.095 |
| Wrong engine | 17.241 / 16.209 | 31.578 / 31.496 | 12.748 / 13.059 |
| Missing | 0.215 / 0.240 | 0.230 / 0.313 | 0.025 / 0.027 |
| Restored | 16.795 / 17.061 | 33.395 / 32.753 | 12.731 / 13.181 |

The optimization retains the 308,141-byte snapshot and the table while
the operation runs. Two fresh JVMs per version measured twelve scopes
each after warm-up with serial GC and thread-local allocation buffers
disabled. In all 24 optimized scopes the table and snapshot were live
inside the scope. All their weak references cleared after exit. The
median live-heap delta was about 340,672 bytes against 28,360 before
the change. Immediately after exit the reported heap delta sometimes
remained high, with a median of 156,420 bytes against 244.

A separate JVM per version took the minimum of four readings, each
after two requested full collections. Both Runtime and MemoryMXBean
reported an additional 312,280 bytes live across scopes with one or
sixteen lookups. The median after-exit difference fell to 48 bytes.
Batches of 1, 16, 128, 128, 16 and 1 independent invocations cleared
every tracked reference. The two 128-invocation batches left heap
deltas of 1,096 and 512 bytes in both versions. The deltas include
probe overhead and heap accounting noise. They do not measure RSS.

## Formatting, inspection and compilation

The direct comparison timed twelve calls per case in each of six paired
processes after two warm-ups. The inspection refusal was `RC-UNKNOWN`.
The full data include fingerprints for formatted text, the accepted
tree with its inactive occurrences and the refusal with its recovery tree.

| Tool | CPU ms | Elapsed ms | Allocated MB |
| --- | ---: | ---: | ---: |
| Format codec | 48.47 / 28.28 | 93.65 / 52.18 | 37.72 / 25.57 |
| Format reader projection module | 379.59 / 401.42 | 763.66 / 878.25 | 958.09 / 947.08 |
| Inspect codec | 38.47 / 40.04 | 73.57 / 77.56 | 22.55 / 23.02 |
| Inspect refusal | 44.92 / 35.53 | 77.04 / 63.64 | 29.80 / 17.80 |

Formatting the larger module took 5.75% more CPU in the direct comparison
and 70.32% more with isolated loaders. The latter comparison reversed
direction every time the load order reversed. One additional JVM
alternated individual calls for 72 pairs after eight warm-ups. It used
332.66 / 317.99 ms of CPU to format the module and 31.68 / 31.72 ms
for accepted inspection. The grouped 4.09% inspection regression fell
to 0.12% in that run. These timings support no general claim about
formatter or inspection latency.

Four uninstrumented JVMs in ABBA order built the
[portable matrix](../examples/reader-conditionals/portable-matrix.edn)
through verified MIR at one common path. Each JVM ran Node first and
then rotated the same matrix to put JVM 22 first. Each invocation checked
all three configurations. Matching orders had identical artifact IDs and
matching fingerprints of Core verification, MIR verification, reader
selection and portable API evidence. API configurations rotated in order.

| Primary destination | CPU seconds | Elapsed seconds | Allocated GB | Lookups | Reuses |
| --- | ---: | ---: | ---: | ---: | ---: |
| Node 20.10 | 149.10 / 140.17 | 284.62 / 297.30 | 222.51 / 220.24 | 233 | 231 |
| JVM 22 | 144.68 / 135.04 | 299.96 / 287.41 | 214.85 / 212.57 | 228 | 227 |

Separate instrumented runs counted the lookups, including compiler
support reads. First use can read a selector owner before the build
scope begins. All lookups still read current grammar bytes. Two samples
per order and version are descriptive only. Node-first elapsed time
increased 4.46% and one JVM-first pair took 3.02% more CPU. An earlier
unbalanced pilot on the preceding compiler also took about 6% and 8%
more CPU respectively. The paired series used the same compiler baseline
throughout and reversed treatment order in its second pair.

### Recheck after the C11 change

The [newer compiler](https://github.com/burn2delete/uniform/commit/63306454a968fcdfe6277068becfcbee9f1e0646)
changed the C11 specification. A repeat of the portable comparison on
that revision produced different artifact IDs from the earlier compiler.
For each destination order, the baseline and optimized artifacts and
verification fingerprints still agreed in all four JVMs. The second
pair reversed the compiler order after the first showed a large swing.
See `:portable-recheck` in the [record](../proofs/reader-conditionals/grammar-measurements.edn).

| Primary destination | CPU seconds | Elapsed seconds | Allocated GB | CPU gain by pair |
| --- | ---: | ---: | ---: | ---: |
| Node 20.10 | 149.01 / 135.98 | 337.03 / 270.26 | 223.65 / 220.34 | 6.94%, 10.23% |
| JVM 22 | 152.61 / 147.22 | 353.77 / 430.91 | 215.95 / 212.65 | -32.66%, 26.51% |

The median CPU changes were 8.75% and 3.53% lower, respectively.
The rotated JVM build took 21.81% more elapsed time. Concurrent tests
and swap use varied during these runs. This small recheck establishes
evidence equality for the updated inputs. It gives little precision for
the portable build cost.

## How to read the numbers

The baseline is [Uniform b27bb3a70](https://github.com/burn2delete/uniform/commit/b27bb3a7091c834aee33100847f8fee9d5f9bb5d).
The fixtures, grammar, selectors and plan builder match
[17e0211b0](https://github.com/burn2delete/uniform/commit/17e0211b0e53f89a3c92a71d584326b609efde58).
The earlier assessment measured 31.65 ms of CPU for the conditional
provider and 155.88 and 158.07 ms for the two alternating plans. All
percentages here compare contemporaneous measurements.

The [driver](../tools/uniform/reader/conditionals/grammar_benchmark.clj)
uses the original [plan builder](../tools/uniform/reader/conditionals/measure.clj).
Each pair checks observations, including fingerprints with metadata.
It checks plan cache events, object identity, function tables, selection
receipts, source hashes and stdout outside the timers.

* JVM 22 and 23 select different literals, `exact` and `modern`. Both
  the manual input and the conditional plan change.
* JVM 21 and 23 select `modern`. The manual plan can be identical.
  R2 must keep separate receipts and plans. Fixed JVM 22 is a control.
* The provider sample times descriptor setup through source records for
  [codec.uform](../examples/reader-conditionals/codec.uform). JVM 11, 17,
  20, 21, 22 and 23 alternate with Node 20.10. Module analysis checks the
  chosen provider and the JVM-only import after timing. Dependency loading
  and execution lie outside the timed interval.
* Each cold plan starts with empty source and plan caches. First use also
  includes lazy initialization of the Uniform selector owners. Both exclude
  launching Java and loading the Clojure compiler.

Measurements used OpenJDK 26.0.1 and Clojure 1.12.5. `ThreadMXBean`
measures calling-thread CPU and allocated bytes. Elapsed time uses
`System.nanoTime`. Each row reports the median of process medians,
averaging the middle values for an even count. Gains compare those
two medians directly. Positive gains mean lower CPU time. The host ran
other workloads. Scheduling, GC and JIT activity affected the results.
Disk pressure stopped the series between pairs five and six. After a
host restart the final pair ran against the same source and driver hashes.

### Why use two comparisons?

The [whole-tree comparison](../tools/uniform/reader/conditionals/grammar_pairs.clj)
isolates the compiler checkouts under separate class loaders with only
the JDK as parent. Each loads its own Clojure runtime and compiler.
Both use the same measurement thread, fixtures and working directory.
Changing the load order reversed large apparent effects on a manual
control that never looked up a grammar. Even loading the same baseline
twice gave a 15.7% first-build CPU advantage to the second copy. Loading
the same candidate twice in reverse order gave the first copy 17.9%
higher CPU. Unchanged warm code allocated differently across loaders.

The [direct comparison](../tools/uniform/reader/conditionals/grammar_comparison.clj) removes
that source of variation. It loads the 11 changed definitions from
the trusted baseline checkout and restores the candidate definitions
in a single Clojure runtime. It alternates the two sets of definitions
outside measured intervals, checks that only the candidate keeps a table,
and checks cleanup. It gives each arm fresh invocation caches.
It shares the existing runtime and lazy initialization. First-use timings
therefore come from separate JVMs with whole compiler trees. In a direct
unchanged-baseline control the conditional JVM 21/23 difference was
1.9% and the manual difference was 0.5%.

There are six fresh paired JVMs for the plans and six for the provider
in both the direct and isolated comparisons. Initial order and destination
order reverse on even trials. Four blocks use ABBA or BAAB ordering.
The direct alternating plans use three such groups with order reversed
in the middle.
A warm block primes both destinations, revisits them and times twelve
hits per arm. A cold block times twelve builds per arm. Each provider
block warms both inputs, then times two full cycles. Every completed
block contributes. No adjustment for control drift was applied.

## Where warm plan CPU remains

One additional diagnostic used the same seven reader files on
[63306454a](https://github.com/burn2delete/uniform/commit/63306454a968fcdfe6277068becfcbee9f1e0646).
It timed the [canonical encoder](../bootstrap/clojure/src/uniform/pass_cache/canonical_encode.clj)
inside warm [plan lookups](../bootstrap/clojure/src/uniform/bootstrap/collection_order.clj).
Each hit made ten calls to `canonical-bytes` and 2,193 to `canonical-sort`.
For JVM 22/23 the sort calls used a median 88.22 ms of CPU within 140.10 ms
for the instrumented plan. For 21/23 they used 91.99 ms within 144.70 ms.
They allocated about 161 MB of the 222 MB per plan in both cases.

To repeat the probe in a dedicated JVM, use the optimized compiler with
a 768 MB heap and the other flags below. Prime both destinations using
the [plan builder](../tools/uniform/reader/conditionals/measure.clj)
with the conditional version fixture inside one source and plan cache
scope. Start with the uninstrumented plan. Use `with-redefs-fn` to wrap
one function at a time. Probe `occurrence-record`, `validate-plan!`,
`canonical`, `canonical-bytes`, `canonical-sort`, then `canonical-bytes`
restricted to the six-element plan preimage.
Sum the same thread counters around each call, counting
only the two-argument arity of `canonical-bytes`. Warm each wrapper with
both destinations. For each wrapper time twelve more builds, alternating
destinations and reversing wrapper order every two rounds. Require a hit
and the original plan object for each destination. Take the median of
the per-build sums. These nested measurements include probe overhead.
They cannot be added together or read as achievable savings.

A separate count left every sort decision in place. After priming,
alternate each pair twice. For each `canonical-sort` input with two or
more elements, check that every element is a pair of canonical nodes,
the first tagged `:keyword`, and that their printed keys are distinct.
Sum `(count (pr-str entry))` and `(count (pr-str (first entry)))` for
those entries under the original printer bindings. All 2,163 such
sorts per hit passed this check in all eight hits. The entries accounted
for 2,110,767 characters per plan on JVM 22 and 2,110,801 on JVM 21
and 23. The keys alone accounted for 244,001 in each case.

Restricting the same count to the six-element plan preimage gave 802
multi-element sorts per hit. All 802 had distinct printed keyword keys.
Their entries used 855,190 or 855,196 characters and their keys used
106,695. Nested values can occur repeatedly in these totals. The counts
cover temporary sort text only. Whether a shorter sort key preserves
the exact ordering and improves CPU time remains open.

## Reproduction

Use trusted checkouts and the JDK and Clojure versions above. For the
measured comparison make two copies of the baseline. In the second copy
install the seven compiler files listed by path and Git blob in the
[measurement record](../proofs/reader-conditionals/grammar-measurements.edn).
Copy the three `grammar_*.clj` drivers from
[`tools/uniform/reader/conditionals`](../tools/uniform/reader/conditionals/)
into the second checkout. Run from this checkout. Set `before` to the
absolute path of the first checkout. The direct driver temporarily
loads definitions from it and must run in a dedicated JVM.

```sh
cp=$(clojure -Spath)
measure() {
  nice -n 12 java -XX:-UsePerfData -Xmx1392m -Xss5m \
    -XX:ActiveProcessorCount=1 -XX:+UseSerialGC "$@"
}
compare=uniform.reader.conditionals.grammar-comparison
pairs=uniform.reader.conditionals.grammar-pairs
bench=uniform.reader.conditionals.grammar-benchmark
for n in 1 2 3 4 5 6
do
  for group in provider plans tools
  do
    measure -cp "$cp" clojure.main -m "$compare" "$group" "$before" "$n"
    measure -cp "$cp" clojure.main -m "$pairs" "$before" "$group" "$n"
  done
  measure -cp "$cp" clojure.main -m "$pairs" "$before" loader "$n"
done
measure -cp "$cp" clojure.main -m "$compare" control "$before" 1
measure -cp "$cp" clojure.main -m "$compare" alternate "$before" 1
```

For the whole-process confirmation switch only the bootstrap source
directory at the front of the class path. Keep the same tools and
dependency jars. The following assumes the default relative class path
begins with `bootstrap/clojure/src:tools`. Run the four commands in the
given order for odd trials, reversing the two compiler names for even
trials. For first use run one fresh `prime` per tree per trial, also
alternating order.

```sh
n=1
for side in base candidate candidate base
do
  root=$PWD
  if test "$side" = base
  then root=$before
  fi
  measure -cp "$root/$cp" clojure.main -m "$compare" whole "$side" "$n"
done
measure -cp "$before/$cp" clojure.main -m "$bench" prime "$n"
measure -cp "$PWD/$cp" clojure.main -m "$bench" prime "$n"
```

For heap measurements use each class path with `-XX:-UseTLAB`.
For portable comparisons use a disposable copy at the same absolute
path for both versions. Install the corresponding bootstrap sources
before launching a fresh JVM. Run `portable` in ABBA order and
`counts` once per version. Use the driver in both copies.

```sh
measure -XX:-UseTLAB -cp "$cp" clojure.main -m "$bench" retention
measure -XX:-UseTLAB -cp "$cp" clojure.main -m "$compare" memory
measure -cp "$cp" clojure.main -m "$bench" portable
measure -cp "$cp" clojure.main -m "$bench" counts
```

Capture each process's EDN separately. Timed triples are thread CPU
nanoseconds, elapsed nanoseconds and allocated bytes. Check equal evidence
and sample counts by case and destination order before taking medians.
Omit the priming row from warm and cold summaries. The recorded trial
pairs list the original compiler first. Calculate percentage gain as
`100 * (1 - optimized / original)` before rounding. Portable artifact
identities can depend on the absolute fixture path. Compare each pair
at one common path.
