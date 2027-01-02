# Simulator kernel projection

## Purpose and boundary

[uniform.compiler.sim-boot](../../bootstrap/clojure/src/uniform/compiler/sim_boot.clj) compiles the single typed Uniform OS startup entry for the [simulation interface](https://github.com/burn2delete/uniform-specs/blob/1654b5cc93d188505f5e4aeecafddddd473580fe/sim-boot/CONTRACT.md). It is an explicitly selected stage-0 experiment. Its receipt is non-deployable. It makes no change to general target support, Checked Core admission, the reader or the self-hosting path.

## Requirements and dependencies

The Clojure tool reads a UTF-8 `.uform` snapshot through the existing seed reader. A fixed `:kernel` module declares the exact effects and capabilities of the board, one export and eight typed ports. The only executable forms are a finite tree of `if` branches, Boolean ports, I64 equality and tail device requests. The compiler checks both children, including statically unreachable branches. No foreign calls, recursion, hidden helpers, unsafe islands or user-selected objects enter this image.

The board must supply the three named providers and room for ten 128-bit words. The 160 bytes account for the supervisor's static frame. The existing Silicon implementation also uses processor-private storage, measured separately in the integration report.

## Outputs and verification

With sibling checkouts, run from the compiler root.

~~~sh
clojure -Srepro -M -m uniform.compiler.sim-boot ../uniform-os/boot/start.uform ../uniform-computer/sim/boot.edn
clojure -Srepro -M tools/sim_boot_test.clj
~~~

The JSON receipt binds source and compiler hashes, grants, port order, a branch tree with source IDs and half-open byte spans, the scalar projection and its digest. [BootLowering.lean](BootLowering.lean) proves the branch bound, preservation of the selected command and decoding for valid commands. The proof models the checked tree and its scalar semantics. It assumes correct reading, source checks and execution of the emitted expression.

[Focused tests](../../tools/sim_boot_test.clj) exercise real source changes, malformed board files, invalid declarations, missing providers, wrong types and unsafe memory layouts. The standalone compiler emits the receipt. The separate `node sim-boot/run.mjs --test --packed` command in Uniform Specs compares the emitted scalar program with the OS projection produced by Lean, builds the ROM with Silicon's Lean assembler and checks its device effects.

## Protected compact memory

The compiler still emits the first boot's scalar expression, eight inputs
and 160-byte static frame. The [fixture](../../tools/sim_boot_test.clj)
pins the original projection by its SHA-256 digest.
It rejects added repair calls, providers, effects, capabilities and status
arguments. The memory controller owns correction. The supervisor owns
isolation and cold restart. Neither requires a new instruction or grant.

[ProtectedBoot.lean](ProtectedBoot.lean) composes the compiler theorem with
the Silicon model for a sequence of protected metadata reads. Given a
snapshot supplied through that model, correctable reads yield exactly the
original command and preserve the branch bound. Detected double faults
withhold the entire result. Substituting zero would allow a valid device
command. This is conditional on the original lowering assumptions and the
metadata interface. It does not cover corruption of the code, pins or CPU.

### Reproducing the protected boot proof

The Clojure fixture needs read access to Uniform OS and Uniform Computer.
The full Lean replay also needs the private Uniform Specs, Uniform Silicon
and Uniform Intelligence checkouts. A public compiler checkout alone cannot
resolve these imports. The [original receipt](https://github.com/burn2delete/uniform-specs/blob/b54bd8e8fa8c7024fec1bbe5c3dde150d91acdca/sim-boot/evidence/compiler.json)
requires Specs access. Its file hash covers the entire receipt, including
the scalar projection digest checked by the fixture.

From the Specs root, with Silicon alongside it, verify the exact external
inputs to the compiler proof before running the six-repository replay.

~~~sh
shasum -a 256 -c <<'HASHES' && LEAN_NUM_THREADS=1 node reliability/verify.mjs --build
17acb444cf126474a385741be4b7274f74d70ea0b5f9e6a8324494a7cd4928fe  sim-boot/evidence/compiler.json
f20c5e5df8507adfb57219bb4dc640adbfae7a84fb2662add642ce32ed46933d  sim-boot/BootSpec.lean
c8b8f3efce778447808233506a521b53da0504dbf80cff839ac67412340a1adf  ../uniform-silicon/uma/ecc/ProtectedRows.lean
1cc6d9fa4202ac40e9c6e756ca94d1b0e331b5a23711b01bde660301e8a409ac  ../uniform-silicon/uma/ecc/Secded.lean
HASHES
~~~

The replay checks `BootLowering` and `ProtectedBoot` with Lean 4.37.1 and
compares the packed and tiled boot traces with the original fixtures.
Production deployment remains on hold.

## Retrying an internal operation

[RetiredBoot.lean](RetiredBoot.lean) composes the protected projection
with one private retirement record. If the reply is lost after commit,
a matching retry returns the original lowered word. Even if the inputs
would now select another branch, the authorization count advances once.
After acknowledgement a late duplicate leaves the entire state unchanged
and produces no commit or reply at any cut. A failed protected
snapshot still withholds the authorization. These are simulator results
within a live epoch and make no guarantee about external device actions.

The [P7 fixture](../../tools/sim_boot_test.clj) pins the existing
`cpu/retry` command to word 256 and rejects extra arguments, ports,
providers, grants and receipt operations. The instruction ABI, language,
reader, eight boot inputs, compiled image and production hold are unchanged.
The controller owns sequence numbers and acknowledgements.

Run `clojure -Srepro -M tools/sim_boot_test.clj` from this repository
with the sibling checkouts described above. For enhancement 3, use the
same proof inputs plus the Silicon module below. The replay used the
[Uniform Specs runner at `53e096564e`](https://github.com/burn2delete/uniform-specs/blob/53e096564efcd5724d34ea6dc9f5cb49382fd663/retirement/verify.mjs).
From the Specs root, check both hashes and replay the six repositories.

~~~sh
shasum -a 256 -c <<'HASHES' && LEAN_NUM_THREADS=1 node retirement/verify.mjs --build
e45aafa8a5d729a0b35e14483b53c857e9498c86f594961a4631de368e680ebe  retirement/verify.mjs
fd13a32fc31553b4c57962b025ce9099cc7b40b9a5cab0aaf68502ef956c9343  ../uniform-silicon/uma/ecc/Retirement.lean
HASHES
~~~

The runner compares both packed and tiled replay with the original ROM,
compiler receipt, handoff, boot, interruption, cut-point and pressure traces.

## Bounded GC and the boot command stream

[BoundedBoot.lean](BoundedBoot.lean) checks an ordered list of scalar
projections. Each entry has a checked snapshot, a fresh serial and a
finite schedule of interrupted sends and ACKs followed by delivery.
With enough serial space, the returned list equals the fault-free list
word for word. A failed snapshot withholds the command and stops the
remaining suffix. This proof covers the projection inside one live
epoch. The OS and memory controller own recovery and service timing.

The [P7 tests](../../tools/sim_boot_test.clj) evaluate the emitted
scalar program against all 11 OS vectors in order, including repeated
halts. They reject extra timing pins, grant fields, capabilities and
receipt commands. The controller can miss a grant without a new guest
instruction or extra caller obligation. No language, reader, boot ABI
or device behavior changes.

The owner authorized merging this simulator source into `main`. The
boot image is for simulation only. This experiment includes no release
or deployment.

Run `clojure -Srepro -M tools/sim_boot_test.clj` in this repository.
Find the commit that landed enhancement 5 in a full Uniform Specs
clone with current remote references.

~~~sh
git log -1 --first-parent --diff-filter=A --format=%H origin/main -- fault-gc/evidence.json
~~~

At that commit the [Uniform Specs evidence](https://github.com/burn2delete/uniform-specs/blob/main/fault-gc/README.md#reproduce)
identifies all five sibling revisions on main. From that Specs checkout
verify the inputs and run the full simulator and Lean 4.37.1 replay.

~~~sh
shasum -a 256 -c <<'HASHES' && LEAN_NUM_THREADS=1 node fault-gc/verify.mjs --build
89f4679029890d105886541c5e8e10b049f971b8da493e72f4f4c8cce805ba99  fault-gc/evidence.json
740309f068a62e65e70840c27c15724597201bcb454d954286b89294a66c2a0c  fault-gc/verify.mjs
9a4e31bbaa0e40b79a98583c096c5e094ddf97295b08a6c9dd4f3f5b921a103f  fault-gc/boot.mjs
dec024bd04480d0304c09699f82f5fb48bd4f996986cdb88d49482ff56fc5aac  ../uniform-silicon/uma/ecc/RetryTrace.lean
4df4f138d968cf4ba6ef934df9c5afe930799d28a1aaa68c0b12ce009f6c4d60  ../uniform/proofs/sim-boot/BoundedBoot.lean
HASHES
~~~

The bounded mode must reproduce the original packed and 4x16 ROM,
compiler receipt, handoff, boot, interruption, cut-point and pressure
traces. The private retry frame only tests internal result delivery.
This gives no durable or external effect guarantee.
