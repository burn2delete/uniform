
(def canonical-source-extensions
  source-unit/canonical-source-extensions)

(defn uniform-source-extension
  [path]
  (source-unit/uniform-source-extension path))

(defn uniform-source?
  [path]
  (source-unit/uniform-source? path))

(defn uniform-source-kind
  [path]
  (source-unit/uniform-source-kind path))

(defn diagnostic
  [id message data]
  (diagnostics/diagnostic id message data))

(defn fail!
  [id message data]
  (throw (diagnostic id message data)))

(defn line-terminator-char?
  [ch]
  (source-span/line-terminator-char? ch))

;; The ordered seed reader asks for two locations per token. Avoid copying
;; and re-encoding the whole prefix for every edge in ASCII bootstrap units.
;; This index contains no parsed forms, never survives a single read, and
;; is consulted only for the exact source and line vector that issued it.
(def ^:dynamic ^:private *ordered-ascii-locations* nil)
(def ^:private standard-line-starts source-span/line-start-indices)

(defn line-start-indices
  [source-text]
  (let [starts (source-span/line-start-indices source-text)
        index *ordered-ascii-locations*]
    (when (and index (identical? source-text (:text index))
               (identical? standard-line-starts source-span/line-start-indices))
      (vreset! (:lines index) [starts (int-array starts)]))
    starts))

(defn char-index-at
  [line-starts line column]
  (source-span/char-index-at line-starts line column))

(defn utf8-byte-count
  [text]
  (source-span/utf8-byte-count text))

(def ^:private standard-byte-count utf8-byte-count)
(def ^:private standard-span-byte-count source-span/utf8-byte-count)
(def ^:private standard-indexed-location source-span/indexed-source-location)

