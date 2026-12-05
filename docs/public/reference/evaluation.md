# Evaluation

Uniform is expression-oriented. Every expression produces a value, transfers
control through an error path, performs a declared effect, reaches a
profile-defined panic path, or is rejected before execution.

## Self-Evaluating Forms

`nil`, booleans, numbers, strings, characters, and keywords evaluate to
themselves.

Collection literals evaluate their members and produce immutable collection
values:

```clojure
[1 (+ 1 1) 3]
{:name (str "grav" "ity")}
```

Quoted data is not evaluated:

```clojure
'(+ 1 2)
```

The result is list data rather than the number `3`.

## Symbols

A symbol in expression position resolves to a lexical binding, a definition in
the current namespace, an allowed core definition, or an explicitly qualified
definition.

Unresolved and ambiguous symbols are errors. Uniform does not silently turn an
unknown symbol into host-language behavior.

## Lists

A nonempty list is analyzed as one of:

1. a special form;
2. a macro invocation;
3. a function or dispatch call;
4. a declared profile or domain form.

For an ordinary call, the operator and arguments obey the language's
left-to-right evaluation contract. The call is legal only if its type,
effects, capabilities, ownership, safety, and profile facts are legal.

## Truth

Only `false` and `nil` are false. All other values, including `0`, empty
strings, and empty collections, are true unless a profile narrows a condition
to a stricter type.

## Order

The language contract specifies left-to-right evaluation for:

- function arguments;
- `let` binding initializers;
- expressions in `do`;
- effectful expressions.

An optimizer may reorder pure expressions only after analysis proves that the
change preserves semantics and diagnostics.

## Effects and Capabilities

An effect describes an action, such as writing output. A capability describes
authority to perform that action:

```clojure
(ns hello.main
  (:profile :hosted)
  (:target :jvm)
  (:effects #{:io/write})
  (:capabilities #{:io/stdout}))
```

Well-typed code can still be rejected if an effect is illegal for the active
profile or the matching capability has not been granted.

## Current Executable Boundary

**Available now:** the public hosted executable evaluates:

- scalar and collection literals;
- local symbols;
- `quote`, `if`, `do`, and simple-symbol `let`;
- zero-argument `main`;
- fixed-arity functions defined with `defn` or `def` plus `fn`;
- local function calls;
- the builtins listed in [Learn Uniform](../guides/learn-uniform.md).

The compiler contracts and internal artifact paths cover additional forms and
analysis stages. That broader evidence must not be treated as a claim that
`uniform run` executes the complete designed language.
