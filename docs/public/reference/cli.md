# Command Line

The public `gravity` command is the user-facing compiler and runner boundary.
In this checkout, invoke it as `./bin/gravity` from the repository root.

## Inspect the Command

```bash
./bin/gravity help
./bin/gravity --version
```

The current version output is structured data. It reports whether the selected
command is bootstrap-hosted, packaged as the JVM CLI, or a seedless release.
Scripts should inspect those facts instead of inferring them from the filename.

## `gravity check`

```text
gravity check <file.qst|file.gravity>
```

Reads and checks source without executing `main`.

```bash
./bin/gravity check examples/core-app.gravity
```

Success exits with status `0`. Rejected source exits nonzero and emits a
structured diagnostic with a stable rule identifier where the current
implementation owns one.

## `gravity run`

```text
gravity run <file.qst|file.gravity>
```

Checks the executable subset and invokes its zero-argument `main` function.

```bash
./bin/gravity run examples/core-app.gravity
```

## `gravity compile`

```text
gravity compile <file.qst|file.gravity>
gravity compile <file.qst|file.gravity> -o <executable>
```

Compiles the current hosted subset and can write an executable launcher:

```bash
./bin/gravity compile examples/core-app.gravity -o target/core-app
./target/core-app
```

The command help also advertises explicit target and lowering options. The
verified MIR-to-C experiment is implementation-present but public exposure is
disabled pending its governance records. An exact disabled request fails
closed rather than claiming target support.

## `gravity test`

Runs the current public bootstrap test subset:

```bash
./bin/gravity test
```

This is not a full-language conformance claim.

## `gravity self-host verify`

Checks the current self-hosting evidence boundary:

```bash
./bin/gravity self-host verify
```

While the Clojure seed boundary remains active, this command writes or
references proof evidence and fails with diagnostic `P18T04007`. That failure
is intentional: it prevents an incomplete seed-retirement state from being
reported as complete.

## Artifact Commands

The bootstrap CLI exposes many artifact-oriented commands used by repository
development and conformance work. They inspect or emit evidence for specific
contracts. They are not all stable end-user commands, and an artifact command
does not imply that `gravity run` supports the feature it analyzes.

Use `gravity help` as the source of truth for the selected executable.

## Source and Output Boundaries

- Inputs must use `.gravity` or `.qst`.
- `check` and `run` do not make a seedless-release claim.
- `compile` output inherits the selected compiler's bootstrap status.
- `bin/gravity-bootstrap` is the explicit Clojure seed audit and recovery
  path.
