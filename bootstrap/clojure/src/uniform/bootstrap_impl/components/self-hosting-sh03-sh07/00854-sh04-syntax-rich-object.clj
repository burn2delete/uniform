(defn
 sh04-syntax-rich-object
 [syntax serialization-id]
 (uniform.syntax/rich-object
  syntax
  serialization-id
  (syntax-stage-assembly-operations)))
(defn-
 sh04-syntax-reader-expansion-history
 [source-path c2]
 (uniform.syntax/reader-expansion-history
  source-path
  c2
  (syntax-stage-assembly-operations)))
(defn-
 sh04-syntax-reader-expansions-current?
 [syntax-stream c2 boundary invocation history]
 (uniform.syntax/reader-expansions-current?
  syntax-stream
  c2
  boundary
  invocation
  history
  (syntax-stage-assembly-operations)))
(defn
 sh04-syntax-generated-products!
 [source-path
  binding
  base
  semantic-source-id
  reader-binding
  reader-source-revision]
 (uniform.syntax/generated-products!
  source-path
  binding
  base
  semantic-source-id
  reader-binding
  reader-source-revision
  (syntax-stage-assembly-operations)))
(defn
 sh04-syntax-sh02-descriptor
 [source-path binding summary]
 (uniform.syntax/envelope-descriptor
  source-path
  binding
  summary
  (syntax-stage-assembly-operations)))
