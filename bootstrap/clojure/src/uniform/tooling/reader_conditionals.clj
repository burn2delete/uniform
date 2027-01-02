(ns uniform.tooling.reader-conditionals
  "Source-preserving tooling views for Uniform reader conditionals.

  The reader remains the authority for syntax, target selection and diagnostics.
  This namespace only presents the retained source and reader products to
  formatters, editors, inspectors and interactive callers."
  (:require [clojure.string :as str]
            [uniform.digest :as digest]
            [uniform.module-analysis.definitions :as definitions]
            [uniform.reader.conditionals :as reader-conditionals]
            [uniform.reader.grammar :as grammar]
            [uniform.source-unit :as source-unit])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files Path Paths]))

(def ^:private delimiter-pairs
  {\( \) \[ \] \{ \}})

(def ^:private closing-delimiters #{\) \] \}})

(defn- source-string [source-path]
  (Files/readString (if (instance? Path source-path)
                      source-path
                      (Paths/get (str source-path) (make-array String 0)))
                    StandardCharsets/UTF_8))

(defn- ensure-uniform-source-path! [source-path]
  (when-not (source-unit/uniform-source? source-path)
    (throw (ex-info "Reader tooling accepts Uniform .uform source files."
                    {:id "RC-TOOLING-PATH"
                     :source-path (str source-path)})))
  source-path)

(defn- reader-view! [source-path source-text]
  ((requiring-resolve 'uniform.reader.conditionals/read-views!)
   (str source-path) source-text))

(defn- selected-reader-view! [source-path source-text]
  ;; The current stage0 oracle routes its C2 product through selection under
  ;; the ambient destination. Reusing that artifact avoids selecting twice.
  (reader-view! source-path source-text))

(defn- form-tree [product]
  (cond
    (vector? product) product
    (map? product) (or (:form-tree product)
                       (get-in product [:selected-products :form-tree])
                       (get-in product [:full-c2-artifact :form-tree])
                       [])
    :else []))

(defn- raw-product [product]
  (or (:unselected-products product)
      (:raw-products product)
      (:full-c2-artifact product)
      product))

(defn- form-index [product]
  (into {} (map (juxt :form-id identity) (form-tree product))))

(defn- scalar-index->char-index [^String source scalar-index]
  (let [scalar-index (max 0 (long scalar-index))
        scalar-count (.codePointCount source 0 (.length source))]
    (.offsetByCodePoints source 0 (int (min scalar-index scalar-count)))))

(defn- byte-index->char-index [^String source byte-index]
  (let [wanted (max 0 (long byte-index))]
    (loop [char-index 0 byte-index 0]
      (if (or (>= char-index (.length source)) (>= byte-index wanted))
        char-index
        (let [code-point (.codePointAt source char-index)
              char-width (Character/charCount code-point)
              bytes (alength (.getBytes (String. (Character/toChars code-point))
                                         StandardCharsets/UTF_8))]
          (recur (+ char-index char-width) (+ byte-index bytes)))))))

(defn- span-char-range [^String source span]
  (let [direct-start (or (:char-start span) (get-in span [:start :char]))
        direct-end (or (:char-end span) (get-in span [:end :char]))
        scalar-start (or (:scalar-start span) (get-in span [:start :scalar]))
        scalar-end (or (:scalar-end span) (get-in span [:end :scalar]))
        byte-start (:byte-start span)
        byte-end (:byte-end span)
        start (cond
                (integer? direct-start) direct-start
                (integer? scalar-start) (scalar-index->char-index source scalar-start)
                (integer? byte-start) (byte-index->char-index source byte-start)
                :else nil)
        end (cond
              (integer? direct-end) direct-end
              (integer? scalar-end) (scalar-index->char-index source scalar-end)
              (integer? byte-end) (byte-index->char-index source byte-end)
              :else nil)]
    (when (and (integer? start) (integer? end) (<= 0 start end (.length source)))
      [start end])))

(defn- inspection-status [products]
  (cond
    (= :rejected (:status products)) :rejected
    (= :unresolved (:status products)) :unresolved
    (and (nil? (:reader-selection products))
         (some #(contains? #{:reader-conditional :reader-splice} (:kind %))
               (form-tree (raw-product products)))) :unresolved
    :else :accepted))

(defn- branch-ranges [source product]
  (let [raw (raw-product product)
        index (form-index raw)
        resolved? (= :accepted (inspection-status product))
        receipt (:reader-selection product)
        decisions (into {} (map (juxt :form-id identity) (:decisions receipt)))
        ranges (transient [])
        selector-ranges (transient [])]
    (doseq [form (form-tree raw)
            :when (contains? #{:reader-conditional :reader-splice} (:kind form))]
      (let [arg-list (get index (first (:children form)))
            child-ids (:children arg-list)
            decision (get decisions (:form-id form))
            selected-id (:branch-id decision)
            selected-ids (set (concat [selected-id] (:inserted decision)))]
        (doseq [[branch-index [selector-id payload-id]]
                (map-indexed vector (partition 2 child-ids))]
          (when-let [selector (get index selector-id)]
            (when-let [span (span-char-range source (:span selector))]
              (conj! selector-ranges (assoc (zipmap [:start :end] span)
                                            :form-id selector-id
                                            :conditional-form-id (:form-id form)
                                            :branch-index branch-index))))
          (when-let [payload (get index payload-id)]
            (when-let [span (span-char-range source (:span payload))]
              (conj! ranges {:start (first span) :end (second span)
                             :form-id payload-id
                             :conditional-form-id (:form-id form)
                             :selector-form-id selector-id
                             :branch-index branch-index
                             :selector (get-in index [selector-id :value])
                             :state (cond
                                      (not resolved?) :unresolved
                                      (contains? selected-ids payload-id) :active
                                      :else :inactive)}))))))
    {:resolved? resolved?
     :branches (persistent! ranges)
     :selectors (persistent! selector-ranges)}))

(defn- token-state [offset branches selectors]
  (if (some (fn [{:keys [start end state]}]
              (and (<= start offset) (< offset end) (= state :inactive)))
            branches)
    :inactive
    (if (some (fn [{:keys [start end]}] (and (<= start offset) (< offset end)))
              selectors)
      :selector
      :active)))

(defn- token-type [^String token]
  (cond
    (or (= token "#?") (= token "#?@"))
    (if (= token "#?@") :reader-splice :reader-conditional)
    (str/starts-with? token ":") :keyword
    (or (= token "nil") (= token "true") (= token "false")) :keyword
    (re-matches #"[+-]?(?:[0-9]+(?:\.[0-9]+)?|[0-9]+/[0-9]+)" token) :number
    :else :variable))

(defn- delimiter? [ch]
  (or (Character/isWhitespace ^char ch)
      (contains? #{\( \) \[ \] \{ \} \" \; \' \^} ch)))

(defn- locate-position
  "Index UTF-16 line starts once for the whole inspection. Treat CRLF as a
   single break, even if an editor supplies an offset inside it."
  [^String source]
  (let [matcher (re-matcher #"\r\n?|\n" source)
        starts (loop [offsets [0]]
                 (if (.find matcher)
                   (recur (conj offsets (long (.end matcher))))
                   offsets))]
    (fn [offset]
      (let [offset (long (if (and (< 0 offset (.length source))
                                  (= \return (.charAt source (dec offset)))
                                  (= \newline (.charAt source offset)))
                           (dec offset)
                           offset))
            index (java.util.Collections/binarySearch starts offset)
            line (if (neg? index) (- -2 index) index)]
        {:line line :character (- offset (nth starts line))}))))

(defn- editor-diagnostic [^String source diagnostic]
  (let [position (locate-position source)
        span (or (:source-span diagnostic) (:span diagnostic))
        range (when-let [[start end] (and span (span-char-range source span))]
                {:start (position start)
                 :end (position end)})]
    {:range (or range {:start {:line 0 :character 0}
                       :end {:line 0 :character 0}})
     :severity 1
     :source "uniform"
     :code (or (:id diagnostic) "RC-TOOLING-READ")
     :message (or (:message diagnostic) "Reader rejected this source.")
     :data diagnostic}))

(defn- scan-token-ranges [^String source]
  (let [length (.length source)]
    (loop [idx 0 tokens []]
      (if (>= idx length)
        tokens
        (let [ch (.charAt source idx)]
          (cond
            (Character/isWhitespace ^char ch)
            (recur (inc idx) tokens)

            (= ch \;)
            (let [end (loop [i idx]
                        (if (or (>= i length)
                                (contains? #{\return \newline} (.charAt source i)))
                          i (recur (inc i))))]
              (recur end (conj tokens {:start idx :end end :type :comment})))

            (= ch \" )
            (let [end (loop [i (inc idx) escaped? false]
                        (if (>= i length)
                          length
                          (let [c (.charAt source i)]
                            (cond
                              escaped? (recur (inc i) false)
                              (= c \\) (recur (inc i) true)
                              (= c \" ) (inc i)
                              :else (recur (inc i) false)))))]
              (recur end (conj tokens {:start idx :end end :type :string})))

            (= ch \\)
            (let [end (if (>= (inc idx) length)
                        length
                        (let [next-char (.charAt source (inc idx))]
                          (if (delimiter? next-char)
                            (+ idx 2)
                            (loop [i (+ idx 2)]
                              (if (or (>= i length) (delimiter? (.charAt source i)))
                                i (recur (inc i)))))))]
              (recur end (conj tokens {:start idx :end end :type :character})))

            (and (= ch \#) (< (inc idx) length) (= \? (.charAt source (inc idx))))
            (let [splice? (and (< (+ idx 2) length) (= \@ (.charAt source (+ idx 2))))
                  end (+ idx (if splice? 3 2))]
              (recur end (conj tokens {:start idx :end end
                                       :type (if splice? :reader-splice
                                                 :reader-conditional)})))

            (contains? #{\' \^} ch)
            (recur (inc idx) (conj tokens {:start idx :end (inc idx) :type :operator}))

            (and (= ch \#) (< (inc idx) length) (= \{ (.charAt source (inc idx))))
            (recur (+ idx 2) (conj tokens {:start idx :end (+ idx 2) :type :operator}))

            (contains? #{\( \) \[ \] \{ \}} ch)
            (recur (inc idx) (conj tokens {:start idx :end (inc idx) :type :operator}))

            :else
            (let [end (loop [i (inc idx)]
                        (if (or (>= i length) (delimiter? (.charAt source i)))
                          i (recur (inc i))))
                  text (subs source idx end)]
              (recur end (conj tokens {:start idx :end end :type (token-type text)})))))))))

(defn semantic-tokens
  "Return editor semantic tokens over every source branch.

  Each token includes its original source range and one of :reader-active,
  :reader-inactive, :reader-unresolved or :conditional-selector. Positions use LSP UTF-16
  line/character coordinates."
  [source-text products]
  (let [{:keys [branches selectors resolved?]} (branch-ranges source-text products)
        position-at (locate-position source-text)]
    (mapv (fn [{:keys [start end type]}]
            (let [state (token-state start branches selectors)
                  position (position-at start)
                  token (subs source-text start end)]
              {:line (:line position)
               :character (:character position)
               :length (- end start)
               :type type
               :modifiers (case state
                            :inactive [:reader-inactive]
                            :selector [:conditional-selector]
                            (if resolved? [:reader-active] [:reader-unresolved]))
               :text token
               :source-range {:start start :end end}}))
          (scan-token-ranges source-text))))

(defn- selected-form-values [product]
  (or (:parsed-values product)
      (:parsed-semantic-values product)
      (get-in product [:selected-products :parsed-values])
      (mapv :form (or (:parsed-records product)
                      (get-in product [:selected-products :parsed-records])))))

(defn- selected-module-summary [product]
  (let [forms (selected-form-values product)
        ns-form (when (and (seq? (first forms)) (= 'ns (ffirst forms)))
                  (first forms))
        clauses (if (and (seq? ns-form) (= 'ns (first ns-form)))
                  (filter seq? (drop 2 ns-form))
                  [])
        clause-items (fn [key]
                       (vec (mapcat rest (filter #(= key (first %)) clauses))))
        requires (clause-items :requires)
        imports (clause-items :imports)
        exports (clause-items :exports)]
    {:namespace (second ns-form)
     :doc (first (clause-items :doc))
     :profile (first (clause-items :profile))
     :requires requires
     :imports imports
     :exports (or (first exports) [])
     :repl-forms (if ns-form (vec (rest forms)) forms)}))

;; Source notes are inputs to T7. Only the compiler can supply checked types,
;; effects or capability evidence. Never walk the unselected tree for docs.
(defn- documentation-input [source-text selected summary receipt]
  (let [exports (set (:exports summary))]
    {:source-hash (str "sha256:" (digest/sha256-hex source-text))
     :target-descriptor (:descriptor receipt)
     :module (:namespace summary)
     :profile (:profile summary)
     :doc (:doc summary)
     :definitions
     (into []
           (keep (fn [{:keys [form-id span form] :as record}]
                   (when-let [{:keys [name] :as definition}
                              (definitions/top-level-definition record)]
                     (when (and (symbol? name) (contains? exports name))
                       (let [doc (or (:doc (meta name)) (:doc (meta form)))]
                         (cond-> (assoc definition :form-id form-id :source-span span)
                           (string? doc) (assoc :doc doc)))))))
           (:parsed-records selected))}))

(defn- lint-input [source-path selected descriptor diagnostics]
  ;; A semantic lint may consume selected roots only. Reader refusals
  ;; remain available as structural diagnostics at original coordinates.
  {:target-descriptor descriptor
   :semantic-roots (or (:root-form-ids selected) (:top-level-form-ids selected)
                       (mapv :form-id (:parsed-records selected)))
   :diagnostics (mapv (fn [d]
                        {:id (:id d)
                         :severity (or (:severity d) :error)
                         :message (:message d)
                         :source-span (or (:source-span d) (:span d)
                                          {:source (str source-path)})})
                      diagnostics)})

(defn- scoped-request-descriptor [source-path]
  ;; A destination belongs in inspection only while the same source request
  ;; is active. Never consult destination-for here: its receipt fallback can
  ;; describe a prior read of this path rather than this inspection snapshot.
  (let [source-path (str source-path)]
    (when (and (not (str/blank? source-path))
               (reader-conditionals/current-request? source-path))
      (reader-conditionals/destination))))

(defn inspect-view
  "Project a reader view into source, editor, lint, dependency, docs and REPL views."
  [source-path source-text products]
  (let [raw (raw-product products)
        status (inspection-status products)
        resolved? (= :accepted status)
        products (if resolved?
                   products
                   (assoc (select-keys products [:diagnostics :reader-diagnostics :descriptor])
                          :status status :unselected-products raw))
        selected (when resolved?
                   (or (:selected-products products)
                       (when (:form-tree products) products)
                       raw))
        receipt (:reader-selection products)
        summary (selected-module-summary selected)
        import-export-table (or (:import-export-table products)
                                (:import-export-table selected)
                                (:import-export-table (:module products))
                                (:import-export-table (:module selected)))
        dependency-graph (or (:dependency-graph products)
                             (:module-dependency-graph products)
                             (:dependency-graph selected)
                             (:module-dependency-graph selected))
        module-summary (or (:module products) (:module selected))
        requires (or (:requires import-export-table) (:requires summary))
        imports (or (:imports import-export-table) (:imports summary))
        exports (or (:exports import-export-table) (:exports summary))
        {:keys [branches selectors]} (branch-ranges source-text products)
        selected-ids (set (:selected-occurrences receipt))
        all-ids (mapv :form-id (form-tree raw))
        active-ids (cond
                     (not resolved?) []
                     receipt (vec (filter selected-ids all-ids))
                     :else all-ids)
        inactive-ids (if receipt
                       (vec (remove selected-ids all-ids))
                       [])
        tokens (semantic-tokens source-text (assoc products :unselected-products raw))
        diagnostics (vec (or (:diagnostics products)
                             (:reader-diagnostics products) []))
        diagnostic-descriptor (some #(or (get-in % [:facts :descriptor])
                                         (get-in % [:data :facts :descriptor]))
                                    diagnostics)
        described-descriptor (or (:descriptor receipt) (:descriptor products)
                                 (:descriptor selected) diagnostic-descriptor
                                 (:descriptor raw))
        ambient-descriptor (when (and (nil? receipt)
                                      (nil? (:selected-products products))
                                      (nil? described-descriptor))
                             (scoped-request-descriptor source-path))
        descriptor (or described-descriptor ambient-descriptor)]
    {:status status
     :source-path (str source-path)
     :source-text source-text
     :target-descriptor descriptor
     :lint-input (lint-input source-path selected descriptor diagnostics)
     :reader-selection receipt
     :all-form-tree (form-tree raw)
     :selected-form-tree (form-tree selected)
     :active-form-ids active-ids
     :inactive-form-ids inactive-ids
     :conditional-branches branches
     :conditional-selectors selectors
     :semantic-tokens tokens
     :selected-dependencies {:requires requires
                             :imports imports
                             :graph dependency-graph}
     :import-export-table import-export-table
     :dependency-graph dependency-graph
     :module module-summary
     :exports (or exports [])
     :namespace (or (:namespace module-summary) (:namespace summary)
                    (:module module-summary))
     :documentation-input (when (and (symbol? (:namespace summary))
                                     resolved?
                                     (empty? diagnostics))
                            (documentation-input source-text selected summary receipt))
     :repl-forms (:repl-forms summary)
     :diagnostics diagnostics
     :editor-data {:semantic-tokens tokens
                   :diagnostics (mapv #(editor-diagnostic source-text %) diagnostics)}}))

(defn- inspect-file*
  [source-path]
  (try
    (ensure-uniform-source-path! source-path)
    (let [source-text (source-string source-path)]
      (try
        (inspect-view source-path source-text
                      (selected-reader-view! source-path source-text))
        (catch clojure.lang.ExceptionInfo error
          (let [data (ex-data error)
                diagnostics [(assoc data
                                    :id (or (:id data) "RC-TOOLING-READ")
                                    :message (ex-message error))]
                ;; A syntactically readable source can still fail selection.
                ;; Keep its raw branches, without selecting a fallback.
                raw (try (reader-conditionals/read-lossless-views! source-path source-text)
                         (catch clojure.lang.ExceptionInfo _ nil))]
            (inspect-view source-path source-text
                          {:status :rejected :unselected-products raw
                           :descriptor (or (:descriptor data) (:target-descriptor data)
                                           (get-in data [:facts :descriptor]))
                           :diagnostics diagnostics})))))
    (catch clojure.lang.ExceptionInfo error
      (let [diagnostic (assoc (ex-data error)
                              :id (or (:id (ex-data error)) "RC-TOOLING-PATH")
                              :message (ex-message error))]
        {:status :rejected
         :source-path (str source-path)
         :source-text nil
         :semantic-tokens []
         :diagnostics [diagnostic]
         :lint-input (lint-input source-path nil nil [diagnostic])
         :editor-data {:semantic-tokens []
                       :diagnostics [(editor-diagnostic "" diagnostic)]}}))
    (catch Exception error
      (let [diagnostic {:id "RC-TOOLING-IO"
                        :source-path (str source-path)
                        :message (.getMessage error)}]
        {:status :rejected
         :source-path (str source-path)
         :source-text nil
         :semantic-tokens []
         :diagnostics [diagnostic]
         :lint-input (lint-input source-path nil nil [diagnostic])
         :editor-data {:semantic-tokens []
                       :diagnostics [(editor-diagnostic "" diagnostic)]}}))))

(defn inspect-file!
  "Read and inspect a file using the ambient destination descriptor."
  [source-path]
  (grammar/with-scope #(inspect-file* source-path)))

(defn- expected-indent [stack first-significant]
  (if (and (seq stack) (contains? closing-delimiters first-significant)
           (= first-significant (:close (peek stack))))
    (:column (peek stack))
    (if (seq stack) (+ 2 (:column (peek stack))) 0)))

(defn- line-indent [^String line]
  (loop [idx 0]
    (if (and (< idx (.length line))
             (contains? #{\space \tab} (.charAt line idx)))
      (recur (inc idx))
      idx)))

(defn- scan-line [^String line stack string? escaped?]
  (let [length (.length line)]
    (loop [idx 0 stack stack in-string? string? escaped? escaped?]
      (if (>= idx length)
        {:stack stack :string? in-string? :escaped? escaped?}
        (let [ch (.charAt line idx)]
          (cond
            in-string?
            (cond
              escaped? (recur (inc idx) stack true false)
              (= ch \\) (recur (inc idx) stack true true)
              (= ch \" ) (recur (inc idx) stack false false)
              :else (recur (inc idx) stack true false))

            (= ch \;)
            {:stack stack :string? false :escaped? false}

            (= ch \" )
            (recur (inc idx) stack true false)

            (= ch \\)
            (recur (min length (+ idx 2)) stack false false)

            (contains? delimiter-pairs ch)
            (recur (inc idx)
                   (conj stack {:open ch :close (get delimiter-pairs ch)
                                :column idx})
                   false false)

            (and (contains? closing-delimiters ch) (seq stack)
                 (= ch (:close (peek stack))))
            (recur (inc idx) (pop stack) false false)

            :else (recur (inc idx) stack false false)))))))

(defn format-source
  "Format leading indentation while preserving every source token, comment,
  newline, branch and string byte sequence."
  [source-text]
  (let [^String source-text source-text
        length (.length source-text)]
    (loop [line-start 0
           stack []
           in-string? false
           escaped? false
           out (StringBuilder.)]
      (if (> line-start length)
        (.toString out)
        (let [line-end (loop [idx line-start]
                         (if (or (>= idx length)
                                 (contains? #{\return \newline} (.charAt source-text idx)))
                           idx (recur (inc idx))))
              newline-end (cond
                            (and (< line-end length)
                                 (= \return (.charAt source-text line-end))
                                 (< (inc line-end) length)
                                 (= \newline (.charAt source-text (inc line-end))))
                            (+ line-end 2)
                            (< line-end length) (inc line-end)
                            :else line-end)
              line (subs source-text line-start line-end)
              first-index (line-indent line)
              first-significant (when (< first-index (.length line))
                                  (.charAt line first-index))
              preserve-line? (or in-string? (= first-index (.length line)))
              indent (if preserve-line? first-index
                         (expected-indent stack first-significant))
              rendered (if preserve-line?
                         line
                         (str (apply str (repeat indent \space))
                              (subs line first-index)))
              scan (scan-line rendered stack in-string? escaped?)]
          (.append out rendered)
          (when (< line-end newline-end)
            (.append out (subs source-text line-end newline-end)))
          (if (= newline-end length)
            (.toString out)
            (recur newline-end (:stack scan) (:string? scan)
                   (:escaped? scan) out)))))))

(defn- form-snapshot [product]
  (let [index (form-index product)
        roots (or (:root-form-ids product) (:top-level-form-ids product))]
    (letfn [(snapshot [form-id]
              (when-let [form (get index form-id)]
                (cond-> (select-keys form [:kind :value :abbrev :metadata :tag
                                           :semantic-validation])
                  (seq (:children form))
                  (assoc :children (mapv snapshot (:children form))))))]
      (mapv snapshot roots))))

(defn- lexical-snapshot [source-text]
  (mapv (fn [{:keys [start end type]}]
          [type (subs source-text start end)])
        (scan-token-ranges source-text)))

(defn- format-file*
  [source-path]
  (ensure-uniform-source-path! source-path)
  (let [source-text (source-string source-path)
        before (reader-conditionals/read-lossless-views! source-path source-text)
        formatted (format-source source-text)
        after (reader-conditionals/read-lossless-views! source-path formatted)]
    (when-not (and (= (form-snapshot (raw-product before))
                      (form-snapshot (raw-product after)))
                   (= (lexical-snapshot source-text) (lexical-snapshot formatted)))
      (throw (ex-info "Formatting changed the reader output or source tokens."
                      {:id "RC-TOOLING-ROUNDTRIP"
                       :source-span {:source (str source-path)}})))
    formatted))

(defn format-file
  "Return formatted source text for a file; the file itself is never rewritten."
  [source-path]
  (grammar/with-scope #(format-file* source-path)))
