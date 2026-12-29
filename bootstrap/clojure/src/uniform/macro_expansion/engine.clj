(ns uniform.macro-expansion.engine
  (:require [uniform.digest :as digest]
            [uniform.macro-expansion.collection :as collection]
            [uniform.macro-expansion.operations :as operations]
            [uniform.macro-expansion.policy :as policy]))

(defn- expansion-digests [input output ops]
  (let [hash-operation (operations/operation ops :sha256-hex digest/sha256-hex)
        hash (if (var? hash-operation) @hash-operation hash-operation)
        stable-source-str (fn [form]
                            (binding [*print-meta* false *print-readably* true
                                      *print-length* nil *print-level* nil
                                      *print-namespace-maps* false *print-dup* false]
                              (pr-str form)))]
    ;; These two trace fields retain the hosted C4 digest contract. Ordered
    ;; syntax identity is recorded independently in the occurrence stream.
    {:input-hash (str "sha256:" (hash (stable-source-str input)))
     :output-hash (str "sha256:" (hash (stable-source-str output)))}))

(defn- canonical-expansion-digests [input output]
  (let [stable-source-str (fn [form]
                            (binding [*print-meta* false *print-readably* true
                                      *print-length* nil *print-level* nil
                                      *print-namespace-maps* false *print-dup* false]
                              (pr-str form)))]
    {:input-hash (str "sha256:" (digest/sha256-hex (stable-source-str input)))
     :output-hash (str "sha256:" (digest/sha256-hex (stable-source-str output)))}))

(def ^:private ^:dynamic *expansion-digest-context* nil)

(defn- expansion-digest-context [input output ops]
  (let [hash-operation (operations/operation ops :sha256-hex digest/sha256-hex)]
    {:input input :output output
     :hash-op (if (var? hash-operation) @hash-operation hash-operation)
     :digests (volatile! nil)}))

(defn- expansion-digests-for-context [input output ops]
  (let [hash-operation (operations/operation ops :sha256-hex digest/sha256-hex)
        hash-op (if (var? hash-operation) @hash-operation hash-operation)
        context *expansion-digest-context*]
    (if (and (map? context) (= input (:input context)) (= output (:output context))
             (identical? hash-op (:hash-op context)))
      (or @(:digests context)
          (let [digests (expansion-digests input output ops)]
            (vreset! (:digests context) digests) digests))
      (expansion-digests input output ops))))

(defn- generated-origin-with-digests [macro syntax digests]
  (when-not (:omit-generated-origin? macro)
    [{:from (:span syntax) :macro (:identity macro)
      :macro-version (:version macro) :definition-span (:source-span macro)
      :input-hash (:input-hash digests) :output-hash (:output-hash digests)}]))

(defn generated-origin [macro syntax input output ops]
  (when-not (:omit-generated-origin? macro)
    (generated-origin-with-digests macro syntax
                                   (expansion-digests-for-context input output ops))))

(defn macro-call [registry form]
  (when (seq? form) (get registry (first form))))

(defn- macro-arguments [syntax form ops]
  (let [edges (collection/children
               form (:syntax-id syntax) (:span syntax) (:origin syntax)
               (fn [id message data] (operations/fail! ops id message data)))
        argument-edges (vec (rest edges))]
    (with-meta (mapv :value argument-edges)
      {collection/macro-argument-occurrences-key argument-edges})))

(declare expand-syntax-object)

(defn- fail! [ops id message data]
  (operations/fail! ops id message data))

(defn- child-syntax [syntax form]
  (let [edge (:current-edge syntax)
        parent-id (:syntax-id syntax)
        path (vec (:expansion-path syntax))
        child-id (or (:expanded-node-id edge)
                     (if (seq path)
                       (collection/generated-node-id parent-id (:ordinal edge)
                                                     (:form-id edge) path)
                       (:form-id edge))
                     [:child parent-id (:ordinal edge)])]
    (-> syntax
        (dissoc :current-edge)
        (assoc :form form :syntax-id child-id
               :source-form-id (or (:source-form-id edge) (:form-id edge) child-id)
               :span (or (:span edge) (:span syntax))
               :origin (or (:origin edge) (:origin syntax))
               :expansion-path (or (:expansion-path edge) path)
               :direct-expansion-id (or (:direct-expansion-id edge)
                                        (:direct-expansion-id syntax))))))

