# Learn Gravity

This guide introduces Gravity through `examples/core-app.gravity`, a program
that the current public command can check, run, and compile.

## Forms and Evaluation

Gravity source is made of forms. Literal forms such as numbers, strings, and
keywords represent data. A nonempty list usually represents a special form,
macro call, or function call:

```clojure
19
"gravity"
:ready
(+ 5 14)
(println "hello")
```

Gravity is expression-oriented. `if`, `let`, and `do` all produce values.
Function arguments, binding initializers, and effectful expressions evaluate
from left to right in the language contract.

Only `false` and `nil` are false in a condition. Every other value is true.

## Namespace Contracts

The example begins:

```clojure
(ns core.app
  (:profile :hosted)
  (:target :jvm)
  (:exports [main total build-record render])
  (:effects #{:io/write})
  (:capabilities #{:io/stdout})
  (:safety :safe))
```

A namespace is a compilation contract, not only a name. This one declares:

- a hosted semantic profile;
- a JVM target;
- four public definitions;
- a visible output effect and its required authority;
- safe-code mode.

The profile decides which language and runtime assumptions are legal. The
target decides what artifact family should be emitted. A target cannot make
behavior legal if the profile rejects it.

## Defining and Calling Functions

`defn` defines a named function:

```clojure
(defn total [base scale]
  (+ base (* scale 2)))
```

The current public executable supports fixed-arity parameter vectors and local
function calls. Calls evaluate their arguments left to right.

```clojure
(total 5 7)
```

This evaluates to `19`.

In the language contract, `defn` is a surface macro that lowers to the smaller
semantic core built from `def` and `fn`.

## Local Bindings

Use `let` to give names to intermediate values:

```clojure
(let [score (total 5 7)
      record (build-record "gravity" score)]
  (render record))
```

Bindings are initialized from left to right. A later initializer can use an
earlier binding. Bindings are immutable unless code explicitly introduces a
mutable location that the active profile permits.

## Branching and Sequencing

`if` evaluates one condition and exactly one branch:

```clojure
(if (> score 10)
  "ready"
  "too-small")
```

`do` evaluates several expressions from left to right and returns the value of
the last expression:

```clojure
(do
  (println "core-app")
  (println (render record))
  (println (pr-str (list :ok score))))
```

Output is effectful. That is why the namespace declares `:io/write` and
requires `:io/stdout`.

## Collections

The current hosted subset supports vector, map, set, and quoted list data.
Collection literals are immutable:

```clojure
["core" "app"]
{:name "gravity" :score 19}
#{:checked :hosted}
'(:ok 19)
```

The executable subset also provides these collection functions:

| Function | Purpose |
| --- | --- |
| `vector` | Construct a vector from its arguments. |
| `list` | Construct a list from its arguments. |
| `hash-map` | Construct a map from key/value pairs. |
| `conj` | Add a value using the collection's semantics. |
| `assoc` | Associate one or more key/value pairs. |
| `get` | Look up a key, with an optional fallback. |
| `first`, `second`, `rest` | Read sequential values. |
| `count` | Count collection entries. |

For example:

```clojure
(defn build-record [name score]
  (assoc (hash-map :name name)
         :score score
         :tags (conj (vector "core") "app")))
```

Keywords such as `:name` and `:score` are self-evaluating data values and are
commonly used as map keys.

## Numbers, Comparison, and Text

The current executable subset includes:

- arithmetic: `+`, `-`, `*`, `/`;
- comparison: `=`, `<`, `>`, `<=`, `>=`;
- text conversion and concatenation: `str`;
- readable data printing: `pr-str`;
- line output: `println`.

`pr-str` produces readable Gravity data within the current bounded bootstrap
value algebra. `println` produces human-oriented output.

## Run the Complete Example

```bash
./bin/gravity check examples/core-app.gravity
./bin/gravity run examples/core-app.gravity
```

Expected program output:

```text
core-app
gravity:19:2
(:ok 19)
```

## What to Learn Next

- [Reader reference](../reference/reader.md)
- [Evaluation reference](../reference/evaluation.md)
- [Special forms reference](../reference/special-forms.md)
- [Glossary](../reference/glossary.md)

The language contract includes substantially more than the current executable
subset. Reference pages label that boundary so that designed behavior is not
mistaken for released behavior.
