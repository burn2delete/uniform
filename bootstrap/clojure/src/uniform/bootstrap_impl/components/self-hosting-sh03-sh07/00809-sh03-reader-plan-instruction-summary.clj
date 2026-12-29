

(defn sh03-reader-plan-instruction-summary
  [source-path functions]
  (loop [pending
         (reduce
          (fn [tasks [_ function]]
            (into tasks (map #(vector % 1) (:instructions function))))
          [] functions)
         summary {}
         builtins #{}
         observed-nodes 0
         observed-depth 0]
    (if (empty? pending)
      {:instruction-summary summary
       :builtin-functions builtins
       :observed-nodes observed-nodes
       :observed-depth observed-depth}
      (let [[instruction depth] (peek pending)
            pending (pop pending)
            op (:op instruction)
            children
            (case op
              (:literal :quote :local) []
              (:vector-literal :set-literal) (:items instruction)
              :map-literal
              (mapcat (juxt :key :value) (:entries instruction))
              :do (:body instruction)
              :if [(:test instruction) (:then instruction) (:else instruction)]
              (:let :loop)
              (concat (map :expr (:bindings instruction))
                      (:body instruction))
              :recur (:args instruction)
              (:builtin-call :function-call) (:args instruction)
              [])]
        (recur
         (into pending (map #(vector % (inc depth)) children))
         (update summary op (fnil inc 0))
         (cond-> builtins (= :builtin-call op)
           (conj (:function instruction)))
         (inc observed-nodes)
         (max observed-depth depth))))))

(defn- sh03-reader-plan-hash-operations []
  [reader-canonical-hash reader-canonical-value sha256-hex digest/sha256-hex
   c2-artifact-identity/reader-canonical-hash c2-artifact-identity/reader-canonical-value
   uniform.c2-artifact-identity.canonical/reader-canonical-hash
   uniform.c2-artifact-identity.canonical/reader-canonical-value
   digest/sha256-output-hex])

(def ^:private sh03-reader-default-plan-hash-operations
  (sh03-reader-plan-hash-operations))

(defn- sh03-reader-trusted-plan-hash [value]
  (if (and (not *c2-artifact-identity-leaf-call?*)
           (every? true? (map identical? sh03-reader-default-plan-hash-operations
                              (sh03-reader-plan-hash-operations))))
    (uniform.c2-artifact-identity.canonical/stream-reader-canonical-hash
     digest/sha256-output-hex value)
    (reader-canonical-hash value)))

(defn sh03-reader-build-plan!
  [request-source {:keys [source-path bytes source-byte-count
                          source-content-hash]}]
  (let [source-text
        (sh03-reader-strict-source-text!
         request-source source-path bytes)
        macro-artifact (macro-source-artifact source-path source-text)
        module-base (assoc (:module macro-artifact)
                           :forms (:expanded-forms macro-artifact))
        all-functions (stage0-function-table module-base)
        selected-functions
        (into
         (sorted-map)
         (filter (fn [[function-name _]]
                   (or (str/starts-with? (name function-name)
                                         sh03-reader-function-prefix)
                       (contains? '#{reader-resource-forms reader-prepare-resources
                                      reader-verify-resource-preparation reader-resource-policy
                                      reader-resource-returns-valid? reader-complete-resources
                                      reader-verify-resource-result}
                                  function-name))))
         all-functions)
        module (assoc module-base :function-table selected-functions)
        emitter-binding
        (c-backend-stage2-plan-emitter-source-rule! source-path :jvm)
        emitter
        (p15-s23-stage2-compiler-artifact-augmented-emitter
         (:emitter emitter-binding))
        functions
        (into
         (sorted-map)
         (map
          (fn [[name definition]]
            [name
             (select-keys
              (p15-s23-stage2-seed-compile-function
               emitter module definition)
              sh03-reader-function-keys)]))
         selected-functions)
        audit (sh03-reader-plan-instruction-summary source-path functions)
        plan-base
        (uniform.reader/strip-reader-internal-metadata
         {:kind :uniform/stage2-compiler-artifact-plan
         :compiler-artifact-plan? true
         :entrypoint sh03-reader-entrypoint
         :source {:sha256 source-content-hash
                  :byte-count source-byte-count}
         :compiler
         {:owner :uniform-source
          :stage :p15-s23-stage2-expression-lowering
          :compiled-by :clojure-stage0-seed
          :executed-by :clojure-stage2-generic-rule-runner
          :emitter-source-content-hash
          p15-s23-stage2-compiler-artifact-expected-source-content-hash
          :emitter-semantic-hash
          p15-s23-stage2-compiler-artifact-expected-semantic-hash
          :emitter-source-rule-hash (:source-rule-hash emitter-binding)
          :generic-bridge-residual? true
          :self-hosted? false}
         :module (select-keys module
                              [:module :profile :target :effects
                               :capabilities :exports :safety])
         :functions functions
         :instruction-summary (:instruction-summary audit)
         :effect-summary {:declared (:effects module)
                          :inferred #{}
                          :capabilities (:capabilities module)}
         :sh03-reader
         {:slice :SH-03
          :source-language :uniform
          :entrypoint sh03-reader-entrypoint
          :verifier sh03-reader-verifier
          :target-source-reread? false
          :clojure-seed-boundary? true
          :self-hosted? false}})
        plan (assoc plan-base :plan-id (sh03-reader-trusted-plan-hash plan-base))]
    {:plan plan
     :source-path source-path
     :source-byte-count source-byte-count
     :source-content-hash source-content-hash
     :builtin-functions (:builtin-functions audit)}))

(defn- sh03-reader-compute-plan-identities
  [plan hash-value]
  (let [functions (:functions plan)
        function-names (vec (sort-by str (keys functions)))
        function-shapes
        (into (sorted-map)
              (map (fn [[name function]]
                     [name (select-keys function [:arity :params])]))
              functions)
        audit
        (sh03-reader-plan-instruction-summary
         "<sh03-reader-plan>" functions)]
    {:plan-semantic-hash
     (hash-value (dissoc plan :plan-id))
     :functions-semantic-hash (hash-value functions)
     :function-count (count functions)
     :function-names-hash (hash-value function-names)
     :function-shapes-hash (hash-value function-shapes)
     :entrypoint-semantic-hash
     (hash-value (get functions sh03-reader-entrypoint))
     :verifier-semantic-hash
     (hash-value (get functions sh03-reader-verifier))
     :builtin-functions-hash
     (hash-value
      (vec (sort-by str (:builtin-functions audit))))
     :instruction-summary (:instruction-summary audit)
     :observed-instruction-nodes (:observed-nodes audit)
     :observed-instruction-depth (:observed-depth audit)}))

(defn sh03-reader-plan-identities [plan]
  (sh03-reader-compute-plan-identities plan reader-canonical-hash))

(defn sh03-reader-plan-task
  [instruction locals target tail? depth]
  {:instruction instruction :locals locals :target target
   :tail? tail? :depth depth})

(defn sh03-reader-plan-sequence-tasks
  [instructions locals target tail? depth]
  (let [instructions (vec instructions)
        last-index (dec (count instructions))]
    (mapv (fn [index instruction]
            (sh03-reader-plan-task
             instruction locals target
             (and tail? (= index last-index)) (inc depth)))
          (range) instructions)))
