# Uniform Documentation

Uniform is a Clojure-inspired Lisp designed around one semantic model and many
compile-time profiles. Code remains data, but profiles, effects, capabilities,
safety, targets, and artifact provenance are part of the language contract.

This documentation is for people writing Uniform programs. The phase documents
elsewhere in this repository are the normative design and implementation
contracts.

## Start Here

- [Getting Started](guides/getting-started.md) - check, run, and compile a
  program with the current public command.
- [Learn Uniform](guides/learn-uniform.md) - learn the language through the
  hosted executable subset.
- [Language Reference](reference/README.md) - look up syntax, evaluation,
  special forms, and commands.

## Documentation Status

Uniform is under active implementation. These docs distinguish two kinds of
support:

- **Available now** means the behavior is exercised through the public
  `uniform` command in this repository.
- **Language contract** means the behavior is defined by the normative design
  documents but may not yet be executable through the public command.

The current public executable is bootstrap-hosted. It accepts `.uform`
source, supports the `:hosted` profile with the `:jvm` target for the
documented executable subset, and reports that the Clojure seed boundary has
not yet been retired. Run `uniform --version` to inspect that status rather
than inferring release properties from a source file.

## How Uniform Relates to Clojure

Uniform adopts Clojure's expression-oriented Lisp style, immutable collection
literals, namespaces, code-as-data model, and familiar spellings such as
`defn`, `let`, `if`, and `println`.

Uniform is not Clojure-compatible. In particular:

- every implementation namespace declares a compilation profile;
- a target is separate from a profile;
- effects describe what code does;
- capabilities describe the authority to do it;
- safe code cannot rely on undefined behavior;
- compiler and runtime outputs are typed artifacts with provenance.

See the [Uniform glossary](reference/glossary.md) for these distinctions.

## Reference Sources

Public documentation is derived from the implementation and the owning
contracts:

- [Surface Syntax Specification](../phase-01-core-language/011-l1-surface-syntax-specification.md)
- [Core Language Semantics](../phase-01-core-language/012-l2-core-language-semantics.md)
- [Namespace and Module System](../phase-01-core-language/013-l3-namespace-and-module-system-specification.md)
- [CLI Specification](../phase-13-tooling-and-developer-experience/177-t1-cli-specification.md)
- [Binary Distribution and Seedless Release](../phase-18-binary-distribution-and-seedless-release/README.md)

Runnable examples in this documentation use the checked-in files under
`examples/`.
