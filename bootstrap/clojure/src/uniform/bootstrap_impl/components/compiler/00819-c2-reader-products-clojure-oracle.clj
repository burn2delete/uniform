;; Only the compatibility reader may reuse the Uniform-owned grammar.
;; Keep the authenticated SH03 and standalone table paths independent.
(clojure.core/require 'uniform.reader.grammar)

(def ^:private standard-compatibility-reader uniform.reader/compatibility-reader-products)

(def ^:private stage1-grammar-owner
  {:resolve stage1-reader-owned-source-file
   :extract stage1-reader-extract-table
   :validate! stage1-reader-validate-table!})

(def ^:private stage1-grammar-defaults
  (mapv (fn [v] [v @v])
        [#'stage1-reader-table #'stage1-reader-table-form
         #'stage1-reader-owned-source-file #'stage1-reader-extract-table
         #'stage1-reader-validate-table! #'stage1-reader-fail!
         #'slurp #'io/reader #'io/input-stream #'io/copy #'read
         #'io/make-reader #'io/make-input-stream
         #'read-source-form-records #'bootstrap-read-source-form-records
         #'c2-source-unit-record #'c2-token-record #'c2-form-record
         #'stage1-reader-token-stream #'stage1-reader-products-from-token-stream
         #'read-source-form-records-host-oracle
         #'reader-host-oracle/read-source-form-records-host-oracle
         #'line-start-indices #'skip-ignored! #'source-span #'safe-excerpt
         #'abbreviation-kind #'source-metadata #'form-kind
         #'classify-reader-diagnostic #'fail!
         #'source-span/line-start-indices #'source-span/source-span
         #'source-span/line-terminator-char? #'source-span/char-index-at
         #'source-span/source-location #'source-span/utf8-byte-count
         #'reader-cursor/skip-ignored! #'reader-cursor/skip-line-comment!
         #'reader-primitives/safe-excerpt #'reader-primitives/abbreviation-kind
         #'reader-primitives/source-metadata #'reader-primitives/form-kind]))

(defn- compatibility-reader-table []
  (let [owner (when (and (string? stage1-reader-source-path)
                         (nil? *authenticated-source-form-records*)
                         (nil? *h6-seed-data-input*)
                         (not source-input/*module-analysis-interposed?*)
                         (not *suppress-read*) (nil? *reader-resolver*)
                         (nil? *default-data-reader-fn*) (identical? {} *data-readers*)
                         (every? (fn [[v default]] (identical? default @v))
                                 stage1-grammar-defaults))
                stage1-grammar-owner)]
    (uniform.reader.grammar/table! owner stage1-reader-source-path stage1-reader-table)))

(defn c2-reader-products-lossless-clojure-oracle
  "Read the complete source occurrence product without applying a destination.

  This is the explicit C2 compatibility-reader seam for source-preserving tools
  such as formatting. It retains the parsed source occurrence product, including
  all branch occurrences, without reader-conditional selection or a compiler
  receipt."
  ([source-path source-text reader-options]
   (c2-reader-products-lossless-clojure-oracle
    source-path source-text reader-options
    (reader-project-context-for-source source-path)))
  ([source-path source-text reader-options project-context]
   (let [read-products uniform.reader/compatibility-reader-products]
     (read-products
      source-path source-text reader-options project-context
      {:source-unit-record-var #'c2-source-unit-record
       ;; An injected consumer can inspect or retain the original Var.
       :reader-table-var (if (identical? standard-compatibility-reader read-products)
                           #'compatibility-reader-table
                           #'stage1-reader-table)
       :token-stream-var #'stage1-reader-token-stream
       :token-record-var #'c2-token-record
       :parsed-products-var #'stage1-reader-products-from-token-stream
       :form-record-var #'c2-form-record
       :reader-fail-var #'c2-reader-fail!
       :source-span-var #'source-span}))))

(defn c2-reader-products-clojure-oracle
  ([source-path source-text reader-options]
   (c2-reader-products-clojure-oracle
    source-path source-text reader-options
    (reader-project-context-for-source source-path)))
  ([source-path source-text reader-options project-context]
   (reader-conditionals/select-products!
    source-path source-text
    (c2-reader-products-lossless-clojure-oracle
     source-path source-text reader-options project-context))))

(defn c2-reader-products
  ([source-path source-text reader-options]
   (c2-reader-products source-path source-text reader-options
                       (reader-project-context-for-source source-path)))
  ([source-path source-text reader-options project-context]
   (c2-reader-products source-path source-text reader-options project-context nil))
  ([source-path source-text reader-options project-context reader-source-path]
   (let [source-bytes (.getBytes source-text
                                 java.nio.charset.StandardCharsets/UTF_8)
         resolved (sh03-reader-resolved-result!
                   source-path source-bytes project-context reader-options reader-source-path)]
     (sh03-reader-adapt-products!
      source-path source-text source-bytes reader-options project-context
      resolved))))

(declare c2-syntax-seed-stream
         c2-deferred-semantic-literals
         c2-top-level-products
         c2-reader-capability-proof
         c2-reader-overrides-from-forms
         c2-reader-extension-invocations)

(defn- c2-reader-product-projection-ops
  []
  {:syntax-object-stream syntax-object-stream
   :c2-literal-records c2-literal-records
   :c2-reader-diagnostic-ids c2-reader-diagnostic-ids
   :standard-reader-policy standard-reader-policy
   :c2-syntax-seed-stream c2-syntax-seed-stream
   :c2-deferred-semantic-literals c2-deferred-semantic-literals
   :c2-top-level-products c2-top-level-products
   :c2-reader-capability-proof c2-reader-capability-proof
   :c2-reader-overrides-from-forms c2-reader-overrides-from-forms
   :c2-reader-extension-invocations c2-reader-extension-invocations})
