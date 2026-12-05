# P18-T01 Thin CLI Wrapper Report

Task: `P18-T01`
Status: complete for the bootstrap-hosted thin wrapper milestone
Date: 2026-07-01

## Evidence

- Proof artifact:
  `docs/artifacts/phase-18/cli/p18-t01-thin-cli-wrapper-proof.edn`
- Public wrapper:
  `bin/uniform`
- Explicit bootstrap recovery wrapper:
  `bin/uniform-bootstrap`
- Clojure evidence command:
  `clojure -M:uniform p18-t01-thin-cli-wrapper`
- Automated validation:
  `clojure -M:test`

The proof artifact id is
`sha256:3b915e0f4f0b60aa3221ba7df50a33bc508069b613fbb0c1c589a30ae5e8133c`.

## Command Proof

`bin/uniform --version` reports:

```text
:bootstrap-hosted? true
:seedless-release? false
:delegates-to "clojure -M:uniform"
```

`bin/uniform help` lists `check`, `run`, `compile`, and artifact command
forwarding.

`bin/uniform check examples/hello.uform` prints:

```text
uniform stage0 check passed: hello.main
```

`bin/uniform run examples/hello.uform` prints:

```text
Hello Uniform
```

`bin/uniform compile examples/hello.uform` emits a stage0 hosted artifact
with kind `:uniform/stage0-hosted-artifact`.

`bin/uniform run-compiled bootstrap/clojure/fixtures/rejected/core-app-builtin-arity.uform`
fails through the wrapper with stable diagnostic `L2-BUILTIN-ARITY`.

`bin/uniform --assert-seedless-release` fails with stable diagnostic
`P18T01001`, proving the thin wrapper cannot be claimed as the final seedless
release artifact.

## Capability Result

The P18-T01 proof records:

- `:thin-wrapper-present? true`
- `:bootstrap-command-present? true`
- `:check-delegates-to-stage0? true`
- `:run-delegates-to-stage0? true`
- `:compile-delegates-to-stage0? true`
- `:diagnostic-preserved? true`
- `:seedless-overclaim-rejected? true`
- `:final-seedless-release? false`

## Validation

`clojure -M:test` passed 239 tests and 11487 assertions with 0 failures and 0
errors.

```text
validation passed: 240 docs, 19 phase indexes, ASCII, no placeholders
```

## Limits

This completes only the P18-T01 bootstrap-hosted command shape. It does not
complete packaged JVM CLI work, self-hosted release artifact emission,
executable `compile -o` behavior, seedless release boundary proof,
reproducible release evidence, provenance, SBOM, signing records, or release
governance. Those remain Phase 18 downstream tasks.
