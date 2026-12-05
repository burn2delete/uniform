# The Reader

The reader turns source bytes into forms and syntax records. Gravity programs
are defined over structured forms rather than raw source text, which allows
macros and compiler tools to work with code as data.

## Source Files

**Available now:** Gravity accepts UTF-8 source in files ending with
`.gravity` or `.qst`. The extensions are co-canonical. The supplied path and
extension remain provenance, while language semantics are shared.

A normal source file begins with one `ns` form:

```clojure
(ns example.main
  (:profile :hosted)
  (:target :jvm)
  (:effects #{:io/write})
  (:capabilities #{:io/stdout}))
```

The reader validates the shape of namespace clauses. Later compiler stages
decide whether the names, profile, effects, capabilities, safety mode, and
target are legal.

## Whitespace and Comments

Whitespace separates forms and is otherwise insignificant outside strings and
character literals.

A semicolon begins a line comment:

```clojure
; Explain why the contract needs stdout.
(println "hello") ; Comments continue to the end of the line.
```

`(comment ...)` is an ordinary form that macro or lowering rules may discard
in code positions.

## Symbols

Symbols name locals, definitions, namespaces, macros, types, and forms:

```clojure
value
total
gravity.core/map
http/get
/
```

A qualified symbol has one `/` between nonempty namespace and name segments.
The unqualified symbol `/` is valid as the division function.

## Keywords

Keywords are self-evaluating identifiers:

```clojure
:hosted
:io/write
:artifact/schema
```

They are commonly used for map keys, profiles, effects, capabilities, safety
modes, and artifact tags.

## Scalar Literals

The language contract defines these scalar families:

- `nil`;
- booleans: `true`, `false`;
- integers, decimals, floating values, and ratios;
- strings and characters;
- symbols and keywords.

Numeric spelling can be reader-valid and still fail later numeric, profile, or
safety analysis. The reader preserves a valid numeric spelling for the stage
that owns its meaning.

## Collection Literals

Lists:

```clojure
(total 5 7)
'(:ok 19)
```

Vectors:

```clojure
[5 7 19]
[base 5 scale 7]
```

Maps:

```clojure
{:name "gravity" :score 19}
```

Sets:

```clojure
#{:hosted :checked}
```

Collection literals are immutable at the source-language level. Allocation,
layout, ownership, and transient behavior are separate semantic decisions.

## Reader Abbreviations

The language contract reserves:

```clojure
'form
`form
~form
~@form
^meta form
@form
```

`'form` is shorthand for `(quote form)`. Syntax quote, unquote, metadata, and
deref preserve explicit syntax and source provenance for later compiler
stages.

The current public executable demonstrates ordinary quote. Do not assume every
reserved abbreviation is executable merely because the reader accepts its
surface spelling.

## Metadata

Metadata is compile-time data attached to syntax and, where allowed, to
definitions and artifacts:

```clojure
^{:doc "A score total"}
(defn total [base scale]
  (+ base (* scale 2)))
```

Reading metadata does not execute it. Unknown metadata is preserved unless a
profile or tool rejects it.

## Reader Errors

Reader failures use stable diagnostics for conditions such as:

- invalid UTF-8 or source extension;
- unbalanced delimiters;
- malformed strings or escapes;
- malformed numeric candidates;
- invalid symbol or keyword spelling;
- maps with an odd number of forms;
- malformed reader abbreviations or metadata;
- invalid namespace clause shapes.

Syntax that is well formed but illegal for a profile proceeds to semantic
analysis so the owning stage can report the correct rule.
