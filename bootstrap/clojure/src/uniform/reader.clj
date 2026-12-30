(ns uniform.reader
  "Native source intake, strict UTF-8 decoding and stage0 reader artifact assembly.

  This namespace owns native intake through an explicit byte owner, strict decoding, source-path
  diagnostic data, existing artifact envelopes and hosted literal/token/form construction.
  Admission, canonical parsing, syntax, source identity and diagnostic publication remain
  with their supplied owners. Operations are trusted seed dependencies, not evidence of
  canonical reader authentication or self-hosting.")

(def ^:private namespace-contract
  {:namespace 'uniform.reader
   :governing-contracts [:D1 :D2 :D3 :D8 :D9 :L1 :C1 :C2 :C3 :C15 :BOOT1 :BOOT8 :TEST2]
   :contract-boundary :native-reader-intake-literals-tokenization-forms-products-report-validation-and-document-projection
   :owner-call-resolution :per-call-var-root-before-arguments
   :public-api
   {'parse-compatibility-records
    {:arglists '([source-path source-text table operations])
     :contract-boundary :historical-p15-table-driven-parsing
     :returns :historical-p15-form-records :admission :none
     :authenticates-inputs? false :opens-source? false :callback-type-checks? false
     :operation-inputs [:line-starts-var :line-terminator-var :fail-var :span-var :starts-with-var :form-kind-var]
     :test-owner 'uniform.reader.legacy-parser-test}
    'classify-compatibility-token
    {:arglists '([starts-with-var token]) :returns :native-literal-kind
     :admission :none :authenticates-inputs? false :opens-source? false
     :operation-inputs [:starts-with-var] :callback-type-checks? false
     :test-owner 'uniform.reader.literals-test}
    'reject-compatibility-numeric!
    {:arglists '([fail-var source-path raw span token-id cause])
     :returns :original-numeric-owner-refusal :admission :none :authenticates-inputs? false :opens-source? false
     :operation-inputs [:fail-var] :callback-type-checks? false
     :test-owner 'uniform.reader.literals-test}
    'decode-compatibility-atom
    {:arglists '([operations source-path kind raw span token-id])
     :returns :native-literal-value-or-deferred-ratio :admission :none :authenticates-inputs? false :opens-source? false
     :operation-inputs [:starts-with-var :split-var :malformed-numeric-var]
     :callback-type-checks? false :test-owner 'uniform.reader.literals-test}
    'decode-compatibility-string
    {:arglists '([read-string-var fail-var source-path raw span token-id])
     :returns :native-seed-read-value-or-owner-refusal :admission :none :authenticates-inputs? false :opens-source? false
     :operation-inputs [:read-string-var :fail-var] :read-eval false
     :callback-type-checks? false :test-owner 'uniform.reader.literals-test}
    'decode-compatibility-character
    {:arglists '([read-string-var fail-var source-path raw span token-id])
     :returns :native-character-or-owner-refusal :admission :none :authenticates-inputs? false :opens-source? false
     :operation-inputs [:read-string-var :fail-var] :read-eval false :requires-character-result true
     :callback-type-checks? false :test-owner 'uniform.reader.literals-test}
    'build-compatibility-forms
    {:arglists '([source-path source-text table token-stream operations])
     :contract-boundary :hosted-native-token-stream-form-construction
     :returns :hosted-reader-form-products
     :admission :none :authenticates-inputs? false :opens-source? false
     :native-join-checks-authenticate? false :callback-type-checks? false
     :private-context-operation-key :reader-operations
     :operation-inputs [:digest-var :pipeline-fail-var :line-starts-var :token-index-var
                        :span-var :canonical-hash-var :decode-atom-var :fail-var
                        :read-tagged-var :form-kind-var]
     :metadata-target-class 'clojure.lang.IObj :test-owner 'uniform.reader.forms-test}
    'ordered-occurrences
    {:arglists '([form]) :returns :ordered-source-occurrences-or-nil
     :contract-boundary :lossless-order-sidecar-for-reader-compatibility-values
     :admission :none :authenticates-inputs? false :opens-source? false
     :returns-duplicates? true :field-order :source-occurrence-order
     :test-owner 'uniform.reader.forms-test}
    'strip-reader-internal-metadata
    {:arglists '([value]) :returns :value-with-reader-internal-metadata-removed
     :contract-boundary :post-syntax-use-authenticated-carrier-cleanup
     :removed-metadata-keys [:uniform.reader/form-id
                             :uniform.reader/ordered-occurrences]
     :preserves-ordinary-metadata? true
     :admission :none :authenticates-inputs? false :opens-source? false
     :test-owner 'uniform.reader.forms-test}
    'project-selected-node
    {:arglists '([node children nodes]) :returns :node-with-selected-children
     :contract-boundary :rebuild-value-and-occurrence-edges-after-r2-selection
     :admission :none :authenticates-inputs? false :opens-source? false
     :selects-branches? false :field-order :source-occurrence-order
     :test-owner 'uniform.reader.conditionals-test}
    'rehydrate-ordered-form-tree
    {:arglists '([form-tree form-id]) :returns :occurrence-complete-host-form
     :contract-boundary :stage0-only-rehydration-from-flat-c2-form-tree
     :admission :none :authenticates-inputs? false :opens-source? false
     :test-owner 'uniform.reader.forms-test}
    'with-stage0-host-numeric-literals
    {:arglists '([thunk]) :returns :thunk-result
     :contract-boundary :stage0-scoped-host-numeric-literal-compatibility
     :admission :none :authenticates-inputs? false :opens-source? false
     :test-owner 'uniform.reader.forms-test}
    'tokenize-compatibility-source
    {:arglists '([source-path source-text table reader-options operations])
     :contract-boundary :hosted-compatibility-source-tokenization
     :returns :uniform/stage1-reader-token-stream
     :admission :none :authenticates-inputs? false :opens-source? false
     :operation-inputs [:line-starts-var :digest-var :line-terminator-var :span-var
                        :fail-var :decode-string-var :token-kind-var :decode-atom-var
                        :decode-character-var]
     :callback-type-checks? false :test-owner 'uniform.reader.tokenizer-test}
    'native-document-projection
    {:arglists '([source-path source-text project-context reader-options views operations])
     :returns :uniform/native-c2-document-projection
     :admission :none :authenticates-inputs? false
     :captured-view-fields [:overrides :products :module-context :source-unit
                            :lexical-token-stream? :nested-form-tree? :token-stream :form-tree
                            :top-level-form-ids :lexical-validation :syntax-seeds :literal-records
                            :extension-invocations :deferred-literals :diagnostics
                            :incremental-hashes :integrity-record]
     :operation-inputs [:governing-document-var :diagnostic-ids-var :uncredited-entrypoints-var
                        :trivia-records-var :rejected-designs-var :validate-var :capability-proof-var
                        :pure-text-options-var :resource-options-var :artifact-id-var]
     :closed-operation-keys? true :callback-type-checks? false
     :envelope-in-identity? false}
    'validate-native-reader-report!
    {:arglists '([proof-var fail-var source-span-var source-path artifact])
     :returns :legacy-complete-marker-or-owner-failure
     :admission :none :authenticates-inputs? false
     :operation-inputs [:proof-var :fail-var :source-span-var]}
    'compatibility-reader-products
    {:arglists '([source-path source-text reader-options project-context operations])
     :returns :hosted-compatibility-reader-products
     :admission :none :authenticates-inputs? false
     :operation-inputs [:source-unit-record-var :reader-table-var :token-stream-var
                        :token-record-var :parsed-products-var :form-record-var
                        :reader-fail-var :source-span-var]}
    'read-source-artifact
    {:arglists '([source-path source-text project-context operations])
     :returns :uniform/stage0-reader-artifact}
    'decode-source-bytes
    {:arglists '([sha256-bytes-hex-var fail-var path bytes])
     :returns :decoded-utf8-text :admission :none :opens-source? false
     :operation-inputs [:sha256-bytes-hex-var :fail-var]}
    'read-source-text
    {:arglists '([uniform-source-var source-path-policy-fail-var decode-source-bytes-var read-target-source-bytes-var path])
     :returns :decoded-utf8-text :admission :none :opens-source? true
     :grants-file-authority? false :direct-file-access? false
     :source-byte-capture :explicit-existing-owner-var
     :operation-inputs [:uniform-source-var :source-path-policy-fail-var :decode-source-bytes-var :read-target-source-bytes-var]}
    'reject-source-path!
    {:arglists '([uniform-source-extension-var canonical-source-extensions-var sha256-bytes-hex-var fail-var source-path bytes])
     :returns :unchanged-source-extension-failure :admission :none :opens-source? false
     :operation-inputs [:uniform-source-extension-var :canonical-source-extensions-var
                        :sha256-bytes-hex-var :fail-var]}}
   :artifact-inputs [:source-path :decoded-source-text :explicit-project-context
                     :captured-native-document-views-and-late-owner-vars
                     :compatibility-oracle-late-owner-vars
                     :seed-reader-operations :standard-reader-options
                     :historical-reader-table :tokenizer-late-owner-vars :historical-parser-late-owner-vars
                     :native-token-stream :form-builder-late-owner-vars
                     :raw-literal :literal-kind :literal-span :literal-token-id :literal-late-owner-vars
                     :captured-source-bytes :raw-byte-hash-var :diagnostic-var
                     :extension-predicate-var :path-policy-refusal-var :decoder-var :source-byte-reader-var :canonical-extension-set-var]
   :artifact-outputs [:uniform/stage0-reader-artifact :decoded-utf8-text
                      :hosted-compatibility-reader-products :legacy-native-reader-complete-marker
                      :uniform/native-c2-document-projection :uniform/stage1-reader-token-stream
                      :hosted-reader-form-products :native-literal-value :deferred-ratio-literal
                      :original-literal-owner-refusal :historical-p15-form-records
                      :unchanged-source-encoding-failure :unchanged-source-extension-failure
                      :unchanged-source-byte-owner-failure]
   :preserves [:source-spans :metadata :reader-origin :profile-context
               :source-unit-identity :namespace-clause-syntax]
   :invalidates []
   :diagnostic-ownership
   {:owns ["L1-SOURCE-ENCODING" "L1-SOURCE-EXTENSION"]
    :construction :stage-owned-rule-data-with-explicit-existing-failure-var
    :admission-owner :supplied-caller
    :delegates ["C2-ENCODING"]
    :propagates [:L1 :C2 :stage1-reader-execution]
    :compatibility-oracle {:owns :native-host-stack-and-exception-containment
                           :host-stack-id "C2-HASH"
                           :malformed-source-ids :original-stage1-reader-ids
                           :policy-owner :supplied-reader-failure-var}
    :native-report-validation {:owns :ordered-missing-field-refusal-selection
                               :rule-ids ["C2-HASH" "C2-ABBREV" "C2-STRING" "C2-EXTENSION"]
                               :proof-owner :supplied-proof-var
                               :policy-owner :supplied-failure-var
                               :authenticates-inputs? false}
    :native-document-projection {:owns :assembly-and-late-port-sequencing
                                 :port-shape-id :native-c2-assembly-operations
                                 :delegates [:native-report-policy :identity-policy]
                                 :remapping-owner :guarded-source-facade
                                 :authenticates-inputs? false}
    :hosted-tokenizer {:owns [:lexical-branch-selection :token-realization :tokenizer-sequencing]
                      :rule-ids ["STAGE1READER003" "STAGE1READER004"]
                      :literal-policy-owner :supplied-literal-decoder-vars
                      :span-owner :supplied-span-var :construction-owner :supplied-failure-var
                      :authenticates-inputs? false}
    :hosted-form-builder {:owns [:native-token-joins :form-construction :legacy-set-duplicate-rule
                                :metadata-shape :abbreviation-expansion :parent-child-root-links]
                         :rule-ids ["STAGE1PIPE004" "STAGE1READER001" "STAGE1READER002"
                                    "STAGE1READER004" "STAGE1READER005"
                                    "C2-SET" "C2-METADATA" "C2-ABBREV"]
                         :literal-owner :supplied-decoder-vars :span-owner :supplied-span-var
                         :construction-owners [:supplied-pipeline-failure-var :supplied-failure-var]
                         :authenticates-inputs? false}
    :hosted-literals {:owns [:legacy-kind-selection :legacy-literal-decoding :numeric-refusal-data]
                     :rule-ids ["STAGE1READER003" "STAGE1READER007"]
                     :construction-owner :supplied-failure-var
                     :numeric-catch-owner :supplied-malformed-numeric-var
                     :authenticates-inputs? false}
    :historical-parser {:owns [:legacy-table-driven-scanning :legacy-recursive-parsing]
                        :rule-ids ["STAGE1READER001" "STAGE1READER002" "STAGE1READER003"
                                   "STAGE1READER004" "STAGE1READER005"]
                        :construction-owner :supplied-failure-var :span-owner :supplied-span-var
                        :authenticates-inputs? false}
    :does-not-own [:namespace-shape-policy :c15-schema
                   :diagnostic-identity :redaction :rendering]}
   :dependency-direction
   {:requires ['clojure.core]
    :forbids ['uniform.bootstrap 'uniform.cli 'uniform.release]}
   :operation-inputs
   [:read-source-form-records :validate-ns-syntax! :reader-module-context
    :syntax-object-stream :l1-source-unit-artifacts :standard-reader-options
    :uniform-source-extension :uniform-source-kind :utf8-byte-count]
   :unsupported [:other-encodings :replacement-decoding :file-authority
                 :native-document-product-or-callback-authentication
                 :tokenizer-text-table-options-callback-and-output-authentication
                 :native-form-source-table-token-callback-and-output-authentication
                 :literal-raw-kind-provenance-and-callback-authentication
                 :complete-literal-grammar :uniform-numeric-and-unicode-character-semantics
                 :historical-parser-full-grammar-and-authentication
                 :native-document-canonical-admission-and-publication
                 :native-report-authentication
                 :compatibility-oracle-product-authentication
                 :operation-authentication :complete-reader-conformance
                 :migration :release :seed-retirement]
   :test-owner 'uniform.reader.artifact-test
   :bootstrap-hosted? true
   :clojure-seed-boundary? true
   :canonical-c2-reader? false
   :authenticated-reader? false
   :self-hosted? false})

;; This reserved metadata field is an internal source-order sidecar. Source
;; metadata readers remove it, and an input metadata map cannot replace it.
(def ^:private ordered-occurrences-key ::ordered-occurrences)
(def ^:private form-id-key ::form-id)
(def ^:private reader-internal-metadata-keys
  ;; Expansion assigns the reader edge a fresh identity when syntax is copied.
  #{ordered-occurrences-key form-id-key :uniform.macro-expansion/node-id})
(def ^:dynamic ^:private *stage0-host-numeric-literals?* false)

(defn with-stage0-host-numeric-literals
  "Run a Stage0 compatibility callback with historical numeric suffixes enabled.

  Canonical C2 reader calls retain the default narrower lexical policy."
  [thunk]
  (binding [*stage0-host-numeric-literals?* true]
    (thunk)))

(defn ordered-occurrences
  "Return the ordered child-occurrence sidecar for a parsed collection form.

  The compatibility Map or Set value may have coalesced equal children. This
  sidecar does not. C2 edge :value fields are immediate projections with
  nested sidecars detached, so artifact encoding stays polynomial. Resolve
  deeper syntax by child-form-id through the flat form tree. Stage0 forms are
  explicitly rehydrated and have complete values."
  [form]
  (let [occurrences (get (meta form) ordered-occurrences-key)]
    (when (vector? occurrences) occurrences)))

(defn- compatibility-form-attach-occurrences
  [value form-id occurrences]
  (if (instance? clojure.lang.IObj value)
    (with-meta value (assoc (or (meta value) {})
                            form-id-key form-id
                            ordered-occurrences-key occurrences))
    value))

(defn- compatibility-form-edge-role
  [collection-kind ordinal]
  (case collection-kind
    :list (if (zero? ordinal) :operator :operand)
    :vector :vector-item
    :set :set-item
    :map (if (even? ordinal) :map-key :map-value)
    :reader-conditional :reader-conditional-argument
    :reader-splice :reader-splice-argument
    :metadata-wrapper (if (zero? ordinal) :metadata :target)
    :abbreviation :operand
    :operand))

(declare compatibility-form-detach-occurrence-metadata)

(defn- compatibility-form-generated-abbreviation-occurrences
  [parent-form-id abbrev token-span child-id child-value child-span child-origin]
  (let [operator (case abbrev
                   :quote 'quote
                   :syntax-quote 'syntax-quote
                   :unquote 'unquote
                   :splice-unquote 'splice-unquote
                   :deref 'deref)
        origin {:kind :generated
                :producer :reader-abbreviation
                :reason abbrev
                :from token-span}]
    [{:occurrence-id [parent-form-id 0]
      :ordinal 0
      :form-id [parent-form-id :generated-operator]
      :child-form-id [parent-form-id :generated-operator]
      :role :operator
      :value operator
      :span token-span
      :origin origin}
     {:occurrence-id [parent-form-id 1]
      :ordinal 1
      :form-id child-id
      :child-form-id child-id
      :role :operand
      :value (compatibility-form-detach-occurrence-metadata child-value)
      :span child-span
      :origin child-origin}]))

(defn- compatibility-form-detach-occurrence-metadata
  [value]
  (letfn [(detach [x]
            (let [m (when (instance? clojure.lang.IObj x) (meta x))
                  clean-meta (when m (dissoc m ordered-occurrences-key))
                  result
                  (cond
                    (map? x) (into (empty x) (map (fn [[k v]] [(detach k) (detach v)]) x))
                    (set? x) (into (empty x) (map detach x))
                    (vector? x) (mapv detach x)
                    (seq? x) (apply list (map detach x))
                    :else x)]
              (if (and clean-meta (instance? clojure.lang.IObj result))
                (with-meta result clean-meta)
                result)))]
    (detach value)))

(defn- compatibility-form-ordered-occurrences
  [{:keys [nodes]} parent-form-id collection-kind child-ids values]
  (mapv
   (fn [ordinal child-id value]
     (let [child-node (get @nodes child-id)]
       (cond-> {:occurrence-id [parent-form-id ordinal]
                :ordinal ordinal
                :form-id child-id
                :child-form-id child-id
                :role (compatibility-form-edge-role collection-kind ordinal)
                :value (compatibility-form-detach-occurrence-metadata value)
                :span (:span child-node)
                :token-id (or (:open-token child-node) (:token-id child-node))
                :raw (:raw child-node)
                :origin (:origin child-node)}
         (= :map collection-kind)
         (assoc :pair-ordinal (quot ordinal 2)))))
   (range) child-ids values))

(def ^:private compatibility-form-reserved-metadata-fields
  [ordered-occurrences-key form-id-key
   :uniform.macro-expansion/node-id
   :uniform.macro-expansion/ordered-occurrence-stream
   :uniform.macro-expansion/expansion-records
   :uniform.macro-expansion/argument-occurrences])

(defn- compatibility-form-reserved-metadata-field
  [metadata]
  (first (filter #(contains? metadata %)
                 compatibility-form-reserved-metadata-fields)))

(defn- compatibility-form-selected-metadata-fail
  [node facts]
  (throw (ex-info "Selected metadata is invalid."
                  {:id "C2-METADATA"
                   :source-span (:span node)
                   :token-id (:open-token node)
                   :form-id (:form-id node)
                   :raw (:raw node)
                   :facts facts})))

(defn- compatibility-form-selected-metadata-map
  [metadata-node nodes]
  (let [kind (:kind metadata-node)
        children (vec (or (:children metadata-node) []))
        value (:value metadata-node)
        map-kind? (= :map kind)
        bad-key-id
        (when map-kind?
          (first
           (filter (fn [child-id]
                     (not (contains? #{:keyword :symbol}
                                     (:kind (get nodes child-id)))))
                   (take-nth 2 children))))
        metadata
        (cond
          (= :keyword kind) {value true}
          (= :symbol kind) {:type value}
          (= :list kind) {:type value}
          map-kind? value
          :else nil)]
    (when-not (or (and (= :keyword kind) (keyword? value))
                  (and (= :symbol kind) (symbol? value))
                  (and (= :list kind) (seq children))
                  (and map-kind? (map? value) (even? (count children))))
      (compatibility-form-selected-metadata-fail
       metadata-node {:metadata-form-kind kind}))
    (when bad-key-id
      (compatibility-form-selected-metadata-fail
       (get nodes bad-key-id)
       {:metadata-form-kind :map
        :metadata-key-kind (:kind (get nodes bad-key-id))}))
    (when-let [reserved-field
               (compatibility-form-reserved-metadata-field metadata)]
      (let [key-id (when map-kind?
                     (first
                      (filter #(= reserved-field (:value (get nodes %)))
                              (take-nth 2 children))))]
        (compatibility-form-selected-metadata-fail
         (or (get nodes key-id) metadata-node)
         {:metadata-kind :reserved-reader-field
          :reserved-field reserved-field})))
    metadata))

(defn- compatibility-form-stage0-numeric-value
  [{:keys [kind raw value]}]
  (if (and (contains? #{:integer :ratio :decimal} kind) (string? raw))
    (try
      ;; C2 keeps mathematical integers as BigInt. Stage0 historically saw the
      ;; host reader representation, so re-read only this token with eval off.
      (binding [*read-eval* false]
        (read-string raw))
      (catch Exception _ value))
    value))

(defn project-selected-node
  "Transport an already chosen vector of C2 child IDs. Rebuild both the
  compatibility value and each occurrence edge from the same children.
  Never enumerate a host map or set to recover source order."
  [node children nodes]
  (let [{:keys [form-id kind abbrev]} node
        values (mapv #(get-in nodes [% :value]) children)
        target (last values)
        child (get nodes (last children))
        selected-metadata
        (when (= kind :metadata-wrapper)
          (if (= 2 (count children))
            (if (instance? clojure.lang.IObj target)
              (compatibility-form-selected-metadata-map
               (get nodes (first children)) nodes)
              (compatibility-form-selected-metadata-fail
               child {:target-kind (:kind child)}))
            (compatibility-form-selected-metadata-fail
             node {:metadata-form-kind :wrapper-shape})))
        ordered? (contains? node :ordered-occurrences)
        edges (when ordered?
                (compatibility-form-ordered-occurrences
                 {:nodes (delay nodes)} form-id kind children values))
        expanded (when (and ordered? (= kind :abbreviation))
                   (compatibility-form-generated-abbreviation-occurrences
                    form-id abbrev (:surface-span node) (:form-id child)
                    target (:span child) (:origin child)))
        value (case kind
                :list (apply list values)
                :vector values
                :map (apply hash-map values)
                :set (set values)
                :abbreviation (list (first (:value node)) target)
                :metadata-wrapper
                (with-meta target (merge (meta target) selected-metadata))
                (:value node))
        value (if (and ordered? (not= kind :metadata-wrapper))
                (compatibility-form-attach-occurrences value form-id (or expanded edges))
                value)]
    (cond-> (assoc node :children children :value value)
      (= kind :metadata-wrapper) (assoc :metadata selected-metadata)
      ordered? (assoc :ordered-occurrences edges)
      expanded (assoc :expanded-occurrences expanded)
      (contains? node :expanded-form) (assoc :expanded-form value)
      (seq (:generated-origin node))
      (update :generated-origin
              #(mapv (fn [origin] (assoc origin :child-form-id (:form-id child))) %)))))

(defn rehydrate-ordered-form-tree
  "Rebuild one complete source form from a flat C2 form tree.

  C2 occurrence edges store immediate child projections so artifact encoding
  remains polynomial. Stage0 evaluation needs nested collection sidecars, so
  this explicit boundary resolves child-form-id values against the flat tree
  and returns an occurrence-complete form. A caller reading several roots can
  pass its source-local form-id index. No process-global registry is used."
  [form-tree root-form-id]
  (let [nodes (if (map? form-tree) form-tree
                  (into {} (map (juxt :form-id identity)) form-tree))
        cache (atom {})]
    (letfn [(node-value [form-id]
              (if (contains? @cache form-id)
                (get @cache form-id)
                (let [node (get nodes form-id)]
                  (when-not (and node (= form-id (:form-id node)))
                    (throw (ex-info "reader form tree has a missing child"
                                    {:form-id form-id})))
                  (let [children (mapv node-value (:children node))
                        kind (:kind node)
                        ;; The Uniform reader retains child IDs in lexical
                        ;; order, without the seed's host-only sidecars.
                        ;; Restore those only at the expansion boundary.
                        edges
                        (case kind
                          :abbreviation
                          (or (:expanded-occurrences node)
                              (let [child (nodes (last (:children node)))]
                                (compatibility-form-generated-abbreviation-occurrences
                                 form-id (:abbrev node) (:surface-span node)
                                 (:form-id child) (:value child)
                                 (:span child) (:origin child))))
                          (:map :set :list :vector)
                          (or (:ordered-occurrences node)
                              (compatibility-form-ordered-occurrences
                               {:nodes (delay nodes)} form-id kind (:children node)
                               (mapv #(:value (nodes %)) (:children node))))
                          nil)
                        value
                        (case kind
                          :list (apply list children)
                          :vector (vec children)
                          :map (if (some #(contains? #{:reader-conditional :reader-splice}
                                                     (:kind (nodes %)))
                                         (:children node))
                                 {:kind :map :entries children}
                                 (apply hash-map children))
                          :set (if (some #(contains? #{:reader-conditional :reader-splice}
                                                     (:kind (nodes %)))
                                         (:children node))
                                 {:kind :set :entries children}
                                 (set children))
                          :reader-conditional
                          (assoc (:value node) :arguments (first children))
                          :reader-splice
                          (assoc (:value node) :arguments (first children))
                          :abbreviation
                          (let [values (mapv (fn [edge]
                                               (let [child-id (:child-form-id edge)]
                                                 (if (contains? nodes child-id)
                                                   (node-value child-id)
                                                   (:value edge))))
                                             edges)]
                            (apply list values))
                          :metadata-wrapper
                          (let [target (last children)]
                            (if (instance? clojure.lang.IObj target)
                              (with-meta target (merge (meta target)
                                                       (:metadata node)))
                              target))
                          (compatibility-form-stage0-numeric-value node))
                        value
                        (if (and (contains? #{:list :vector :map :set :abbreviation} kind)
                                 (instance? clojure.lang.IObj value))
                          (let [full-edges
                                (mapv (fn [edge]
                                        (let [child-id (:child-form-id edge)]
                                          (if (contains? nodes child-id)
                                            (assoc edge :value (node-value child-id))
                                            edge)))
                                      edges)]
                            (with-meta value
                              (assoc (or (meta value) {})
                                     form-id-key form-id
                                     ordered-occurrences-key full-edges)))
                          value)]
                    (swap! cache assoc form-id value)
                    value))))]
      (node-value root-form-id))))

(defn strip-reader-internal-metadata
  "Remove only reader occurrence metadata and the corresponding expanded node ID.

  Call this after consumers have finished using reader sidecars and before
  placing values in an authenticated carrier that does not admit host metadata.
  Ordinary metadata is retained, including metadata on nested forms. Collection
  values and their iteration behavior are otherwise preserved."
  [value]
  (letfn [(strip [x]
            (let [cleaned
                  (cond
                    (map? x)
                    (into (empty x)
                          (map (fn [[k v]] [(strip k) (strip v)])) x)

                    (set? x) (into (empty x) (map strip) x)
                    (vector? x) (mapv strip x)
                    (seq? x) (apply list (map strip x))
                    :else x)
                  metadata (when (instance? clojure.lang.IObj x) (meta x))
                  cleaned-metadata
                  (when metadata
                    (into (empty metadata)
                          (comp
                           (remove (fn [[key _]]
                                     (contains? reader-internal-metadata-keys key)))
                           (map (fn [[key item]] [(strip key) (strip item)])))
                          metadata))
                  cleaned-metadata
                  (when (or (seq cleaned-metadata)
                            (empty? metadata))
                    cleaned-metadata)]
              ;; empty and the symbol branch can retain the original metadata.
              ;; Clear reader-only metadata by explicitly passing nil.
              (if (and metadata
                       (instance? clojure.lang.IObj cleaned))
                (with-meta cleaned cleaned-metadata)
                cleaned)))]
    (strip value)))

(alter-meta! #'ordered-occurrences assoc :uniform/namespace-contract namespace-contract)
(alter-meta! #'rehydrate-ordered-form-tree assoc :uniform/namespace-contract namespace-contract)
(alter-meta! #'strip-reader-internal-metadata assoc :uniform/namespace-contract namespace-contract)
(alter-meta! #'with-stage0-host-numeric-literals assoc :uniform/namespace-contract namespace-contract)

(defn read-source-artifact
  "Assemble the existing stage0 artifact using explicit owning operations.

  Operations retain the bootstrap's interposition and rejection behavior.
  This is a seed composition API; supplied operations confer no authority."
  [source-path source-text project-context
   {:keys [read-source-form-records validate-ns-syntax! reader-module-context
           syntax-object-stream l1-source-unit-artifacts standard-reader-options
           uniform-source-extension uniform-source-kind utf8-byte-count]}]
  (let [records (read-source-form-records source-path source-text)
        forms (mapv :form records)
        _ (validate-ns-syntax! source-path forms)
        context (reader-module-context forms)
        syntax (syntax-object-stream source-path records context)
        reader-details (l1-source-unit-artifacts source-path source-text
                                                 standard-reader-options
                                                 project-context)]
    (merge
     {:kind :uniform/stage0-reader-artifact
      :pass {:name :reader
             :input :source-bytes
             :output :syntax-object-stream
             :preserves [:source-spans :metadata :reader-origin
                         :profile-context :source-unit-identity]
             :rejects ["L1-DELIMITER" "L1-STRING" "L1-NUMERIC"
                       "L1-IDENTIFIER" "L1-MAP-ARITY"
                       "L1-METADATA" "L1-NS-SHAPE"
                       "L1-READER-EXTENSION" "L1-SOURCE-ENCODING"
                       "L1-SOURCE-EXTENSION"]}
      :source {:path source-path
               :extension (uniform-source-extension source-path)
               :encoding :utf-8
               :source-kind (uniform-source-kind source-path)
               :byte-count (utf8-byte-count source-text)
               :form-count (count records)}
      :module-context (dissoc context :namespace-clause-syntax)
      :syntax-object-stream syntax
      :namespace-clause-syntax (:namespace-clause-syntax context)
      :diagnostics []}
     reader-details)))

(defn decode-source-bytes
  "Decode one already-captured source snapshot without reopening its path."
  [sha256-bytes-hex-var fail-var path bytes]
  (let [decoder (doto (.newDecoder java.nio.charset.StandardCharsets/UTF_8)
                  (.onMalformedInput java.nio.charset.CodingErrorAction/REPORT)
                  (.onUnmappableCharacter
                   java.nio.charset.CodingErrorAction/REPORT))
        input (java.nio.ByteBuffer/wrap bytes)
        output (java.nio.CharBuffer/allocate (max 1 (alength bytes)))
        result (.decode decoder input output true)]
    (when (.isError result)
      (let [start (.position input)
            end (+ start (max 1 (.length result)))
            bytes-hash (str "sha256:" ((deref sha256-bytes-hex-var) bytes))]
        ((deref fail-var) "L1-SOURCE-ENCODING"
               "source bytes cannot be decoded as UTF-8"
               {:severity :error
                :stage :read-source
                :source-id bytes-hash
                :source-span {:source path
                              :byte-start start
                              :byte-end end}
                :primary {:span {:source path
                                 :byte-start start
                                 :byte-end end}
                          :artifact bytes-hash}
                :related []
                :origin-chain [{:kind :source-bytes :path path}]
                :profile nil
                :target nil
                :facts {:declared-encoding :utf-8
                        :bytes-hash bytes-hash
                        :malformed-input-length (.length result)}
                :reader-state {:stage :source-decoding
                               :encoding :utf-8}
                :remediation "Save the source as valid UTF-8 without replacement decoding."})))
    (let [flush-result (.flush decoder output)]
      (when (.isError flush-result)
        (.throwException flush-result)))
    (.flip output)
    (.toString output)))

(defn read-source-text
  [uniform-source-var source-path-policy-fail-var decode-source-bytes-var read-target-source-bytes-var path]
  (when-not ((deref uniform-source-var) path)
    ((deref source-path-policy-fail-var) path))
  ((deref decode-source-bytes-var)
   path
   ((deref read-target-source-bytes-var) path)))

(defn reject-source-path!
  "Construct the existing native extension refusal from supplied bytes.

  This performs no file access or admission and confers no authority."
  [uniform-source-extension-var canonical-source-extensions-var sha256-bytes-hex-var fail-var source-path bytes]
   (let [bytes-hash (when bytes
                      (str "sha256:" ((deref sha256-bytes-hex-var) bytes)))
         span {:source source-path :byte-start 0 :byte-end 0}]
     ((deref fail-var) "L1-SOURCE-EXTENSION"
            "Uniform source path does not use the canonical .uform source extension"
            (cond->
             {:severity :error
              :stage :read-source
              :source-span span
              :primary (cond-> {:span span}
                         bytes-hash (assoc :artifact bytes-hash))
              :related []
              :origin-chain
              [(cond-> {:kind :source-path :path source-path}
                 bytes-hash (assoc :source-id bytes-hash))]
              :profile nil
              :target nil
              :facts
              (cond->
               {:actual-extension ((deref uniform-source-extension-var) source-path)
                :allowed-extensions
                (vec (sort (deref canonical-source-extensions-var)))}
                bytes-hash (assoc :bytes-hash bytes-hash
                                  :byte-count (alength bytes)))
              :reader-state {:stage :source-unit-policy}
              :remediation
              "Rename the source file to use the .uform extension."}
              bytes-hash (assoc :source-id bytes-hash)))))

(defn compatibility-reader-products
  "Construct the existing hosted comparison-oracle products using late owner Vars.

  This does not invoke or replace canonical C2/SH03 reader admission."
  [source-path source-text reader-options project-context
   {:keys [source-unit-record-var reader-table-var token-stream-var
           token-record-var parsed-products-var form-record-var
           reader-fail-var source-span-var]}]
  (let [source-unit ((deref source-unit-record-var)
                     source-path source-text reader-options project-context)
        table ((deref reader-table-var))]
    (try
      (let [stage1-stream ((deref token-stream-var)
                           source-path source-text table reader-options)
            token-stream (mapv #((deref token-record-var) % source-unit)
                               (:tokens stage1-stream))
            parser-stream (assoc stage1-stream :tokens token-stream)
            parsed ((deref parsed-products-var)
                    source-path source-text table parser-stream)
            form-tree (mapv #((deref form-record-var) % source-unit)
                            (:form-tree parsed))]
        {:source-unit source-unit
         :token-stream token-stream
         :form-tree form-tree
         :root-form-ids (:root-form-ids parsed)
         :parsed-records (:records parsed)
         :parsed-values (:parsed-values parsed)})
      (catch StackOverflowError error
        ((deref reader-fail-var)
         "C2-HASH" source-path
         {:stage :read-source
          :source-id (:source-id source-unit)
          :source-span ((deref source-span-var) source-path 0)
          :reader-options reader-options}
         {:missing-fields [:stack-safe-reader-form-construction]
          :facts {:failure-kind :reader-host-stack-overflow
                  :contained-host-error (.getName (class error))}}))
      (catch clojure.lang.ExceptionInfo ex
        (throw
         (ex-info (.getMessage ex)
                  (merge {:source-id (:source-id source-unit)
                          :reader-options reader-options}
                         (ex-data ex))
                  ex))))))

(defn validate-native-reader-report!
  "Preserve native report-field refusal order; the complete marker grants no admission."
  [proof-var fail-var source-span-var source-path artifact]
  (let [proof ((deref proof-var) artifact)]
    (doseq [[field id] [[:source-unit-hash-stable? "C2-HASH"]
                      [:token-and-form-spans-present? "C2-HASH"]
                      [:abbreviation-origins-present? "C2-ABBREV"]
                      [:literal-facts-present? "C2-STRING"]
                      [:trivia-retained? "C2-HASH"]
                      [:extension-policy-recorded? "C2-EXTENSION"]
                      [:incremental-hashes-stable? "C2-HASH"]
                      [:diagnostics-covered? "C2-HASH"]
                      [:lexical-token-stream? "C2-HASH"]
                      [:nested-form-tree? "C2-HASH"]]]
      (when-not (get proof field)
        ((deref fail-var) id source-path
         {:stage :read-source
          :source-id (get-in artifact [:source-unit-record :source-id])
          :source-span (or (get-in artifact [:token-stream 0 :span])
                           ((deref source-span-var) source-path 0))
          :reader-options (get-in artifact [:source-unit-record :reader-options])}
         {:missing-fields [field]}))))
  :complete)

(defn native-document-projection
  "Project the native C2 document tail without admission or input authentication."
  [source-path source-text project-context reader-options views operations]
  (let [required #{:governing-document-var :diagnostic-ids-var :uncredited-entrypoints-var
                   :trivia-records-var :rejected-designs-var :validate-var :capability-proof-var
                   :pure-text-options-var :resource-options-var :artifact-id-var}
        actual (set (keys operations))]
    (when-not (= required actual)
      (throw (ex-info "Native C2 document projection requires exactly ten owner ports"
                      {:id :native-c2-assembly-operations :required-keys required :actual-keys actual}))))
  (let [{:keys [overrides products module-context source-unit lexical-token-stream?
                nested-form-tree? token-stream form-tree top-level-form-ids
                lexical-validation syntax-seeds literal-records extension-invocations
                deferred-literals diagnostics incremental-hashes integrity-record]} views
        {:keys [governing-document-var diagnostic-ids-var uncredited-entrypoints-var
                trivia-records-var rejected-designs-var validate-var capability-proof-var
                pure-text-options-var resource-options-var artifact-id-var]} operations
        artifact-base
        {:kind :uniform/stage0-c2-reader-document-artifact
         :task "P06-D081"
         :document-set ["C2"]
         :governing-document (deref governing-document-var)
         :pass {:name :c2-reader-document-coverage
                :input :source-bytes
                :output :reader-document-proof
                :requires [:source-unit :reader-policy]
                :preserves [:source-spans :raw-literal-facts
                            :reader-origin :trivia :diagnostics]
                :emits [:source-unit-record :token-stream :form-tree
                        :syntax-seed-stream :reader-source-map
                        :literal-decoding-records
                        :reader-extension-invocation-records
                        :reader-diagnostics :incremental-reader-hash]
                :rejects (deref diagnostic-ids-var)}
         :source-overrides overrides
           ;; Diagnostic observations only; never SH03 authentication authority.
         :extension-dispatch-observations
         (:extension-dispatch-observations products)
         :module (assoc (dissoc module-context :namespace-clause-syntax)
                        :source-path source-path)
         :source-unit-record source-unit
         :uniform-reader-boundary
         {:slice :SH-03
          :owner :uniform-source
          :plan-binding (:sh03-reader-plan-binding products)
          :resolved-reader-result
          (select-keys (:sh03-reader-result products)
                       [:artifact :schema-version :status
                        :actual-path-provenance
                        :incremental-reader-hashes
                        :semantic-reader-template
                        :execution-boundary])
          :adapter-contract (:sh03-reader-adapter-contract products)
          :uncredited-source-models
          {:status :not-executed
           :entrypoints (deref uncredited-entrypoints-var)
           :self-hosting-credit? false
           :seed-retirement-credit? false
           :release-credit? false}
          :semantic-value-table-id
          (:sh03-semantic-value-table-id products)
          :authenticated-envelope-descriptor
          (:sh02-reader-envelope-descriptor products)
          :authenticated-envelope (:sh02-reader-envelope products)
          :target-source-reread? false
          :clojure-adapter-residual? true
          :self-hosted? false}
         :representation-boundary
         {:token-stream :ordered-utf8-lexical-token-stream
          :form-tree :recursive-delimiter-linked-form-tree
          :lexical-token-stream? lexical-token-stream?
          :nested-form-tree? nested-form-tree?
          :remaining-reader-boundaries
          [:full-language-literal-surface
           :full-language-reader-abbreviation-surface
           :full-language-reader-extension-registry
           :host-and-seed-retirement]
          :sh03-bootstrap-subset-status :complete
          :status (if (and lexical-token-stream? nested-form-tree?)
                    :complete-for-slice
                    :failed)}
         :token-stream token-stream
         :form-tree form-tree
         :top-level-form-ids top-level-form-ids
         :parsed-semantic-values (:parsed-values products)
         :lexical-product-validation lexical-validation
         :syntax-seed-stream syntax-seeds
         :reader-source-map (mapv #(select-keys % [:syntax-id :form-id :span])
                                  syntax-seeds)
         :uniform-reader-source-map (:uniform-reader-source-map products)
         :literal-decoding-records literal-records
         :trivia-retention-records ((deref trivia-records-var) token-stream)
         :reader-extension-policy
         {:artifact :uniform/reader-extension-policy
          :extensions
          [{:tag 'inst
            :handler 'uniform.reader.standard/read-inst
            :build-effects #{}
            :capabilities #{}
            :profiles #{:kernel :core :hosted :meta}
            :output :syntax-seed}
           {:tag 'uuid
            :handler 'uniform.reader.standard/read-uuid
            :build-effects #{}
            :capabilities #{}
            :profiles #{:kernel :core :hosted :meta}
            :output :syntax-seed}]
          :status :registered}
         :reader-extension-invocation-records extension-invocations
         :semantic-error-deferment-record
         {:artifact :uniform/semantic-error-deferment
          :forms-retained [:unknown-symbol :profile-illegal-form
                           :zero-denominator-ratio
                           :host-independent-decimal-range]
          :deferred-literal-records deferred-literals
          :semantic-analysis-in-reader? false
          :module-parser-invoked? false
          :deferred? true
          :owner-phases [:namespace-analysis :type-check :profile-validate
                         :numeric-mode-validation]}
         :reader-diagnostics diagnostics
         :incremental-reader-hashes incremental-hashes
         :reader-product-integrity integrity-record
         :rejected-design-coverage (deref rejected-designs-var)
         :diagnostics []}
        _ ((deref validate-var) source-path artifact-base)
        capability-proof ((deref capability-proof-var) artifact-base)
        conformance {:documents ["C2"]
                     :task "P06-D081"
                     :required-diagnostic-ids (deref diagnostic-ids-var)
                     :source-unit-status :complete
                     :token-stream-status :complete-for-slice
                     :form-tree-status :complete-for-slice
                     :span-status :exact-utf8-byte-and-line-column
                     :abbreviation-status :complete-bootstrap-subset
                     :literal-status :complete-bootstrap-subset
                     :trivia-status :reader-option-sensitive
                     :extension-status :complete-bootstrap-subset
                     :incremental-hash-status :complete-for-slice
                     :diagnostic-status :complete-bootstrap-subset
                     :semantic-deferment-status :complete-for-slice
                     :status :partial}
        artifact (assoc artifact-base
                        :capability-based-proof capability-proof
                        :c2-reader-results conformance)
        artifact
        (if ((deref pure-text-options-var) reader-options)
          (-> artifact
              (assoc-in [:reader-extension-policy :extensions]
                        [{:tag 'text :handler 'sh03-reader-read-text
                          :build-effects #{} :capabilities #{} :profiles #{:meta}
                          :output :syntax-seed}])
              (assoc-in [:uniform-reader-boundary :pure-text-reconstruction-input]
                        {:source-text source-text :project-context project-context}))
          (if ((deref resource-options-var) reader-options)
            (assoc-in artifact [:reader-extension-policy :extensions]
                      [{:tag 'resource :handler 'uniform.reader/read-input
                        :build-effects #{:build/read-file} :capabilities #{:fs/read}
                        :profiles #{:meta} :output :syntax-seed}])
            artifact))]
    {:kind :uniform/native-c2-document-projection :admission :none :authenticates-inputs? false :artifact (assoc artifact :artifact-id ((deref artifact-id-var) artifact))}))

(defn- compatibility-reader-token-context
  [ops source-path ^String source-text table reader-options]
  (let [line-starts ((deref (:line-starts-var ops)) source-text)
        whitespace (set (:whitespace table))
        delimiters (:delimiters table)
        dispatch (:dispatch table)
        comment-marker (:line-comment table)
        string-delimiter (:string-delimiter table)
        retain-trivia? (true? (:retain-comments reader-options))
        source-length (count source-text)
        table-id (str "sha256:" ((deref (:digest-var ops)) (pr-str table)))]
    {:source-path source-path
     :source-text source-text
     :line-starts line-starts
     :whitespace whitespace
     :delimiters delimiters
     :dispatch dispatch
     :comment-marker comment-marker
     :string-delimiter string-delimiter
     :retain-trivia? retain-trivia?
     :source-length source-length
     :table-id table-id}))

(defn- compatibility-reader-char-string
  [{:keys [^String source-text]} idx]
  (str (.charAt source-text idx)))

(defn- compatibility-reader-ignored?
  [ops {:keys [source-length whitespace] :as context} idx]
  (and (< idx source-length)
       (contains? whitespace
                  ((:char-string ops) context idx))))

(defn- compatibility-reader-comment?
  [ops {:keys [source-length comment-marker] :as context} idx]
  (and (< idx source-length)
       (= comment-marker ((:char-string ops) context idx))))

(defn- compatibility-reader-skip-ignored
  [ops {:keys [source-length ^String source-text] :as context} idx]
  (loop [idx idx]
    (cond
      (>= idx source-length) idx
      ((:ignored? ops) ops context idx) (recur (inc idx))
      ((:comment? ops) ops context idx)
      (recur (loop [j idx]
               (if (and (< j source-length)
                        (not ((deref (:line-terminator-var ops)) (.charAt source-text j))))
                 (recur (inc j))
                 j)))
      :else idx)))

(defn- compatibility-reader-whitespace-token
  [ops {:keys [source-path ^String source-text line-starts source-length]
    :as context}
   idx token-index]
  (let [end (loop [end idx]
              (if (and (< end source-length)
                       ((:ignored? ops) ops context end))
                (recur (inc end))
                end))
        raw (subs source-text idx end)]
    [{:index token-index
      :kind :whitespace
      :lexeme raw
      :raw raw
      :decoded nil
      :trivia? true
      :span ((deref (:span-var ops)) source-path source-text
                                line-starts idx end)}
     end]))

(defn- compatibility-reader-comment-token
  [ops {:keys [source-path ^String source-text line-starts source-length]}
   idx token-index]
  (let [end (loop [end idx]
              (if (and (< end source-length)
                       (not ((deref (:line-terminator-var ops))
                             (.charAt source-text end))))
                (recur (inc end))
                end))
        raw (subs source-text idx end)]
    [{:index token-index
      :kind :comment
      :lexeme raw
      :raw raw
      :decoded nil
      :trivia? true
      :span ((deref (:span-var ops)) source-path source-text
                                line-starts idx end)}
     end]))

(defn- compatibility-reader-atom-end
  [ops {:keys [source-length string-delimiter delimiters dispatch] :as context}
   idx]
  (loop [idx idx]
    (if (or (>= idx source-length)
            ((:ignored? ops) ops context idx)
            ((:comment? ops) ops context idx)
            (= string-delimiter ((:char-string ops) context idx))
            (contains? #{"'" "`" "~" "^" "@" "\\"}
                       ((:char-string ops) context idx))
            (contains? delimiters
                       ((:char-string ops) context idx))
            (contains? dispatch
                       ((:char-string ops) context idx)))
      idx
      (recur (inc idx)))))

(defn- compatibility-reader-string-token
  [ops {:keys [source-path ^String source-text line-starts source-length
           string-delimiter] :as context}
   idx token-index]
  (let [start idx]
    (loop [idx (inc idx)]
      (cond
        (>= idx source-length)
        ((deref (:fail-var ops))
         "STAGE1READER003" source-path nil
         {:source-span ((deref (:span-var ops)) source-path source-text
                                           line-starts start idx)
          :token-id (keyword (str "tok-" token-index))
          :raw (subs source-text start idx)})

        (= string-delimiter ((:char-string ops) context idx))
        (let [end (inc idx)
              raw (subs source-text start end)
              span ((deref (:span-var ops)) source-path source-text
                                       line-starts start end)
              decoded ((deref (:decode-string-var ops))
                       source-path raw span
                       (keyword (str "tok-" token-index)))]
          [{:index token-index
            :kind :string
            :lexeme decoded
            :raw raw
            :decoded decoded
            :span span}
           end])

        (= \\ (.charAt source-text idx))
        (if (< (inc idx) source-length)
          (recur (+ idx 2))
          ((deref (:fail-var ops))
           "STAGE1READER003" source-path nil
           {:source-span ((deref (:span-var ops)) source-path source-text
                                             line-starts start idx)
            :token-id (keyword (str "tok-" token-index))
            :raw (subs source-text start idx)}))
        :else (recur (inc idx))))))

(defn- compatibility-reader-atom-token
  [ops {:keys [source-path ^String source-text line-starts] :as context}
   idx token-index]
  (let [start idx
        end ((:atom-end ops) ops context idx)
        token (subs source-text start end)
        kind ((deref (:token-kind-var ops)) token)
        token-id (keyword (str "tok-" token-index))
        span ((deref (:span-var ops)) source-path source-text
                                 line-starts start end)]
    [{:index token-index
      :kind kind
      :lexeme token
      :raw token
      :decoded ((deref (:decode-atom-var ops)) source-path kind token
                                          span token-id)
      :span span}
     end]))

(defn- compatibility-reader-character-token
  [ops {:keys [source-path ^String source-text line-starts source-length
           delimiters] :as context}
   idx token-index]
  (let [word-start (inc idx)
        end (cond
              (>= word-start source-length) word-start
              (or ((:ignored? ops) ops context word-start)
                  ((:comment? ops) ops context word-start))
              word-start
              (contains? delimiters
                         ((:char-string ops) context word-start))
              (inc word-start)
              :else ((:atom-end ops) ops context word-start))
        raw (subs source-text idx end)
        span ((deref (:span-var ops)) source-path source-text
                                 line-starts idx end)
        decoded ((deref (:decode-character-var ops))
                 source-path raw span
                 (keyword (str "tok-" token-index)))]
    [{:index token-index
      :kind :character
      :lexeme decoded
      :raw raw
      :decoded decoded
      :span span}
     end]))

(defn- compatibility-reader-abbreviation-token
  [ops {:keys [source-path ^String source-text line-starts source-length]
    :as context}
   idx token-index]
  (let [splice? (and (= "~" ((:char-string ops) context idx))
                     (< (inc idx) source-length)
                     (= "@" ((:char-string ops) context (inc idx))))
        end (+ idx (if splice? 2 1))
        raw (subs source-text idx end)
        abbrev (case raw
                 "'" :quote
                 "`" :syntax-quote
                 "~" :unquote
                 "~@" :splice-unquote
                 "^" :metadata
                 "@" :deref)]
    [{:index token-index
      :kind :abbreviation
      :abbrev abbrev
      :lexeme raw
      :raw raw
      :decoded abbrev
      :span ((deref (:span-var ops)) source-path source-text
                                line-starts idx end)}
     end]))

(defn- compatibility-reader-dispatch-token
  [ops {:keys [source-path ^String source-text line-starts source-length dispatch]
    :as context}
   idx token-index]
  (let [dispatch-token ((:char-string ops) context idx)
        next-token (when (< (inc idx) source-length)
                     ((:char-string ops) context (inc idx)))
        dispatch-entry (get-in dispatch [dispatch-token next-token])
        splice-token (:splice-marker dispatch-entry)
        splice? (and splice-token
                     (< (+ idx 2) source-length)
                     (= splice-token ((:char-string ops) context (+ idx 2))))]
    (if (= :set-open (:kind dispatch-entry))
      (let [end (+ idx 2)]
        [{:index token-index
          :kind (:kind dispatch-entry)
          :lexeme (str dispatch-token next-token)
          :raw (str dispatch-token next-token)
          :decoded :set
          :dispatch dispatch-token
          :close-token (:closes dispatch-entry)
          :span ((deref (:span-var ops)) source-path source-text
                                    line-starts idx end)}
         end])
      (if (= :reader-conditional-open (:kind dispatch-entry))
        (let [kind (if splice? (:splice-kind dispatch-entry) :reader-conditional-open)
              end (+ idx (if splice? 3 2))
              raw (subs source-text idx end)]
          [{:index token-index
            :kind kind
            :lexeme raw
            :raw raw
            :decoded kind
            :dispatch dispatch-token
            :span ((deref (:span-var ops)) source-path source-text
                                      line-starts idx end)}
           end])
      (let [end ((:atom-end ops) ops context (inc idx))
            raw (subs source-text idx end)
            tag (subs raw 1)]
        (if (contains? #{"inst" "uuid"} tag)
          [{:index token-index
            :kind :tag
            :tag (symbol tag)
            :lexeme raw
            :raw raw
            :decoded (symbol tag)
            :span ((deref (:span-var ops)) source-path source-text
                                      line-starts idx end)}
           end]
          ((deref (:fail-var ops))
           "STAGE1READER004" source-path dispatch-token
           {:source-span
            ((deref (:span-var ops)) source-path source-text line-starts idx
                                (min source-length (max (inc idx) end)))
            :token-id (keyword (str "tok-" token-index))
            :raw raw
           :extension-tag (when (seq tag) (symbol tag))})))))))

(defn- compatibility-reader-delimiter-token
  [ops {:keys [source-path source-text line-starts] :as context}
   idx token-index delimiter]
  (let [token ((:char-string ops) context idx)]
    [{:index token-index
      :kind (:kind delimiter)
      :lexeme token
      :raw token
      :decoded token
      :close-token (:closes delimiter)
      :span ((deref (:span-var ops)) source-path source-text
                                line-starts idx (inc idx))}
     (inc idx)]))

(defn- compatibility-reader-next-token
  [ops {:keys [retain-trivia? string-delimiter delimiters dispatch] :as context}
   idx token-index]
  (let [token ((:char-string ops) context idx)
        delimiter (get delimiters token)]
    (cond
      (and retain-trivia? ((:ignored? ops) ops context idx))
      ((:whitespace-token ops) ops context idx token-index)

      (and retain-trivia? ((:comment? ops) ops context idx))
      ((:comment-token ops) ops context idx token-index)

      (= string-delimiter token)
      ((:string-token ops) ops context idx token-index)

      (= "\\" token)
      ((:character-token ops) ops context idx token-index)

      (contains? #{"'" "`" "~" "^" "@"} token)
      ((:abbreviation-token ops) ops context idx token-index)

      (contains? dispatch token)
      ((:dispatch-token ops) ops context idx token-index)

      delimiter
      ((:delimiter-token ops) ops context idx token-index delimiter)

      :else
      ((:atom-token ops) ops context idx token-index))))

(defn- compatibility-reader-tokenize
  [ops {:keys [retain-trivia? source-length source-path source-text table-id]
    :as context}]
  (loop [idx 0
         token-index 0
         tokens []]
    (let [idx (if retain-trivia?
                idx
                ((:skip-ignored ops) ops context idx))]
      (if (>= idx source-length)
        {:kind :uniform/stage1-reader-token-stream
         :source-path source-path
         :source-id (str "sha256:" ((deref (:digest-var ops)) source-text))
         :reader-table-id table-id
         :token-count (count tokens)
         :tokens tokens
         :status :complete}
        (let [[token-record next-idx]
              ((:next-token ops) ops context idx token-index)]
          (recur next-idx
                 (inc token-index)
                 (conj tokens token-record)))))))

(def ^:private compatibility-reader-token-operations
  {:char-string compatibility-reader-char-string
   :ignored? compatibility-reader-ignored?
   :comment? compatibility-reader-comment?
   :skip-ignored compatibility-reader-skip-ignored
   :whitespace-token compatibility-reader-whitespace-token
   :comment-token compatibility-reader-comment-token
   :atom-end compatibility-reader-atom-end
   :string-token compatibility-reader-string-token
   :atom-token compatibility-reader-atom-token
   :character-token compatibility-reader-character-token
   :abbreviation-token compatibility-reader-abbreviation-token
   :dispatch-token compatibility-reader-dispatch-token
   :delimiter-token compatibility-reader-delimiter-token
   :next-token compatibility-reader-next-token
   :tokenize compatibility-reader-tokenize})

(defn tokenize-compatibility-source
  "Tokenize already-decoded text through the hosted compatibility seed.

  Explicit owner Vars retain their late lookup and original failure behavior.
  Text, table, options, callbacks and output receive no authentication."
  [source-path source-text table reader-options operations]
  (let [ops (merge compatibility-reader-token-operations
                   (select-keys operations
                                [:line-starts-var :digest-var :line-terminator-var :span-var
                                 :fail-var :decode-string-var :token-kind-var :decode-atom-var
                                 :decode-character-var]))]
    (compatibility-reader-tokenize
     ops (compatibility-reader-token-context ops source-path source-text table reader-options))))

(defn- compatibility-form-products-context
  [reader-operations source-path source-text table token-stream]
  (let [expected-source-id (str "sha256:" ((deref (:digest-var reader-operations)) source-text))
        expected-table-id (str "sha256:" ((deref (:digest-var reader-operations)) (pr-str table)))
        tokens (:tokens token-stream)]
    (when-not (= :uniform/stage1-reader-token-stream (:kind token-stream))
      ((deref (:pipeline-fail-var reader-operations)) "STAGE1PIPE004" source-path token-stream
                                    {:missing-fields [:kind]}))
    (when-not (= source-path (:source-path token-stream))
      ((deref (:pipeline-fail-var reader-operations)) "STAGE1PIPE004" source-path token-stream
                                    {:missing-fields [:source-path]}))
    (when-not (= expected-source-id (:source-id token-stream))
      ((deref (:pipeline-fail-var reader-operations)) "STAGE1PIPE004" source-path token-stream
                                    {:missing-fields [:source-id]}))
    (when-not (= expected-table-id (:reader-table-id token-stream))
      ((deref (:pipeline-fail-var reader-operations)) "STAGE1PIPE004" source-path token-stream
                                    {:missing-fields [:reader-table-id]}))
    (when-not (and (vector? tokens)
                   (= (count tokens) (:token-count token-stream)))
      ((deref (:pipeline-fail-var reader-operations)) "STAGE1PIPE004" source-path token-stream
                                    {:missing-fields [:tokens
                                                      :token-count]}))
    (let [line-starts ((deref (:line-starts-var reader-operations)) source-text)
          token-count (count tokens)
          token-index (delay ((deref (:token-index-var reader-operations)) tokens))
          nodes (atom {})
          form-order (atom [])
          next-form-index (atom 0)
          token-id (fn [token]
                     (or (:token-id token)
                         (keyword (str "tok-" (:index token)))))]
      {:source-path source-path
       :source-text source-text
       :line-starts line-starts
       :tokens tokens
       :token-count token-count
       :token-index token-index
       :nodes nodes
       :form-order form-order
       :next-form-index next-form-index
       :token-id token-id
       :reader-operations reader-operations})))

(defn- compatibility-form-new-form-id
  [{:keys [next-form-index form-order]}]
  (let [idx (swap! next-form-index inc)
        id (keyword (str "form-" (dec idx)))]
    (swap! form-order conj id)
    id))

(defn- compatibility-form-combined-span
  [{:keys [reader-operations source-path source-text line-starts]} start-token end-token]
  ((deref (:span-var reader-operations)) source-path source-text line-starts
                      (get-in start-token [:span :start :char])
                      (get-in end-token [:span :end :char])))

(defn- compatibility-form-skip-trivia
  [{:keys [tokens token-count token-id]} idx]
  (loop [idx idx
         trivia []]
    (if (and (< idx token-count)
             (true? (:trivia? (tokens idx))))
      (recur (inc idx)
             (conj trivia (token-id (tokens idx))))
      [idx trivia])))

(defn- compatibility-form-trivia-hash
  [{:keys [reader-operations token-index]} ids]
  (let [by-id @token-index]
    ((deref (:canonical-hash-var reader-operations))
     (mapv (fn [id]
             (let [token (by-id id)]
               {:kind (:kind token)
                :raw (:raw token)
                :span (dissoc (:span token) :source :file)}))
           ids))))

(defn- compatibility-form-parse-token-literal
  [{:keys [reader-operations source-path token-id]} token]
  (if (contains? token :decoded)
    (:decoded token)
    ((deref (:decode-atom-var reader-operations))
     source-path (:kind token) (:lexeme token) (:span token)
     (token-id token))))

(defn- compatibility-form-set-value
  [_ _ values]
  ;; Duplicate checking requires the complete expanded tree and differs for
  ;; executable collection expressions and inert quoted data. The host Set is
  ;; only a compatibility projection. The occurrence sidecar retains every
  ;; source child until the later static and quotation checks run.
  (set values))

(defn- compatibility-form-metadata-map
  [{:keys [reader-operations source-path]} value node]
  (cond
    (map? value) value
    (keyword? value) {value true}
    (or (symbol? value) (seq? value)) {:type value}
    (string? value) {:tag value}
    :else
    ((deref (:fail-var reader-operations))
     "C2-METADATA" source-path value
     {:source-span (:span node)
      :token-id (:open-token node)
      :form-id (:form-id node)
      :raw (:raw node)
      :facts {:metadata-kind (:kind node)}})))

(defn- compatibility-form-attach-metadata
  [{:keys [reader-operations source-path]} metadata target target-node]
  (if (instance? clojure.lang.IObj target)
    (let [reserved-field
          (compatibility-form-reserved-metadata-field metadata)]
      (when reserved-field
        ((deref (:fail-var reader-operations))
         "C2-METADATA" source-path target
         {:source-span (:span target-node)
          :token-id (:open-token target-node)
          :form-id (:form-id target-node)
          :raw (:raw target-node)
          :facts {:metadata-kind :reserved-reader-field
                  :reserved-field reserved-field}}))
      (with-meta target (merge (meta target) metadata)))
    ((deref (:fail-var reader-operations))
     "C2-METADATA" source-path target
     {:source-span (:span target-node)
      :token-id (:open-token target-node)
      :form-id (:form-id target-node)
      :raw (:raw target-node)
      :facts {:target-kind (:kind target-node)}})))

(declare compatibility-form-read-form)

(defn- compatibility-form-read-delimited
  [{:keys [reader-operations source-path source-text line-starts tokens token-count nodes token-id]
    :as context}
   idx collection-kind close-token open-token leading-trivia form-id]
  (loop [idx idx
         child-ids []
         values []]
    (let [[idx between-trivia]
          (compatibility-form-skip-trivia context idx)]
      (if (>= idx token-count)
        (let [eof-span ((deref (:span-var reader-operations))
                        source-path source-text line-starts
                        (count source-text) (count source-text))]
          ((deref (:fail-var reader-operations))
           "STAGE1READER002" source-path nil
           {:source-span eof-span
            :token-id (token-id open-token)
            :form-id form-id
            :raw (:raw open-token)
            :expected close-token
            :facts {:expected-delimiter close-token
                    :open-token
                    (token-id open-token)}}))
        (let [token (tokens idx)]
          (cond
            (and (= :close (:kind token))
                 (= close-token (:lexeme token)))
            (let [span (compatibility-form-combined-span
                        context open-token token)
                  conditional-child?
                  (some #(contains? #{:reader-conditional :reader-splice}
                                    (:kind (@nodes %)))
                        child-ids)
                  splice-child?
                  (some #(= :reader-splice (:kind (@nodes %))) child-ids)
                  raw-value (case collection-kind
                          :list (apply list values)
                          :vector (vec values)
                          :set (if conditional-child?
                                 {:kind :set :entries (vec values)}
                                 (compatibility-form-set-value
                                  context child-ids values))
                          :map (do
                                 (when (and (odd? (count values))
                                            (not splice-child?))
                                   ((deref (:fail-var reader-operations))
                                    "STAGE1READER005" source-path values
                                    {:source-span span
                                     :token-id
                                     (token-id token)
                                     :form-id form-id
                                     :raw (:raw token)
                                     :facts {:entry-count (count values)}}))
                                 (if splice-child?
                                   {:kind :map :entries (vec values)}
                                   (apply hash-map values))))
                  ordered-occurrences
                  (compatibility-form-ordered-occurrences
                   context form-id collection-kind child-ids values)
                  value (compatibility-form-attach-occurrences
                         raw-value form-id ordered-occurrences)
                  node {:form-id form-id
                        :kind collection-kind
                        :collection-kind collection-kind
                        :open-token
                        (token-id open-token)
                        :close-token
                        (token-id token)
                        :children child-ids
                        :ordered-occurrences ordered-occurrences
                        :span span
                        :metadata {}
                        :origin {:kind :source
                                 :reader :stage1-token-parser}
                        :leading-trivia-token-ids leading-trivia
                        :leading-trivia-hash
                        (compatibility-form-trivia-hash
                         context leading-trivia)
                        :trailing-trivia-token-ids between-trivia
                        :trailing-trivia-hash
                        (compatibility-form-trivia-hash
                         context between-trivia)
                        :raw (subs source-text
                                   (get-in open-token [:span :start :char])
                                   (get-in token [:span :end :char]))
                        :value value}]
              (swap! nodes assoc form-id node)
              [value (inc idx) span form-id])

            (= :close (:kind token))
            ((deref (:fail-var reader-operations))
             "STAGE1READER001" source-path (:lexeme token)
             {:source-span (:span token)
              :token-id (token-id token)
              :form-id form-id
              :raw (:raw token)
              :expected close-token
              :actual (:lexeme token)
              :facts {:expected-delimiter close-token
                      :actual-delimiter (:lexeme token)}})

            :else
            (let [[value next-idx _span child-id]
                  (compatibility-form-read-form
                   context idx between-trivia)]
              (recur next-idx
                     (conj child-ids child-id)
                     (conj values value)))))))))

(defn- compatibility-form-read-abbreviation
  [{:keys [reader-operations source-path source-text tokens token-count nodes token-id] :as context}
   idx token leading-trivia form-id]
  (let [abbrev (:abbrev token)
        [metadata-value metadata-end _ metadata-id]
        (when (= :metadata abbrev)
          (let [[child-idx child-trivia]
                (compatibility-form-skip-trivia context (inc idx))]
            (when (>= child-idx token-count)
              ((deref (:fail-var reader-operations))
               "C2-METADATA" source-path abbrev
               {:source-span (:span token)
                :token-id (token-id token)
                :form-id form-id
                :raw (:raw token)
                :facts {:abbreviation abbrev}}))
            (compatibility-form-read-form
             context child-idx child-trivia)))
        next-start (if (= :metadata abbrev)
                     metadata-end
                     (inc idx))
        [child-idx child-trivia]
        (compatibility-form-skip-trivia context next-start)]
    (when (>= child-idx token-count)
      ((deref (:fail-var reader-operations))
       (if (= :metadata abbrev) "C2-METADATA" "C2-ABBREV")
       source-path abbrev
       {:source-span (:span token)
        :token-id (token-id token)
        :form-id form-id
        :raw (:raw token)
        :facts {:abbreviation abbrev}}))
    (let [[child-value next-idx child-span child-id]
          (compatibility-form-read-form context child-idx child-trivia)
          child-node (@nodes child-id)
          metadata-node (when metadata-id (@nodes metadata-id))
          metadata (when metadata-id
                     (compatibility-form-metadata-map
                      context metadata-value metadata-node))
          value (case abbrev
                  :quote (list 'quote child-value)
                  :syntax-quote (list 'syntax-quote child-value)
                  :unquote (list 'unquote child-value)
                  :splice-unquote (list 'splice-unquote child-value)
                  :deref (list 'deref child-value)
                  :metadata (compatibility-form-attach-metadata
                             context metadata child-value child-node))
          span (compatibility-form-combined-span
                context token (tokens (dec next-idx)))
          children (cond-> []
                     metadata-id (conj metadata-id)
                     true (conj child-id))
          ordered-occurrences
          (compatibility-form-ordered-occurrences
           context form-id
           (if metadata-id :metadata-wrapper :abbreviation)
           children
           (cond-> []
             metadata-id (conj metadata-value)
             true (conj child-value)))
          expanded-occurrences
          (when-not (= :metadata abbrev)
            (compatibility-form-generated-abbreviation-occurrences
             form-id abbrev (:span token) child-id child-value child-span
             (:origin child-node)))
          value (if expanded-occurrences
                  (compatibility-form-attach-occurrences
                   value form-id expanded-occurrences)
                  value)
          node {:form-id form-id
                :kind (if (= :metadata abbrev)
                        :metadata-wrapper
                        :abbreviation)
                :abbrev abbrev
                :open-token (token-id token)
                :close-token (:close-token child-node)
                :children children
                :ordered-occurrences ordered-occurrences
                :expanded-occurrences expanded-occurrences
                :span span
                :surface-span (:span token)
                :metadata (or metadata {})
                :origin {:kind :source :reader :stage1-token-parser}
                :generated-origin
                [{:kind :generated
                  :producer :reader-abbreviation
                  :reason abbrev
                  :from (:span token)
                  :child-form-id child-id}]
                :leading-trivia-token-ids leading-trivia
                :leading-trivia-hash
                (compatibility-form-trivia-hash context leading-trivia)
                :raw (subs source-text
                           (get-in token [:span :start :char])
                           (get-in child-span [:end :char]))
                :expanded-form value
                :value value}]
      (swap! nodes assoc form-id node)
      [value next-idx span form-id])))

(defn- compatibility-form-read-tagged
  [{:keys [reader-operations source-path source-text tokens token-count nodes token-id] :as context}
   idx token leading-trivia form-id]
  (let [[child-idx child-trivia]
        (compatibility-form-skip-trivia context (inc idx))]
    (when (>= child-idx token-count)
      ((deref (:fail-var reader-operations))
       "STAGE1READER004" source-path (:raw token)
       {:source-span (:span token)
        :token-id (token-id token)
        :form-id form-id
        :raw (:raw token)
        :extension-tag (:tag token)}))
    (let [[child-value next-idx child-span child-id]
          (compatibility-form-read-form context child-idx child-trivia)
          child-node (@nodes child-id)
          raw (str (:raw token) " " (pr-str child-value))
          value (try
                  ((deref (:read-tagged-var reader-operations)) raw)
                  (catch Exception ex
                    ((deref (:fail-var reader-operations))
                     "STAGE1READER004" source-path raw
                     {:source-span (:span token)
                      :token-id (token-id token)
                      :form-id form-id
                      :raw raw
                      :extension-tag (:tag token)
                      :cause-message (.getMessage ex)})))
          span (compatibility-form-combined-span
                context token (tokens (dec next-idx)))
          node {:form-id form-id
                :kind :tagged-literal
                :tag (:tag token)
                :open-token (token-id token)
                :close-token (:close-token child-node)
                :children [child-id]
                :ordered-occurrences
                (compatibility-form-ordered-occurrences
                 context form-id :tagged-literal [child-id] [child-value])
                :span span
                :metadata {}
                :origin {:kind :source :reader :stage1-token-parser}
                :leading-trivia-token-ids leading-trivia
                :leading-trivia-hash
                (compatibility-form-trivia-hash context leading-trivia)
                :raw (subs source-text
                           (get-in token [:span :start :char])
                           (get-in child-span [:end :char]))
                :value value}]
      (swap! nodes assoc form-id node)
      [value next-idx span form-id])))

(defn- compatibility-form-read-conditional
  [{:keys [reader-operations source-path source-text tokens nodes token-id] :as context}
   idx token leading-trivia form-id]
  (let [[child-idx child-trivia]
        (compatibility-form-skip-trivia context (inc idx))]
    (when (>= child-idx (:token-count context))
      ((deref (:fail-var reader-operations))
       "RC-PAIRS" source-path nil
       {:source-span (:span token)
        :token-id (token-id token)
        :form-id form-id
        :raw (:raw token)
        :facts {:expected :conditional-argument-list}}))
    (let [[argument-value next-idx argument-span argument-id]
          (compatibility-form-read-form context child-idx child-trivia)
          argument-node (@nodes argument-id)
          kind (if (= :reader-splice-open (:kind token))
                 :reader-splice
                 :reader-conditional)
          span (compatibility-form-combined-span
                context token (tokens (dec next-idx)))
          value {:kind kind :arguments argument-value}
          node {:form-id form-id
                :kind kind
                :open-token (token-id token)
                :close-token (:close-token argument-node)
                :children [argument-id]
                :ordered-occurrences
                (compatibility-form-ordered-occurrences
                 context form-id kind [argument-id] [argument-value])
                :span span
                :metadata {}
                :origin {:kind :source :reader :stage1-token-parser}
                :leading-trivia-token-ids leading-trivia
                :leading-trivia-hash
                (compatibility-form-trivia-hash context leading-trivia)
                :raw (subs source-text
                           (get-in token [:span :start :char])
                           (get-in argument-span [:end :char]))
                :value value}]
      (swap! nodes assoc form-id node)
      [value next-idx span form-id])))

(defn- compatibility-form-read-literal
  [{:keys [nodes token-id] :as context} idx token leading-trivia form-id]
  (let [value (compatibility-form-parse-token-literal context token)
        span (:span token)
        node {:form-id form-id
              :kind (:kind token)
              :open-token (token-id token)
              :close-token (token-id token)
              :token-id (token-id token)
              :children []
              :ordered-occurrences []
              :span span
              :metadata {}
              :origin {:kind :source :reader :stage1-token-parser}
              :leading-trivia-token-ids leading-trivia
              :leading-trivia-hash
              (compatibility-form-trivia-hash context leading-trivia)
              :raw (:raw token)
              :value value}]
    (swap! nodes assoc form-id node)
    [value (inc idx) span form-id]))

(defn- compatibility-form-read-form
  [{:keys [reader-operations source-path tokens token-count token-id] :as context}
   idx leading-trivia]
  (when (>= idx token-count)
    ((deref (:fail-var reader-operations)) "STAGE1READER002" source-path nil
                         {:source-span {:source source-path}
                          :expected :form}))
  (let [token (tokens idx)
        form-id (compatibility-form-new-form-id context)]
    (case (:kind token)
      :close
      ((deref (:fail-var reader-operations))
       "STAGE1READER001" source-path (:lexeme token)
       {:source-span (:span token)
        :token-id (token-id token)
        :form-id form-id
        :raw (:raw token)
        :actual (:lexeme token)
        :facts {:actual-delimiter (:lexeme token)}})

      :list-open
      (compatibility-form-read-delimited
       context (inc idx) :list (:close-token token)
       token leading-trivia form-id)

      :vector-open
      (compatibility-form-read-delimited
       context (inc idx) :vector (:close-token token)
       token leading-trivia form-id)

      :map-open
      (compatibility-form-read-delimited
       context (inc idx) :map (:close-token token)
       token leading-trivia form-id)

      :set-open
      (compatibility-form-read-delimited
       context (inc idx) :set (:close-token token)
       token leading-trivia form-id)

      :abbreviation
      (compatibility-form-read-abbreviation
       context idx token leading-trivia form-id)

      :tag
      (compatibility-form-read-tagged
       context idx token leading-trivia form-id)

      :reader-conditional-open
      (compatibility-form-read-conditional
       context idx token leading-trivia form-id)

      :reader-splice-open
      (compatibility-form-read-conditional
       context idx token leading-trivia form-id)

      (compatibility-form-read-literal
       context idx token leading-trivia form-id))))

(defn- compatibility-form-products
  [{:keys [reader-operations token-count nodes form-order] :as context}]
  (loop [idx 0
         form-index 0
         root-ids []
         records []]
    (let [[idx leading-trivia]
          (compatibility-form-skip-trivia context idx)]
      (if (>= idx token-count)
        (let [raw-tree (mapv @nodes @form-order)
              parent-by-child
              (reduce (fn [parents parent]
                        (reduce #(assoc %1 %2 (:form-id parent))
                                parents
                                (:children parent)))
                      {}
                      raw-tree)
              form-tree
              (mapv #(assoc % :parent-form-id
                            (get parent-by-child (:form-id %)))
                    raw-tree)
              node-by-id (into {} (map (juxt :form-id identity)
                                       form-tree))
              records
              (mapv (fn [record]
                      (assoc record
                             :kind (:kind (node-by-id (:form-id record)))
                             :parent-form-id nil))
                    records)]
          {:records records
           :form-tree form-tree
           :root-form-ids root-ids
           :parsed-values (mapv :form records)})
        (let [[form next-idx span form-id]
              (compatibility-form-read-form context idx leading-trivia)]
          (recur next-idx
                 (inc form-index)
                 (conj root-ids form-id)
                 (conj records
                       {:form form
                        :kind ((deref (:form-kind-var reader-operations)) form)
                        :form-id form-id
                        :span (assoc span :form-index form-index)})))))))

(defn build-compatibility-forms
  "Build hosted form products from explicit native tokens and late owner Vars.

  Existing joins check consistency; they authenticate no input or owner."
  [source-path source-text table token-stream operations]
  (compatibility-form-products
   (compatibility-form-products-context
    (select-keys operations
                 [:digest-var :pipeline-fail-var :line-starts-var :token-index-var
                  :span-var :canonical-hash-var :decode-atom-var :fail-var
                  :read-tagged-var :form-kind-var])
    source-path source-text table token-stream)))

(defn classify-compatibility-token
  [starts-with-var token]
  (let [host-suffix? *stage0-host-numeric-literals?*]
    (cond
      (= token "nil") :nil
      (= token "true") :boolean
      (= token "false") :boolean
      ((deref starts-with-var) token ":") :keyword
      (or (re-matches #"[+-]?(?:0[xX][0-9A-Fa-f]+|0[bB][01]+|[0-9]+)" token)
          (and host-suffix? (re-matches #"[+-]?[0-9]+N" token)))
      :integer
      (re-matches #"[+-]?[0-9]+/[0-9]+" token) :ratio
      (or
       (re-matches #"[+-]?(?:(?:(?:[0-9]+\.[0-9]*)|(?:[0-9]*\.[0-9]+))(?:[eE][+-]?[0-9]+)?|(?:[0-9]+[eE][+-]?[0-9]+))" token)
       (and host-suffix?
            (re-matches #"[+-]?(?:(?:[0-9]+(?:\.[0-9]*)?|(?:[0-9]*\.[0-9]+))(?:[eE][+-]?[0-9]+)?)M" token)))
      :decimal
      (re-find #"^[+-]?[0-9]" token) :malformed-number
      :else :symbol)))

(defn reject-compatibility-numeric!
  [fail-var source-path raw span token-id cause]
  ((deref fail-var)
   "STAGE1READER007" source-path raw
   {:source-span span
    :token-id token-id
    :raw raw
    :cause-message cause
    :facts {:literal-kind :numeric
            :raw-spelling raw}}))


(defn decode-compatibility-atom
  [{:keys [starts-with-var split-var malformed-numeric-var]} source-path kind raw span token-id]
  (try
    (case kind
      :nil nil
      :boolean (= "true" raw)
      :keyword (keyword (subs raw 1))
      :integer
      (let [numeric-raw (if (and *stage0-host-numeric-literals?*
                                 (.endsWith ^String raw "N"))
                          (subs raw 0 (dec (count raw)))
                          raw)
            negative? ((deref starts-with-var) numeric-raw "-")
            positive? ((deref starts-with-var) numeric-raw "+")
            unsigned (if (or negative? positive?) (subs numeric-raw 1) numeric-raw)
            [radix digits] (cond
                             (re-find #"^0[xX]" unsigned)
                             [16 (subs unsigned 2)]
                             (re-find #"^0[bB]" unsigned)
                             [2 (subs unsigned 2)]
                             :else [10 unsigned])
            value (bigint (java.math.BigInteger. digits radix))]
        (if negative? (- value) value))
      :ratio
      (let [[numerator-spelling denominator-spelling] ((deref split-var) raw #"/" 2)
            numerator (bigint numerator-spelling)
            denominator (bigint denominator-spelling)]
        (if (zero? denominator)
          {:artifact :uniform/deferred-ratio-literal
           :kind :ratio
           :raw raw
           :numerator-spelling numerator-spelling
           :denominator-spelling denominator-spelling
           :numerator numerator
           :denominator denominator
           :semantic-validation :deferred
           :reason :zero-denominator}
          (/ numerator denominator)))
      :decimal (if (and *stage0-host-numeric-literals?*
                        (.endsWith ^String raw "M"))
                 (bigdec (subs raw 0 (dec (count raw))))
                 (Double/parseDouble raw))
      :malformed-number
      ((deref malformed-numeric-var)
       source-path raw span token-id
       "numeric lexeme does not match a declared Uniform numeric shape")
      :symbol (symbol raw)
      raw)
    (catch NumberFormatException ex
      ((deref malformed-numeric-var) source-path raw span token-id
                                        (.getMessage ex)))
    (catch ArithmeticException ex
      ((deref malformed-numeric-var) source-path raw span token-id
                                        (.getMessage ex)))))


(defn decode-compatibility-string
  [read-string-var fail-var source-path raw span token-id]
  (try
    (binding [*read-eval* false]
      ((deref read-string-var) raw))
    (catch Exception ex
      ((deref fail-var) "STAGE1READER003" source-path raw
                           {:source-span span
                            :token-id token-id
                            :raw raw
                            :cause-message (.getMessage ex)}))))


(defn decode-compatibility-character
  [read-string-var fail-var source-path raw span token-id]
  (try
    (let [value (binding [*read-eval* false]
                  ((deref read-string-var) raw))]
      (when-not (char? value)
        (throw (ex-info "reader character token did not decode to a character"
                        {:raw raw})))
      value)
    (catch Exception ex
      ((deref fail-var) "STAGE1READER003" source-path raw
                           {:source-span span
                            :token-id token-id
                            :raw raw
                            :cause-message (.getMessage ex)}))))
(defn parse-compatibility-records
  [source-path ^String source-text table
   {:keys [line-starts-var line-terminator-var fail-var span-var starts-with-var form-kind-var]}]
  (let [line-starts ((deref line-starts-var) source-text)
        whitespace (set (:whitespace table))
        delimiters (:delimiters table)
        dispatch (:dispatch table)
        comment-marker (:line-comment table)
        string-delimiter (:string-delimiter table)
        source-length (count source-text)]
    (letfn [(char-string [idx]
              (str (.charAt source-text idx)))
            (ignored? [idx]
              (and (< idx source-length)
                   (contains? whitespace (char-string idx))))
            (comment? [idx]
              (and (< idx source-length)
                   (= comment-marker (char-string idx))))
            (skip-ignored [idx]
              (loop [idx idx]
                (cond
                  (>= idx source-length) idx
                  (ignored? idx) (recur (inc idx))
                  (comment? idx) (recur (loop [j idx]
                                          (if (and (< j source-length)
                                                   (not ((deref line-terminator-var)
                                                         (.charAt source-text j))))
                                            (recur (inc j))
                                            j)))
                  :else idx)))
            (close-token? [idx close-token]
              (and (< idx source-length)
                   (= close-token (char-string idx))))
            (unexpected-close? [idx]
              (and (< idx source-length)
                   (= :close (get-in delimiters [(char-string idx) :kind]))))
            (read-string-literal [idx]
              (let [start idx
                    builder (StringBuilder.)]
                (loop [idx (inc idx)]
                  (cond
                    (>= idx source-length)
                    ((deref fail-var) "STAGE1READER003" source-path nil
                                         {:source-span
                                          ((deref span-var) source-path
                                                              source-text
                                                              line-starts
                                                              start idx)})

                    (= string-delimiter (char-string idx))
                    [(.toString builder)
                     (inc idx)
                     ((deref span-var) source-path source-text
                                         line-starts start (inc idx))]

                    (= \\ (.charAt source-text idx))
                    (if (< (inc idx) source-length)
                      (do
                        (.append builder (.charAt source-text (inc idx)))
                        (recur (+ idx 2)))
                      ((deref fail-var) "STAGE1READER003" source-path nil
                                           {:source-span
                                            ((deref span-var) source-path
                                                                source-text
                                                                line-starts
                                                                start idx)}))

                    :else
                    (do
                      (.append builder (.charAt source-text idx))
                      (recur (inc idx)))))))
            (atom-end [idx]
              (loop [idx idx]
                (if (or (>= idx source-length)
                        (ignored? idx)
                        (comment? idx)
                        (contains? delimiters (char-string idx))
                        (contains? dispatch (char-string idx)))
                  idx
                  (recur (inc idx)))))
            (parse-atom [token]
              (cond
                (= token "nil") nil
                (= token "true") true
                (= token "false") false
                ((deref starts-with-var) token ":") (keyword (subs token 1))
                (re-matches #"-?[0-9]+" token) (Long/parseLong token)
                :else (symbol token)))
            (read-atom [idx]
              (let [start idx
                    end (atom-end idx)
                    token (subs source-text start end)]
                [(parse-atom token)
                 end
                 ((deref span-var) source-path source-text
                                     line-starts start end)]))
            (read-delimited [idx collection-kind close-token]
              (let [start idx]
                (loop [idx (inc idx)
                       values []]
                  (let [idx (skip-ignored idx)]
                    (cond
                      (>= idx source-length)
                      ((deref fail-var) "STAGE1READER002" source-path nil
                                           {:source-span
                                            ((deref span-var) source-path
                                                                source-text
                                                                line-starts
                                                                start idx)
                                            :expected close-token})

                      (close-token? idx close-token)
                      (let [end (inc idx)
                            conditional-child? (some #(and (map? %)
                                                           (contains? #{:reader-conditional
                                                                        :reader-splice}
                                                                      (:kind %)))
                                                     values)
                            splice-child? (some #(and (map? %)
                                                      (= :reader-splice (:kind %)))
                                                values)
                            value (case collection-kind
                                    :list (apply list values)
                                    :vector (vec values)
                                    :set (if conditional-child?
                                           {:kind :set :entries (vec values)}
                                           (set values))
                                    :map (do
                                           (when (and (odd? (count values))
                                                      (not splice-child?))
                                             ((deref fail-var)
                                              "STAGE1READER005" source-path values
                                              {:source-span
                                               ((deref span-var)
                                                source-path source-text
                                                line-starts start end)}))
                                           (if (or conditional-child?
                                                   (odd? (count values)))
                                             {:kind :map :entries (vec values)}
                                             (apply hash-map values))))]
                        [value
                         end
                         ((deref span-var) source-path source-text
                                             line-starts start end)])

                      :else
                      (let [[value next-idx _span] (read-form idx)]
                        (recur next-idx (conj values value))))))))
            (read-dispatch [idx]
              (let [dispatch-token (char-string idx)
                    next-token (when (< (inc idx) source-length)
                                 (char-string (inc idx)))
                    dispatch-entry (get-in dispatch [dispatch-token next-token])
                    splice-token (:splice-marker dispatch-entry)
                    splice? (and splice-token
                                 (< (+ idx 2) source-length)
                                 (= splice-token (char-string (+ idx 2))))]
                (if (= :set-open (:kind dispatch-entry))
                  (let [[value next-idx span]
                        (read-delimited (inc idx) :set (:closes dispatch-entry))]
                    [value next-idx (assoc span :dispatch dispatch-token)])
                  (if (= :reader-conditional-open (:kind dispatch-entry))
                    (let [argument-start (+ idx (if splice? 3 2))
                          argument-start (skip-ignored argument-start)]
                      (when (>= argument-start source-length)
                        ((deref fail-var) "RC-PAIRS" source-path nil
                         {:source-span ((deref span-var) source-path source-text
                                                        line-starts idx argument-start)
                          :facts {:expected :conditional-argument}}))
                      (let [[argument next-idx _span] (read-form argument-start)
                            kind (if splice? :reader-splice :reader-conditional)]
                        [{:kind kind :arguments argument}
                         next-idx
                         ((deref span-var) source-path source-text
                                           line-starts idx next-idx)]))
                    ((deref fail-var) "STAGE1READER004" source-path dispatch-token
                                       {:source-span
                                        ((deref span-var) source-path
                                                            source-text
                                                            line-starts
                                                            idx
                                                            (min source-length
                                                                 (+ idx 2)))})))))
            (read-form [idx]
              (let [idx (skip-ignored idx)]
                (when (>= idx source-length)
                  ((deref fail-var) "STAGE1READER002" source-path nil
                                       {:source-span
                                        ((deref span-var) source-path
                                                            source-text
                                                            line-starts
                                                            idx idx)}))
                (let [token (char-string idx)
                      delimiter (get delimiters token)]
                  (cond
                    (unexpected-close? idx)
                    ((deref fail-var) "STAGE1READER001" source-path token
                                         {:source-span
                                          ((deref span-var) source-path
                                                              source-text
                                                              line-starts
                                                              idx (inc idx))})

                    (= string-delimiter token)
                    (read-string-literal idx)

                    (= :list-open (:kind delimiter))
                    (read-delimited idx :list (:closes delimiter))

                    (= :vector-open (:kind delimiter))
                    (read-delimited idx :vector (:closes delimiter))

                    (= :map-open (:kind delimiter))
                    (read-delimited idx :map (:closes delimiter))

                    (contains? dispatch token)
                    (read-dispatch idx)

                    :else
                    (read-atom idx)))))]
      (loop [idx 0
             form-index 0
             records []]
        (let [idx (skip-ignored idx)]
          (if (>= idx source-length)
            records
            (let [[form next-idx span] (read-form idx)]
              (recur next-idx
                     (inc form-index)
                     (conj records
                           {:form form
                            :kind ((deref form-kind-var) form)
                            :span (assoc span :form-index form-index)})))))))))

(doseq
 [name (keys (:public-api namespace-contract))
  :let [operation (get (ns-interns *ns*) name)]]
  (alter-meta! operation assoc :uniform/namespace-contract namespace-contract))
