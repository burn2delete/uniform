# Special Forms

Special forms have evaluation rules that ordinary function calls cannot
express. Gravity keeps the semantic core deliberately small so every profile,
backend, optimizer, and safety checker can preserve the same meaning.

The language contract defines these core forms:

```clojure
quote if do let fn loop recur def var set! try throw match
```

Surface forms such as `defn` lower into this core.

## Current Executable Support

The public hosted runner currently executes `quote`, `if`, `do`, `let`, `fn`
inside function definitions, and top-level `def` as part of the `defn`
lowering. The broader compiler and self-hosting implementation contains
additional core-form work, but `gravity run` does not yet expose the full
language-contract set.

## `(quote form)`

Returns `form` as data without evaluating it.

```clojure
(quote (+ 1 2))
'(+ 1 2)
```

**Available now.**

## `(if test then else)`

Evaluates `test`, then exactly one branch. Only `false` and `nil` select
`else`.

```clojure
(if (> score 10) "ready" "blocked")
```

**Available now.**

## `(do expression*)`

Evaluates expressions from left to right and returns the last value.

```clojure
(do
  (println "score")
  19)
```

**Available now** for a nonempty executable body.

## `(let [binding expression ...] body*)`

Creates lexical bindings. Initializers evaluate from left to right.

```clojure
(let [base 5
      scale 7]
  (+ base (* scale 2)))
```

**Available now** with an even binding vector of simple symbol names.

## `(fn [parameter*] body*)`

Creates a function value. Parameters, result types, latent effects, captures,
ownership, and profile legality are part of the function contract.

```clojure
(fn [base scale]
  (+ base (* scale 2)))
```

**Available now** inside top-level function definitions with fixed-arity,
simple-symbol parameters.

## `(loop [binding expression ...] body*)`

Establishes local bindings and a recursion target.

**Language contract.**

## `(recur expression*)`

Transfers control to the nearest compatible `loop` or function recursion
point. Arity and types must match the target.

**Language contract.**

## `(def name expression)`

Creates a top-level definition in the current namespace. Definitions are
visible in module and artifact records rather than being hidden global
mutation.

```clojure
(def total
  (fn [base scale]
    (+ base (* scale 2))))
```

**Available now** for top-level function definitions. General definition
behavior belongs to the broader language contract.

## `(var name)`

Returns a top-level var object where the active profile permits var identity
and indirection.

**Language contract.**

## `(set! location expression)`

Updates an explicit mutable location accepted by the active profile. It never
means ambient mutation.

**Language contract.**

## `(try protected catch-clause+)`

Evaluates protected code and selects a compatible typed error handler. A
profile may lower errors to host exceptions, explicit result values, panic, or
rejection only as its contract permits.

**Language contract.**

## `(throw expression)`

Transfers control with a typed error value and records an error effect.

**Language contract.**

## `(match expression pattern branch ... )`

Evaluates a value once and selects a branch using typed patterns. Pattern
matching, exhaustiveness, guards, and result-type joining are governed by the
pattern contract.

**Language contract.**

## Surface Macros

The current bootstrap includes these familiar surface macros:

- `defn` for named function definitions;
- `when` for a one-branch conditional;
- `->` for thread-first expression construction.

Macro acceptance or internal lowering evidence does not automatically imply
that every expansion is executable by the current public runner. The expanded
forms must still fit its supported subset.