(defn- ordered-ascii-index [text]
  (when (and (string? text) (not (re-find #"[^\x00-\x7f]" text)))
    {:text text :lines (volatile! nil)}))

(defn source-location
  [source-text line-starts line column]
  (source-span/source-location source-text line-starts line column))

(defn source-span
  ([source form-index]
   (source-span/source-span source form-index))
  ([source-path source-text line-starts form-index start-line start-column end-line end-column]
   (source-span/source-span source-path source-text line-starts form-index
                            start-line start-column end-line end-column)))

(defn form-kind
  [form]
  (reader-primitives/form-kind form))

(defn safe-excerpt
  [source-text span]
  (reader-primitives/safe-excerpt source-text span))

(defn abbreviation-kind
  [excerpt]
  (reader-primitives/abbreviation-kind excerpt))

(defn source-metadata
  [form]
  (reader-primitives/source-metadata form))

(defn skip-line-comment!
  [^LineNumberingPushbackReader rdr]
  (reader-cursor/skip-line-comment! rdr))

(defn skip-ignored!
  [^LineNumberingPushbackReader rdr]
  (reader-cursor/skip-ignored! rdr))

(defn classify-reader-diagnostic
  [source-text ex]
  (reader-diagnostic-policy/classify-reader-diagnostic source-text ex))

(defn read-source-form-records-host-oracle
  [source-path source-text]
  (reader-host-oracle/read-source-form-records-host-oracle
   source-path source-text
   {:line-start-indices line-start-indices
    :skip-ignored! skip-ignored!
    :source-span source-span
    :safe-excerpt safe-excerpt
    :abbreviation-kind abbreviation-kind
    :source-metadata source-metadata
    :form-kind form-kind
    :classify-reader-diagnostic classify-reader-diagnostic
    :fail! fail!}))

(def ^:dynamic *authenticated-source-form-records* nil)

;; H6 validates a fresh native DATA carrier from an already checked origin.
;; Its literal emitter descriptor never supplies an expression schedule. Keep
;; this exact host-reader contract out of ordinary invocation products.
(def ^:dynamic ^:private *h6-seed-data-input* nil)

;; Keep the seed dependency at this compatibility seam, before the first
;; ordered reader use. The stage never loads the orchestrator.
(clojure.core/require 'uniform.reader
                      '[uniform.reader.conditionals :as reader-conditionals])

(declare c2-reader-products-clojure-oracle
         p15-s23-confirm-reader-build!
         reader-project-context-for-source
         standard-reader-options)

(defn- bootstrap-read-source-form-records
  [source-path source-text]
  (let [authenticated *authenticated-source-form-records*
        same-source?
        (and (map? authenticated)
             (string? (:source-path authenticated))
             (= source-text (:source-text authenticated))
             (try
               (= (.getCanonicalPath (java.io.File. source-path))
                  (.getCanonicalPath
                   (java.io.File. (:source-path authenticated))))
               (catch Exception _ false)))]
    (cond
      same-source? (:records authenticated)
      :else
      (let [products
            (uniform.reader/with-stage0-host-numeric-literals
             (fn []
               (try
                 (binding [*ordered-ascii-locations* (ordered-ascii-index source-text)]
                   (c2-reader-products-clojure-oracle
                    source-path source-text standard-reader-options
                    (reader-project-context-for-source source-path)))
                 (catch clojure.lang.ExceptionInfo error
                   (let [owner-id
                         (case (:id (ex-data error))
                           ("STAGE1READER001" "STAGE1READER002") "L1-DELIMITER"
                           "STAGE1READER003" "L1-STRING"
                           "STAGE1READER005" "L1-MAP-ARITY"
                           "STAGE1READER007" "L1-NUMERIC"
                           nil)]
                     (if owner-id
                       (throw (ex-info (.getMessage error)
                                       (assoc (ex-data error) :id owner-id)
                                       error))
                       (throw error)))))))
            nodes (into {} (map (juxt :form-id identity)
                                (:form-tree products)))]
        (mapv
         (fn [record]
           (let [node (get nodes (:form-id record))
                 form (uniform.reader/rehydrate-ordered-form-tree nodes (:form-id record))
                 generated-origin
                 (mapv (fn [origin]
                         {:from (dissoc (:from origin) :file)
                          :reader-abbreviation (:reason origin)
                          :expanded-form (:value node)})
                       (:generated-origin node))]
             (assoc record
                    :form form
                    :kind (:kind node)
                    :raw (:raw node)
                    :metadata (or (:metadata node) {})
                    :reader-origin
                    {:kind :source
                     :raw-form-kind (:kind node)
                     :raw-excerpt (:raw node)
                     :abbreviation (:abbrev node)}
                    :generated-origin generated-origin
                    :ordered-occurrences
                    (uniform.reader/ordered-occurrences form))))
         (:parsed-records products))))))

#_{:clj-kondo/ignore [:unused-private-var]}
(def ^:private bootstrap-default-read-source-form-records
  bootstrap-read-source-form-records)

(defn read-source-form-records
  [source-path source-text]
  (if (and *h6-seed-data-input*
           (identical? (first *h6-seed-data-input*) source-path)
           (identical? (second *h6-seed-data-input*) source-text))
    (read-source-form-records-host-oracle source-path source-text)
    (source-input/records
     bootstrap-read-source-form-records
     source-path
     source-text
     ;; This invocation-local cache has only a path and source preimage.
     ;; A selected record also depends on the destination. The persistent
     ;; SH-03 cache retains reusable raw occurrences for every destination.
     (and (not (map? *authenticated-source-form-records*))
          (not (and (string? source-text) (.contains ^String source-text "#?")))))))

(defn read-forms
  "Read source into Lisp forms with C2 occurrence records and the stage 0
  numeric policy, or use the invocation's authenticated source records."
  [source-path source-text]
  (mapv :form (read-source-form-records source-path source-text)))

(defn ns-form?
  [form]
  (reader-namespace/ns-form? form))

(def allowed-ns-clauses
  reader-namespace/allowed-ns-clauses)

(defn fail-ns-shape!
  [source-path clause remediation]
  (reader-namespace/fail-ns-shape!
   source-path clause remediation
   {:source-span source-span
    :fail! fail!}))

(defn validate-ns-syntax!
  [source-path forms]
  (reader-namespace/validate-ns-syntax!
   source-path forms
   {:ns-form? ns-form?
    :allowed-ns-clause? #(contains? allowed-ns-clauses %)
    :fail-ns-shape! fail-ns-shape!}))

(defn reader-module-context
  [forms]
  (reader-namespace/reader-module-context
   forms
   {:ns-form? ns-form?
    :form-kind form-kind}))

(defn syntax-object-stream
  ([source-path form-records]
   (syntax-object-stream source-path form-records nil))
  ([source-path form-records module-context]
   (syntax-object-stream/syntax-object-stream
    source-path form-records module-context)))

(declare l1-source-unit-artifacts
         reader-project-context-for-source
         standard-reader-options)

(defn read-source-artifact
  ([source-path source-text]
   (read-source-artifact source-path source-text
                         (reader-project-context-for-source source-path)))
  ([source-path source-text project-context]
   (uniform.reader/read-source-artifact
    source-path source-text project-context
    {:read-source-form-records read-source-form-records
     :validate-ns-syntax! validate-ns-syntax!
     :reader-module-context reader-module-context
     :syntax-object-stream syntax-object-stream
     :l1-source-unit-artifacts l1-source-unit-artifacts
     :standard-reader-options standard-reader-options
     :uniform-source-extension uniform-source-extension
     :uniform-source-kind uniform-source-kind
     :utf8-byte-count utf8-byte-count})))

(def effect-capability
  {:io/write :io/stdout
   :network/listen :network/listener})