(defn expand-child-form [registry module syntax form trace depth ops]
  (let [expand-syntax (operations/operation
                       ops :expand-syntax-object
                       (fn [r m syn tr d] (expand-syntax-object r m syn tr d ops)))
        expanded (expand-syntax registry module (child-syntax syntax form) trace depth)
        holder (:child-result-holder syntax)]
    (when (instance? clojure.lang.Volatile holder) (vreset! holder expanded))
    (collection/attach-node-id (:form expanded) (:syntax-id expanded))))

(defn expand-form-children [registry module syntax form trace depth ops]
  (let [expand-child (operations/operation
                      ops :expand-child-form
                      (fn [r m syn value tr d]
                        (expand-child-form r m syn value tr d ops)))
        kind (cond (seq? form) :list (vector? form) :vector
                   (map? form) :map (set? form) :set :else nil)]
    (if-not kind
      form
      (let [parent-id (or (:syntax-id syntax) (collection/node-id form nil))
            fail (fn [id message data] (fail! ops id message data))
            edges (collection/children form parent-id (:span syntax)
                                       (:origin syntax) fail)
            path (vec (:expansion-path syntax))
            direct (:direct-expansion-id syntax)
            expanded-edges
            (mapv (fn [ordinal edge]
                    (let [source-id (or (:source-form-id edge) (:form-id edge))
                          child-id (if direct
                                     (collection/generated-node-id parent-id ordinal source-id path)
                                     (or (:expanded-node-id edge) (:form-id edge)
                                         (collection/generated-node-id parent-id ordinal source-id path)))
                          edge (assoc edge :ordinal ordinal
                                      :occurrence-id [parent-id ordinal]
                                      :expanded-node-id child-id :child-form-id child-id
                                      :source-form-id source-id
                                      :direct-expansion-id direct
                                      :expansion-path path
                                      :origins (vec (distinct
                                                     (concat (:generated-origin syntax)
                                                             (:origins edge)
                                                             (when (and (not (seq (:origins edge)))
                                                                        (:origin edge))
                                                               [(:origin edge)])))))
                          holder (volatile! nil)
                          value (expand-child registry module
                                              (assoc syntax :current-edge edge
                                                            :child-result-holder holder)
                                              (:value edge) trace depth)
                          child-result @holder
                          actual-id (or (:syntax-id child-result)
                                        (collection/node-id value child-id))]
                      (cond-> (assoc edge :value value :expanded-node-id actual-id
                                     :child-form-id actual-id
                                     :expansion-path (vec (or (:expansion-path child-result) path))
                                     :direct-expansion-id (or (:direct-expansion-id child-result) direct))
                        child-result
                        (assoc :origins
                               (vec (distinct
                                     (concat
                                      (or (seq (:generated-origin child-result))
                                          (seq (:generated-origin syntax)))
                                      (or (seq (:origins edge))
                                          (when-let [origin (:origin edge)] [origin])))))
                               :origin (or (:origin child-result) (:origin edge))
                               :span (or (:span child-result) (:span edge))))))
                  (range) edges)
            expanded (collection/materialize kind expanded-edges)
            expanded (collection/attach-node-id expanded parent-id)
            inherited-meta (select-keys (meta form) [:type :tag])]
        (if (seq inherited-meta)
          (with-meta expanded (merge (meta expanded) inherited-meta))
          expanded)))))

