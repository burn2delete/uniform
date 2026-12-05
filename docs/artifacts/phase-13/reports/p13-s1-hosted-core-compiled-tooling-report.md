# P13-S1 Hosted Core Compiled Tooling/Developer-Experience Report

Date: 2026-06-30
Agent: Codex
Task: P13-S1

## Command

```bash
clojure -M:uniform hosted-core-compiled-tooling bootstrap/clojure/fixtures/accepted/core-app.uform
```

## Artifact

- Proof artifact: `docs/artifacts/phase-13/tooling/stage0-hosted-core-compiled-tooling-proof.edn`
- Artifact id: `sha256:6aff9e3d049bce3c97822653c18fdbe955a148a0fb89d7226f5fb0effc4c899a`
- Tooling report id: `sha256:3d03298212b69fd9daaaf131475424e47c7b7a6ba4ebd14793b0f8fbf7df2917`
- Compiled plan id: `sha256:d1e4a5b45b90a4f79d6703d10821f7174cf3f02bea56108922c74bb631537d02`

## Accepted Capability

The accepted fixture is `bootstrap/clojure/fixtures/accepted/core-app.uform`.
The command compiles the hosted core app to a stage0 instruction plan, executes
that plan, and records tooling/developer-experience metadata for the compiled
app path.

Accepted stdout:

```text
core-app
uniform:19:2
(:ok 19)
```

The proof records CLI, REPL, formatter, linter, LSP, debugger, documentation,
dev server, registry UX, IR inspector, profiler, safety audit, AI tooling, and
tooling UI records for the compiled app path.

## Rejected Fixtures

- `core-app-tooling-cli-authority.uform` -> `T1003`
- `core-app-tooling-repl-capability.uform` -> `T2002`
- `core-app-tooling-formatter-roundtrip.uform` -> `T3002`
- `core-app-tooling-linter-autofix.uform` -> `T4003`
- `core-app-tooling-lsp-diagnostic.uform` -> `T5001`
- `core-app-tooling-debug-redaction.uform` -> `T6004`
- `core-app-tooling-docs-stale.uform` -> `T7001`
- `core-app-tooling-dev-hot-reload.uform` -> `T8003`
- `core-app-tooling-registry-capability-diff.uform` -> `T9001`
- `core-app-tooling-ir-origin.uform` -> `T10002`
- `core-app-tooling-profiler-elision.uform` -> `T11003`
- `core-app-tooling-safety-unsafe-island.uform` -> `T12001`
- `core-app-tooling-ai-generated-source.uform` -> `T13002`

## Validation

```text
clojure -M:test
Ran 162 tests containing 8917 assertions.
0 failures, 0 errors.
```

## Limits

This is a compiled app metadata gate. It does not claim a production CLI,
interactive REPL server, LSP server transport, debugger runtime session, dev
server process, registry UI service, profiler runtime, AI patch application,
or self-hosted tooling.
