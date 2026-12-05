# Getting Started

This guide gets a Uniform program through the current public command. It uses
the bootstrap-hosted executable surface that is available in this repository.

## What You Need

From the repository root, the current launcher requires:

- a Java runtime compatible with the packaged JVM CLI;
- the Clojure CLI, used to resolve the bootstrap runtime classpath;
- the executable `bin/uniform` launcher included in this checkout.

Confirm the tools and inspect the command boundary:

```bash
java -version
clojure -Sdescribe
./bin/uniform --version
./bin/uniform help
```

The version record intentionally reports `:bootstrap-hosted? true` and
`:seedless-release? false` while the Clojure seed boundary remains active.

## Your First Program

Uniform programs normally begin with an `ns` form:

```clojure
(ns hello.main
  (:profile :hosted)
  (:target :jvm)
  (:effects #{:io/write})
  (:capabilities #{:io/stdout}))

(defn main []
  (println "Hello Uniform"))
```

This exact program is checked in as `examples/hello.uform`.

The namespace declaration says:

- `hello.main` is the namespace name;
- `:hosted` is the compile-time profile;
- `:jvm` is the requested target;
- the program may perform the `:io/write` effect;
- it requires the `:io/stdout` capability.

An effect is not permission by itself. The effect describes the action, while
the capability describes the required authority.

## Check the Program

```bash
./bin/uniform check examples/hello.uform
```

Expected output:

```text
uniform stage0 check passed: hello.main
```

`check` reads and analyzes the source without running `main`. A malformed
program or an unsupported contract fails with a structured diagnostic and a
nonzero exit status.

## Run the Program

```bash
./bin/uniform run examples/hello.uform
```

Expected output:

```text
Hello Uniform
```

The current executable subset requires a zero-argument `main` function.

## Compile an Executable

```bash
./bin/uniform compile examples/hello.uform -o target/hello
./target/hello
```

The generated executable should print the same output as `uniform run`.
Compilation is still inside the bootstrap-hosted product boundary; generating
an executable does not by itself prove that the compiler is seedless.

## Source Extensions

`.uform` is the canonical Uniform source file extension.

Other source extensions are rejected before the reader processes forms.

## Next Steps

- Continue with [Learn Uniform](learn-uniform.md).
- Read the [CLI reference](../reference/cli.md).
- Look up [reader syntax](../reference/reader.md).
- Learn the difference between a [profile, target, effect, and capability](../reference/glossary.md).