(defn- trace-record-with-digests [module macro syntax generated-origin depth digests expansion-id]
  {:expansion-id expansion-id
   :parent-expansion-id (peek (:expansion-path syntax))
   :macro (:identity macro) :macro-version (:version macro)
   :macro-namespace (:macro-namespace macro)
   :definition-span (:source-span macro)
   :caller-namespace (:namespace syntax) :caller-profile (:profile syntax)
   :depth depth :call-span (:span syntax) :input-syntax-id (:syntax-id syntax)
   :input-hash (:input-hash digests) :output-hash (:output-hash digests)
   :build-effects (vec (sort-by str (or (:uses-build-effects macro)
                                        (:build-effects macro) #{})))
   :generated-origin generated-origin
   :generated-spans [(str "generated:" (:identity macro) ":"
                          (get-in syntax [:span :form-index]))]
   :hygiene-policy (:hygiene-policy macro) :hygiene-marks (:hygiene syntax)
   :metadata (:metadata syntax) :diagnostics []})

(defn trace-record [module macro syntax input output generated-origin depth ops]
  (let [expansion-id (collection/expansion-id (peek (:expansion-path syntax))
                                              (:syntax-id syntax) (:identity macro)
                                              (:version macro))]
    (trace-record-with-digests module macro syntax generated-origin depth
                               (expansion-digests-for-context input output ops)
                               expansion-id)))

(defn distinct-by-pr-str [values]
  (vec (vals (reduce (fn [acc value] (assoc acc (pr-str value) value)) {} values))))

(defn expand-syntax-object [registry module initial-syntax trace initial-depth ops]
  (let [form-op (operations/operation ops :form-op? operations/form-op?)
        macro-call-op (operations/operation ops :macro-call macro-call)
        expand-macro (operations/operation ops :expand-macro-form
                                           (fn [m mac args span]
                                             (policy/expand-macro-form m mac args span ops)))
        origin-record-op (get ops :expansion-generated-origin)
        trace-record-op (get ops :expansion-trace-record)
        expand-children (operations/operation ops :expand-form-children
                                              (fn [r m syn value tr depth]
                                                (expand-form-children r m syn value tr depth ops)))]
    (loop [syntax initial-syntax depth initial-depth seen-inputs #{}]
      (let [form (:form syntax)]
        (cond
          (form-op 'defmacro form) (assoc syntax :phase :macro-definition)

          ;; Quoted data is inert. It is checked below, but macro calls inside
          ;; the datum are never expanded.
          (form-op 'quote form)
          (let [rekeyed (collection/rekey-subtree
                         form (:syntax-id syntax) (:span syntax) (:origin syntax)
                         (:expansion-path syntax) (:direct-expansion-id syntax)
                         (fn [id message data] (fail! ops id message data)))]
            (assoc syntax :form rekeyed :phase :macro-expanded))

          (macro-call-op registry form)
          (let [input-key (collection/canonical-syntax-form form)]
            (when (contains? seen-inputs input-key)
              (fail! ops "L4-EXPANSION-DEPTH"
                     "macro expansion repeated a non-progressing form"
                     {:source-span (:span syntax) :form form :depth depth
                      :reason :recursive-expansion-cycle}))
            (let [macro (macro-call-op registry form)
                  input form output (expand-macro module macro (macro-arguments syntax form ops)
                                                  (:span syntax))
                  expansion-id (collection/expansion-id (peek (:expansion-path syntax))
                                                        (:syntax-id syntax) (:identity macro)
                                                        (:version macro))
                  digest-context (expansion-digest-context input output ops)
                  [origin digests]
                  (binding [*expansion-digest-context* digest-context]
                    (if origin-record-op
                      [(origin-record-op macro syntax input output) nil]
                      (let [ds (when-not (:omit-generated-origin? macro)
                                 (expansion-digests-for-context input output ops))]
                        [(generated-origin-with-digests macro syntax ds) ds])))]
              (when (empty? origin)
                (fail! ops "L4-PROVENANCE-MISSING"
                       "macro expansion output lacks generated-origin metadata"
                       {:source-span (:span syntax) :macro (:identity macro)}))
              (let [[trace-record expansion-record]
                    (binding [*expansion-digest-context* digest-context]
                      (let [ds (or digests
                                   (if trace-record-op
                                     (canonical-expansion-digests input output)
                                     (expansion-digests-for-context input output ops)))
                            canonical-record (trace-record-with-digests
                                              module macro syntax origin depth ds expansion-id)
                            custom-record (when trace-record-op
                                            (trace-record-op module macro syntax input output
                                                             origin depth))]
                        [(or custom-record canonical-record)
                         (assoc canonical-record :call-site-span (:span syntax)
                                :definition-site-span (:source-span macro))]))
                    path (conj (vec (:expansion-path syntax)) expansion-id)
                    generated-id [:uniform-generated-root/v1 expansion-id]
                    output (collection/attach-node-id output generated-id)]
                (swap! trace conj trace-record)
                (alter-meta! trace update collection/expansion-records-key (fnil conj [])
                             expansion-record)
                (recur (-> syntax
                           (assoc :form output :syntax-id generated-id
                                  :source-form-id (or (:source-form-id syntax)
                                                      (:syntax-id syntax))
                                  :origin :generated :phase :macro-expanded
                                  :expansion-path path :direct-expansion-id expansion-id
                                  :generated-origin (vec (concat (:generated-origin syntax) origin))
                                  :macro-namespace (:macro-namespace macro))
                           (update :hygiene conj {:macro (:identity macro)
                                                  :policy (:hygiene-policy macro)}))
                       (inc depth) (conj seen-inputs input-key)))))

          (coll? form)
          (let [node-id (or (:syntax-id syntax) (collection/node-id form nil))
                syntax (assoc syntax :syntax-id node-id
                              :source-form-id (or (:source-form-id syntax) node-id))]
            (assoc syntax :form (expand-children registry module syntax form trace depth)
                   :phase :macro-expanded))

          :else (assoc syntax :phase :macro-expanded))))))
