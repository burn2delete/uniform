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
shasum -a 256 -c <<'HASHES'
17acb444cf126474a385741be4b7274f74d70ea0b5f9e6a8324494a7cd4928fe  sim-boot/evidence/compiler.json
f20c5e5df8507adfb57219bb4dc640adbfae7a84fb2662add642ce32ed46933d  sim-boot/BootSpec.lean
c8b8f3efce778447808233506a521b53da0504dbf80cff839ac67412340a1adf  ../uniform-silicon/uma/ecc/ProtectedRows.lean
1cc6d9fa4202ac40e9c6e756ca94d1b0e331b5a23711b01bde660301e8a409ac  ../uniform-silicon/uma/ecc/Secded.lean
HASHES
LEAN_NUM_THREADS=1 node reliability/verify.mjs --build
~~~

The replay checks `BootLowering` and `ProtectedBoot` with Lean 4.37.1 and
compares the packed and tiled boot traces with the original fixtures.
Production deployment remains on hold.
