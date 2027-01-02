(ns uniform.compiler.application
  "Current source to freshly checked Core and verified scalar MIR.

   The compiler runs on the Clojure seed host. Source policy is declared by the
   source and its target is preserved separately from that host dependency."
  (:require [uniform.bootstrap :as bootstrap]
            [uniform.c11-mir.source-contract :as c11-source-contract]
            [uniform.compiler.checked-core-export :as checked-core-export]
            [uniform.compiler.selector-evidence :as selector-evidence]
            [uniform.compiler.uc01 :as uc01]
            [uniform.reader.conditionals :as reader]))

(defonce ^:private checked-core-target-job-registry
  (java.util.Collections/synchronizedMap (java.util.WeakHashMap.)))

(declare verify-checked-core-entry export-checked-core-evidence validate-checked-core-preauthorization)

(def ^:private checked-core-js-request
  {:module "convergence.scalar" :export "choose" :entry "e0"
   :target "js-ts" :profile "js.checked.0"
   :parameter-types ["Bool" "I64" "I64"] :result-type "I64"})

(def ^:private checked-core-silicon-request
  {:module "convergence.scalar" :export "choose" :entry "e0"
   :target "silicon-i64" :profile "silicon.inet-i64-uma64.0"
   :parameter-types ["Bool" "I64" "I64"] :result-type "I64"})

(defn- checked-core-wire-type [name]
  (case name
    "Bool" :uniform/bool
    "I64" :uniform/i64
    (throw (ex-info "Checked Core target contains an unsupported type"
                    {:id "U07-UNSUPPORTED-TYPE" :type name}))))

(defn- checked-core-origin-index [package]
  (into {} (map (juxt #(get % "site") identity)
                (get-in package ["provenance" "origins"]))))

(defn- checked-core-binding-index [package]
  (into {} (map (juxt #(get % "id") identity)
                (get-in package ["core" "bindings"]))))

(defn- checked-core-node-index [package]
  (into {} (map (juxt #(get % "id") identity)
                (get-in package ["core" "nodes"]))))

(defn- checked-core-producer-subject-index [package evidence]
  (let [report (:report evidence)
        core (get package "core")
        identity-rows (get-in report ["identityReport" "rows"])
        site-rows (get report "sites")
        binding-rows (get report "bindings")
        functions (get core "functions")
        nodes (get core "nodes")
        bindings (get core "bindings")
        all-rows (concat functions bindings nodes)
        expected (set (map #(get % "id") all-rows))
        subjects (mapv #(get % "subject") identity-rows)
        subject-index (into {} (map (fn [row]
                                      [(get row "subject") (get row "node")])
                                    identity-rows))
        site-index (into {} (map (fn [row]
                                   [(get row "canonicalId")
                                    (get-in row ["producerMapping" "producerId"])])
                                 site-rows))
        binding-index (into {} (map (fn [row]
                                      [(get row "canonicalId")
                                       (get-in row ["producerMapping" "producerId"])])
                                    binding-rows))
        expected-sites (set (map #(get % "id") nodes))
        expected-bindings (set (map #(get % "id") bindings))
        function-ids (set (map #(get % "id") functions))]
    (when-not (and (vector? identity-rows)
                   (vector? site-rows) (vector? binding-rows)
                   (= 1 (count functions))
                   (= (count subjects) (count (set subjects)) (count subject-index))
                   (= expected (set subjects) (set (keys subject-index)))
                   (every? string? subjects)
                   (every? uc01/digest-string? (vals subject-index))
                   (= expected-sites (set (map #(get % "canonicalId") site-rows))
                      (set (keys site-index)))
                   (= expected-bindings (set (map #(get % "canonicalId") binding-rows))
                      (set (keys binding-index)))
                   (= function-ids (set (map #(get % "subject")
                                             (filter #(= "function" (get % "class"))
                                                     identity-rows))))
                   (= expected-sites (set (map #(get % "subject")
                                               (filter #(= "site" (get % "class"))
                                                       identity-rows))))
                   (= expected-bindings (set (map #(get % "subject")
                                                  (filter #(= "binder" (get % "class"))
                                                          identity-rows))))
                   (= (count site-rows) (count site-index))
                   (= (count binding-rows) (count binding-index))
                   (every? (fn [[id producer-id]]
                             (= producer-id (get subject-index id))) site-index)
                   (every? (fn [[id producer-id]]
                             (= producer-id (get subject-index id))) binding-index))
      (throw (ex-info "Checked Core source identities do not close over U05 producer subjects"
                      {:id "U07-PRODUCER-SUBJECTS"})))
    subject-index))

(defn- checked-core-initializer-index [nodes]
  (into {}
        (mapcat (fn [node]
                  (when (= "let" (get node "tag"))
                    (map (fn [binding]
                           [(get binding "binder") (get binding "init")])
                         (get-in node ["data" "bindings"]))))
        nodes)))

(defn- checked-core-site-source [origins site producer-subjects producer-supports]
  (let [origin (get origins site)]
    (when-not (and origin (string? (get origin "id")))
      (throw (ex-info "Checked Core source origin is missing"
                      {:id "U07-MISSING-ORIGIN" :site site})))
    {:origin-id (get origin "id")
     :source-id (get origin "source")
     :span {:source-id (get origin "source")
            :start (Long/parseLong (get origin "start"))
            :end (Long/parseLong (get origin "end"))}
     :spelling (get origin "spelling")
     :producer-subject-id (get producer-subjects site)
     :supporting-producer-subject-ids (get producer-supports site [])}))

(defn- checked-core-c11-facts [node-id type target profile evidence-id source]
  (let [fact-prefix (str "u07:" evidence-id ":" node-id)]
    {:type {:fact-id (str fact-prefix ":type") :type type
            :source-target target :profile profile :origin-id (:origin-id source)}
     :effect {:fact-id (str fact-prefix ":effect") :direct #{} :latent #{}
              :transitive #{} :residual #{} :ordering :none
              :source-target target :profile profile :origin-id (:origin-id source)}
     ;; C11 derives this reference from the node, including for functions.
     :capability {:fact-id (str node-id ":capability-fact") :required #{}
                  :granted #{} :source-target target :profile profile
                  :origin-id (:origin-id source)}
     :ownership {:fact-id (str fact-prefix ":ownership")
                 :model :persistent-immutable-value :mutation :forbidden
                 :shareability :copy :source-target target :profile profile
                 :origin-id (:origin-id source)}
     :safety {:outcome :proven-safe :target target :profile profile
              :proof-id (str fact-prefix ":evidence")
              :evidence-id evidence-id :source-origin-id (:origin-id source)}}))

(defn- checked-core-c11-node
  [node-id operation operands type attributes source target profile evidence-id]
  (let [facts (checked-core-c11-facts node-id type target profile evidence-id source)
        proof {:proof-id (get-in facts [:safety :proof-id])
               :source-target target :profile profile :evidence-id evidence-id
               :subject node-id :origin-id (:origin-id source)
               :kind :validated-checked-core-evidence-reference}]
    {:node-id node-id :kind :expression :source-operation operation
     :path [:checked-core node-id] :plan-node? false :plan-depth 0
     :operands (vec operands)
     :attributes (merge {:intrinsic-effects #{} :intrinsic-capabilities #{}
                         :checked-core-site-id (when (and (string? node-id)
                                                          (.startsWith ^String node-id "n")) node-id)
                         :producer-subject-id (:producer-subject-id source)}
                        attributes)
     :type type :effects #{} :capabilities #{}
     :ownership {:model :persistent-immutable-value :mutation :forbidden}
     :safety {:outcome :proven-safe :proof proof}
     :profile profile :source source
     :type-fact (get facts :type) :effect-fact (get facts :effect)
     :capability-fact (get facts :capability) :ownership-fact (get facts :ownership)
     :safety-fact (get facts :safety)}))

(defn- checked-core-c11-expression-order [node-index root]
  (loop [actions [[:visit root]] result [] seen #{}]
    (if (empty? actions)
      result
      (let [[action id] (peek actions)
            remaining (pop actions)]
        (if (= action :emit-let-binding)
          (recur remaining (conj result [:let-binding id]) seen)
          (if (= action :emit)
            (recur remaining (conj result [:site id]) seen)
            (if (contains? seen id)
              (throw (ex-info "Checked Core graph is not a tree"
                              {:id "U07-SHARED-NODE" :site id}))
              (let [node (get node-index id)
                    tag (get node "tag")
                    data (get node "data")
                    children
                    (case tag
                      "if" (mapv #(vector :visit %) [(get data "test")
                                                     (get data "then")
                                                     (get data "else")])
                      "let" (vec
                             (concat
                              (mapcat (fn [binding]
                                        [[:visit (get binding "init")]
                                         [:emit-let-binding (get binding "binder")]])
                                      (get data "bindings"))
                              [[:visit (get data "body")]]))
                      "local" []
                      "literal" []
                      (throw (ex-info "Checked Core operation is outside C11 scalar ingress"
                                      {:id "U07-UNSUPPORTED-OPERATION"
                                       :site id :tag tag})))]
                (recur (into (conj remaining [:emit id]) (reverse children))
                       result (conj seen id))))))))))

(defn- checked-core-c11-input
  [package evidence plan checked-entry request]
  (let [core (get package "core")
        integrity (get package "integrity")
        target-name (:target checked-entry)
        target (keyword target-name)
        package-row (first (filter #(= target-name (get % "target"))
                                   (get package "requests")))
        package-request-id (uc01/identity "request" package-row)
        target-row (first (filter #(= target-name (get % "target"))
                                  (get-in plan [:plan "requests"])))
        evidence-request-id (uc01/identity "request" target-row)
        evidence-id (get-in plan [:plan "integrity" "evidenceId"])
        core-id (get integrity "coreId")
        origins (checked-core-origin-index package)
        producer-subjects (checked-core-producer-subject-index package evidence)
        ;; scalar-select.0 requires Bool conditions. Current U05 producer
        ;; evidence has one subject for each canonical source site and does not
        ;; introduce a separate generated truthiness subject.
        producer-supports {}
        node-index (checked-core-node-index package)
        initializer-index (checked-core-initializer-index (get core "nodes"))
        constant-index (into {} (map (juxt #(get % "id") identity)
                                     (get core "constants")))
        binding-index (checked-core-binding-index package)
        function-id (:function-id checked-entry)
        function (first (filter #(= function-id (get % "id")) (get core "functions")))
        parameters (mapv :binding (:parameters checked-entry))
        result-type (checked-core-wire-type (:result-type checked-entry))
        ;; U04 selected and validated the exact case. Consume its checked root
        ;; directly rather than recovering a branch from package order.
        body (get-in checked-entry [:graph :root])
        order (checked-core-c11-expression-order node-index body)
        parameter-nodes
        (mapv (fn [[index binder-id]]
                (let [binding (get binding-index binder-id)
                      type (checked-core-wire-type (get binding "type"))
                      source (checked-core-site-source origins binder-id producer-subjects
                                                       producer-supports)]
                  (checked-core-c11-node binder-id :parameter [] type
                    {:parameter-index index :binding-id binder-id
                     :name (symbol (or (get source :spelling) (str "arg" index)))}
                    source target :core evidence-id)))
              (map-indexed vector parameters))
        expr-nodes
        (mapv
         (fn [[kind id]]
           (if (= kind :let-binding)
             (let [binding (get binding-index id)
                   init-id (get initializer-index id)
                   type (checked-core-wire-type (get binding "type"))
                   source (checked-core-site-source origins id producer-subjects
                                                    producer-supports)]
               (checked-core-c11-node id :let-binding [init-id] type
                 {:binding-id id :name (symbol (or (get-in source [:spelling]) (str id)))}
                 source target :core evidence-id))
             (let [node (get node-index id)
                   tag (get node "tag")
                   data (get node "data")
                   type (checked-core-wire-type (get node "type"))
                   operation (case tag "literal" :literal "local" :local
                                    "if" :if "let" :let nil)
                   operands (case tag
                              "literal" []
                              "local" [(get data "binding")]
                              "if" [(get data "test") (get data "then") (get data "else")]
                              "let" (vec (concat (map #(get % "binder")
                                                     (get data "bindings"))
                                                [(get data "body")]))
                              [])
                   attributes
                   (case tag
                     "literal"
                     (let [constant-id (get data "constant")
                           constant (get constant-index constant-id)
                           datum (get constant "datum")]
                       {:value (if (= "int" (get datum "tag"))
                                 (bigint (java.math.BigInteger. ^String (get datum "value")))
                                 (get datum "value"))
                        :constant-id constant-id})
                     "local" {:binding-id (get data "binding")}
                     "if" {:truth :bool :truthiness :Bool}
                     "let" {:binding-ids (mapv #(get % "binder")
                                                (get data "bindings"))}
                     {})
                   source (checked-core-site-source origins id producer-subjects
                                                    producer-supports)]
               (checked-core-c11-node id operation operands type attributes
                 source target :core evidence-id))))
         order)
        function-source (checked-core-site-source origins function-id producer-subjects
                                                  producer-supports)
        signature-params (mapv (comp checked-core-wire-type :type)
                               (:parameters checked-entry))
        export-name (:export request)
        function-node
        (checked-core-c11-node function-id :function [body]
          {:params signature-params :return result-type :latent-effects #{} :throws #{}}
          {:name (symbol export-name) :parameter-node-ids parameters
           :declaration-binding-id (:declaration-id checked-entry)
           :visibility :public :exported? true}
          function-source target :core evidence-id)
        nodes (vec (concat parameter-nodes expr-nodes [function-node]))
        ids (mapv :node-id nodes)
        type-facts (into {} (map (juxt :node-id :type-fact) nodes))
        effect-facts (into {} (map (juxt :node-id :effect-fact) nodes))
        capability-facts (into {} (map (juxt :node-id :capability-fact) nodes))
        ownership-facts (into {} (map (juxt :node-id :ownership-fact) nodes))
        safety-facts (into {} (map (juxt :node-id :safety-fact) nodes))
        profile-facts (into {} (map (fn [node]
                                      [(:node-id node)
                                       {:profile :core :source-target target
                                        :execution-profile (:profile checked-entry)
                                        :evidence-id evidence-id}]) nodes))
        execution-profile (:profile checked-entry)]
    (when-not (and (= "scalar-select.0" (get core "fragment"))
                   (= 1 (count (get core "functions")))
                   (= function-id (get function "id"))
                   (string? body) (contains? node-index body)
                   (= signature-params
                      (mapv checked-core-wire-type (:parameter-types request)))
                   (= result-type (checked-core-wire-type (:result-type request)))
                   (= (count ids) (count (set ids)))
                   (= :validated (:status checked-entry))
                   (= :none (:authority checked-entry)))
      (throw (ex-info "Checked Core request does not admit the C11 scalar profile"
                      {:id "U07-C11-INGRESS" :target target-name})))
    (when-not (every? uc01/digest-string? (vals producer-subjects))
      (throw (ex-info "Checked Core evidence does not close every source subject"
                      {:id "U07-PRODUCER-SUBJECTS"})))
    (let [site-map
          (into {} (keep (fn [node]
                           (let [id (:node-id node)]
                             (when (and (string? id) (.startsWith ^String id "n"))
                               [id {:core-site-id id :c11-node-id id
                                    :producer-subject-id (get-in node [:source :producer-subject-id])
                                    :supporting-producer-subject-ids
                                    (get-in node [:source :supporting-producer-subject-ids] [])}]))))
                 nodes)
        binding-map
          (into {} (map (fn [binding]
                          [(:id binding)
                           {:core-binding-id (:id binding) :c11-value-id (:id binding)
                            :role (:role binding) :type (checked-core-wire-type (:type binding))
                            :producer-subject-id (get producer-subjects (:id binding))}])
                        (:bindings checked-entry)))
        function-map
        {function-id {:core-function-id function-id :c11-function-id function-id
                      :producer-subject-id (get producer-subjects function-id)}}]
    (when-not
     (and (every? (fn [[_ row]]
                    (and (uc01/digest-string? (:producer-subject-id row))
                         (every? uc01/digest-string?
                                 (:supporting-producer-subject-ids row))))
                  site-map)
          (every? (fn [[_ row]]
                    (uc01/digest-string? (:producer-subject-id row)))
                  binding-map)
          (every? (fn [[_ row]]
                    (uc01/digest-string? (:producer-subject-id row)))
                  function-map))
      (throw (ex-info "Checked Core source identities do not close in the C6 evidence"
                      {:id "U07-PRODUCER-SUBJECTS"})))
    {:kind :uniform/canonical-checked-core-c11-ingress-v1
     :schema-version 1 :status :validated :artifact-id core-id
     :common-core-id core-id :common-evidence-id evidence-id
     :evidence-join-id (:report-id evidence)
     :package-request-id package-request-id :evidence-request-id evidence-request-id
     :profile :core :execution-profile execution-profile
     :source-target target
     :target-request-metadata {:core-id core-id :evidence-id evidence-id
                               :package-request-id package-request-id
                               :evidence-request-id evidence-request-id
                               :requested-target target
                               :source-target target :profile :core
                               :execution-profile execution-profile :authority :none}
     :scope {:family :scalar-select.0 :source-targets [:js-ts :silicon-i64]
             :whole-language? false}
     :source-core-input {:module (symbol (get-in core ["modules" 0 "name"]))
                         :plan-id core-id :entrypoint (symbol export-name)
                         :operation-set (set (map :source-operation nodes))
                         :declared-effects #{} :declared-capabilities #{}}
     :entrypoint (symbol export-name)
     :root-node-ids [function-id] :core-nodes nodes
     :exports [(symbol export-name)]
     :type-facts type-facts :effect-facts effect-facts
     :capability-facts capability-facts :ownership-facts ownership-facts
     :safety-facts safety-facts :profile-facts profile-facts
     :effect-graph {:artifact :uniform/checked-core-effects
                    :core-id core-id :effects #{} :order []}
     :capability-proof-records []
     :mapping-id (uc01/identity "uniform.checked-core.c11-site-map"
                                {"coreId" core-id "nodes" ids
                                 "bindings" (mapv :id (:bindings checked-entry))})
     :provenance-binding-id (get integrity "provenanceId")
     :source-origin-table (into {} (map (juxt #(get % "id") identity)
                                        (get-in package ["provenance" "origins"])))
     :canonical-source-policy (get-in package ["provenance" "policy"])
     :canonical-request request
     :canonical-evidence-id evidence-id
     :canonical-producer-site-map producer-subjects
     :canonical-supporting-producer-site-map producer-supports
     :canonical-site-map site-map :canonical-binding-map binding-map
     :canonical-function-map function-map
     :target-request (:target checked-entry)
     :authority :none})))

(defn- checked-core-target-payload [job]
  (when-not (and (some? job) (= Object (class job)))
    (throw (ex-info "Expected a process-local Checked Core target job"
                    {:id "U07-JOB"})))
  (locking checked-core-target-job-registry
    (or (.get checked-core-target-job-registry job)
        (throw (ex-info "Expected a process-local Checked Core target job"
                        {:id "U07-JOB"})))))

(defn- checked-core-target-c11-invoke [binding function arguments]
    (bootstrap/p15-s23-stage2-runtime-execute-function
     {:engine :uniform-checked-core-js-specialization
      :compiler-artifact-plan? true}
     (:plan binding) function arguments))

(def ^:private scalar-builder 'c11-build-scalar-functions-mir)
(def ^:private scalar-verifier 'c11-verify-scalar-functions-mir)

(defn- checked-core-c11-function-hash [binding function]
  (let [record (get-in binding [:plan :functions function])
        shape (get-in c11-source-contract/application-current-source-abi
                      [:required-functions function])]
    (when-not (and shape (map? record) (= shape (select-keys record [:arity :params])))
      (throw (ex-info "Current C11 scalar function has no matching ABI"
                      {:id "U07-C11-OWNER-IDENTITY" :function function})))
    (bootstrap/p15-s23-c11-mir-digest record)))

(defn- checked-core-target-c11-owner-binding [payload]
  ;; Resolve the current C11 source for every specialization. A job does not
  ;; retain a stale compiler plan across later invocations or source changes.
  ;; The v2 transport identifies its own generic functions. Bind the receipt
  ;; to the two scalar records actually invoked from that same plan.
  (let [binding (bootstrap/p15-s23-c11-mir-source-binding!
                 (:source-path payload) :jvm 2 :development-current)]
    (assoc binding
           :builder-semantic-hash (checked-core-c11-function-hash binding scalar-builder)
           :verifier-semantic-hash (checked-core-c11-function-hash binding scalar-verifier))))

(defn- checked-core-canonical-site-receipt-map [value]
  (into (sorted-map)
        (map (fn [[id row]]
               [id
                {"coreSiteId" (:core-site-id row)
                 "c11NodeId" (:c11-node-id row)
                 "producerSubjectId" (:producer-subject-id row)
                 "supportingProducerSubjectIds"
                 (vec (:supporting-producer-subject-ids row))}]))
        value))

(defn- checked-core-canonical-binding-receipt-map [value]
  (into (sorted-map)
        (map (fn [[id row]]
               [id {"coreBindingId" (:core-binding-id row)
                    "c11ValueId" (:c11-value-id row)
                    "producerSubjectId" (:producer-subject-id row)
                    "role" (:role row)
                    "type" (case (:type row)
                             :uniform/bool "Bool"
                             :uniform/i64 "I64"
                             (throw (ex-info "C11 binding map has an unsupported type"
                                             {:id "U07-RECEIPT-TYPE" :binding id})))}]))
        value))

(defn- checked-core-canonical-function-receipt-map [value]
  (into (sorted-map)
        (map (fn [[id row]]
               [id {"coreFunctionId" (:core-function-id row)
                    "c11FunctionId" (:c11-function-id row)
                    "producerSubjectId" (:producer-subject-id row)}]))
        value))

(defn- checked-core-c11-owner-identity [binding]
  (let [content-hash (:source-content-hash binding)
        builder-hash (:builder-semantic-hash binding)
        verifier-hash (:verifier-semantic-hash binding)]
    (when-not (every? uc01/digest-string? [content-hash builder-hash verifier-hash])
      (throw (ex-info "Current C11 owner identity is incomplete"
                      {:id "U07-C11-OWNER-IDENTITY"})))
    {"sourceContentHash" content-hash
     "builderSemanticHash" builder-hash
     "verifierSemanticHash" verifier-hash}))

(defn- checked-core-mir-product-id [source-path mir]
  (bootstrap/p15-s23-c6c10-canonical-digest source-path mir))

(defn- checked-core-verification-id [source-path verification]
  (bootstrap/p15-s23-c6c10-canonical-digest source-path verification))

(defn- checked-core-js-receipt
  [payload context c11-input mir verification c11-binding]
  {"kind" "uniform.compiler.checked-core-js-c11-receipt"
   "schemaVersion" "1" "status" "verified" "authority" "none"
   "coreId" (:core-id context)
   "packageDigest" (:package-id context)
   "sourceId" (get-in payload [:candidate :package "integrity" "sourceId"])
   "provenanceId" (get-in payload [:candidate :package "integrity" "provenanceId"])
   "evidenceId" (:evidence-id context)
   "evidenceJoinId" (get-in payload [:evidence :report-id])
   "packageRequestId" (:package-request-id context)
   "evidenceRequestId" (:evidence-request-id context)
   "target" "js-ts" "profile" "js.checked.0"
   "moduleId" (str (:module-id mir))
   "mirContentId" (checked-core-mir-product-id (:source-path payload) mir)
   "verificationId" (checked-core-verification-id (:source-path payload) verification)
   "c11Owner" (checked-core-c11-owner-identity c11-binding)
   "siteMap" (checked-core-canonical-site-receipt-map
              (:canonical-site-map c11-input))
   "bindingMap" (checked-core-canonical-binding-receipt-map
                 (:canonical-binding-map c11-input))
   "functionMap" (checked-core-canonical-function-receipt-map
                  (:canonical-function-map c11-input))})

(defn- checked-core-target-context [payload target request]
  (let [expected (if (= target "js-ts")
                   checked-core-js-request
                   checked-core-silicon-request)]
   (when-not (and (map? request) (nil? (meta request))
                  (= (set (keys request)) (set (keys expected)))
                  (every? keyword? (keys request))
                  (every? #(string? (get request %))
                          [:module :export :entry :target :profile :result-type])
                  (vector? (:parameter-types request))
                  (nil? (meta (:parameter-types request)))
                  (every? string? (:parameter-types request))
                  (= request expected))
    (throw (ex-info "Checked Core target request is not the committed request"
                    {:id "U07-TARGET-REQUEST" :target target}))))
  (let [candidate (:candidate payload)
        package (:package candidate)
        bytes (:bytes candidate)
        selected (verify-checked-core-entry bytes package request)
        plan (get-in payload [:preauthorization :plan])
        plan-request (first (filter #(= target (get % "target"))
                                    (get plan "requests")))
        package-request (first (filter #(= target (get % "target"))
                                       (get package "requests")))
        package-request-id (uc01/identity "request" package-request)
        evidence-request-id (uc01/identity "request" plan-request)
        expected-evidence-id (get-in plan ["integrity" "evidenceId"])]
    (when-not (and (= :validated (:status selected)) (= :none (:authority selected))
                   (= package-request-id (nth (:package-request-ids payload)
                                              (if (= target "js-ts") 0 1)))
                   (= evidence-request-id (nth (:request-ids payload)
                                               (if (= target "js-ts") 0 1)))
                   (= expected-evidence-id (get plan-request "evidenceId"))
                   (= (select-keys (get package "integrity")
                                   ["coreId" "provenanceId" "sourceId"])
                      (select-keys (get plan "integrity")
                                   ["coreId" "provenanceId" "sourceId"])))
      (throw (ex-info "Checked Core request evidence is not joined to the selected target"
                      {:id "U07-REQUEST-EVIDENCE" :target target})))
    {:selected selected :package-request-id package-request-id
     :evidence-request-id evidence-request-id
     :evidence-id expected-evidence-id
     :package-id (:digest candidate)
     :core-id (get-in package ["integrity" "coreId"])}))

(defn prepare-checked-core-targets
  "Freshly check one source snapshot and bind the two independently selected
   v0.1 target requests. The returned job is opaque and process-local. It has
   no execution authority. Silicon forwarding preserves the exact package
   bytes; JS specialization derives a C11 view from the same decoded package."
  [source-path]
  (let [{:keys [checked-core evidence preauthorization authority]}
        (export-checked-core-evidence source-path)
        candidate checked-core
        package (:package candidate)
        package-requests (get package "requests")
        plan (:plan preauthorization)
        plan-requests (get plan "requests")
        target-order ["js-ts" "silicon-i64"]
        package-request-ids (:request-ids candidate)
        evidence-request-ids (get plan "requestIds")]
    (when-not (and (= :none authority)
                   (= "proposal" (get plan "status"))
                   (= "none" (get plan "authority"))
                   (= target-order (mapv #(get % "target") package-requests))
                   (= target-order (mapv #(get % "target") plan-requests))
                   (= 2 (count package-request-ids) (count evidence-request-ids))
                   (= package-request-ids
                      (mapv #(uc01/identity "request" %) package-requests))
                   (= evidence-request-ids
                      (mapv #(uc01/identity "request" %) plan-requests))
                   (= (get-in package ["integrity" "coreId"])
                      (get-in plan ["integrity" "coreId"]))
                   (= (get-in package ["integrity" "sourceId"])
                      (get-in plan ["integrity" "sourceId"]))
                   (= (get-in package ["integrity" "provenanceId"])
                      (get-in plan ["integrity" "provenanceId"])))
      (throw (ex-info "Checked Core target request set is not closed and evidence-bound"
                      {:id "U07-PREPARE-REQUESTS"})))
    ;; U05 built and validated the evidence join and unsigned request plan from
    ;; this one source snapshot. U04 independently checks each target request
    ;; against the exact canonical package bytes before the job is exposed.
    (let [js-entry (verify-checked-core-entry (:bytes candidate) package checked-core-js-request)
          silicon-entry (verify-checked-core-entry (:bytes candidate) package
                                                   checked-core-silicon-request)
          _ (when-not (and (= :validated (:status js-entry))
                           (= :validated (:status silicon-entry)))
              (throw (ex-info "Checked Core target entry validation failed"
                              {:id "U07-ENTRY-VALIDATION"})))
          payload {:source-path source-path :candidate candidate :evidence evidence
                   :preauthorization preauthorization
                   :package-request-ids package-request-ids
                   :request-ids evidence-request-ids}
          job (Object.)
          _ (locking checked-core-target-job-registry
              (.put checked-core-target-job-registry job payload))]
      {:job job :package-id (:digest candidate)
       :core-id (get-in package ["integrity" "coreId"])
       :request-ids evidence-request-ids :package-request-ids package-request-ids
       :evidence-bound true :authority :none})))

(defn- build-js-specialization [job request]
  (let [payload (checked-core-target-payload job)
        context (checked-core-target-context payload "js-ts" request)
        c11-input (checked-core-c11-input (:package (:candidate payload))
                                          (:evidence payload)
                                          (:preauthorization payload)
                                          (:selected context) request)
        c11-binding (checked-core-target-c11-owner-binding payload)
        mir (checked-core-target-c11-invoke c11-binding scalar-builder
                                            [c11-input])
        verification (checked-core-target-c11-invoke
                      c11-binding scalar-verifier [c11-input mir])]
    (when-not (and (= :uniform/mir-module (:artifact mir))
                   (= :passed (:status verification))
                   (= (:core-id context) (:source-core mir))
                   (= (:core-id context) (:checked-core-artifact-id verification))
                   (= (:module-id mir) (:mir-module-id verification))
                   (= :core (:profile mir))
                   (= "js.checked.0" (:execution-profile mir)))
      (throw (ex-info "C11 did not verify a request-bound Core specialization"
                      {:id "U07-C11-VERIFY"
                       :builder-status (:verification-status mir)
                       :verification-status (:status verification)})))
    (let [receipt (checked-core-js-receipt payload context c11-input mir
                                           verification c11-binding)]
      {:input c11-input :owner c11-binding
       :specialization
       {:mir mir :verification verification :receipt receipt
       :receipt-id (uc01/identity "uniform.checked-core.js-c11-receipt" receipt)
       :request-id (:evidence-request-id context)
       :evidence-request-id (:evidence-request-id context)
       :package-request-id (:package-request-id context)
       :package-id (:package-id context)
       :core-id (:core-id context)
       :evidence-bound true :authority :none}})))

(defn specialize-checked-core-js
  "Validate and specialize the committed JS request through the Uniform C11
   builder and verifier. This produces verified MIR only; it neither emits nor
   executes JavaScript."
  [job request]
  (:specialization (build-js-specialization job request)))

(defn- verify-js-specialization [job mir receipt]
  (let [payload (checked-core-target-payload job)
        context (checked-core-target-context payload "js-ts" checked-core-js-request)
        product-id (checked-core-mir-product-id (:source-path payload) mir)
        precheck-ok?
        (and (= (:package-id context) (get receipt "packageDigest"))
             (= (:core-id context) (get receipt "coreId"))
             (= (:evidence-id context) (get receipt "evidenceId"))
             (= (:package-request-id context) (get receipt "packageRequestId"))
             (= (:evidence-request-id context) (get receipt "evidenceRequestId"))
             (= "js-ts" (get receipt "target"))
             (= "js.checked.0" (get receipt "profile"))
             (= "convergence.scalar" (str (:module-id mir)))
             (= product-id (get receipt "mirContentId")))
        _ (when-not precheck-ok?
            (throw (ex-info "Checked Core MIR or receipt identity does not match this job"
                            {:id "U07-RECEIPT-VERIFY"})))
        c11-input (checked-core-c11-input (:package (:candidate payload))
                                          (:evidence payload)
                                          (:preauthorization payload)
                                          (:selected context) checked-core-js-request)
        c11-binding (checked-core-target-c11-owner-binding payload)
        verification (checked-core-target-c11-invoke
                      c11-binding scalar-verifier [c11-input mir])
        expected-receipt (checked-core-js-receipt payload context c11-input mir
                                                  verification c11-binding)
        expected-receipt-id (uc01/identity
                             "uniform.checked-core.js-c11-receipt" expected-receipt)]
    (when-not (and (= :passed (:status verification))
                   (= (:core-id context) (:source-core mir))
                   (= "convergence.scalar" (str (:module-id mir)))
                   (= :core (:profile mir))
                   (= "js.checked.0" (:execution-profile mir))
                   (= expected-receipt receipt)
                   (= expected-receipt-id
                      (uc01/identity "uniform.checked-core.js-c11-receipt" receipt)))
      (throw (ex-info "Checked Core MIR or receipt is stale or does not match this job"
                      {:id "U07-RECEIPT-VERIFY"
                       :verification-status (:status verification)})))
    {:input c11-input :owner c11-binding
     :report
     {:status :passed :authority :none :evidence-bound true
     :package-id (:package-id context) :core-id (:core-id context)
     :package-request-id (:package-request-id context)
     :evidence-request-id (:evidence-request-id context)
     :mir-content-id product-id
     :verification-id (checked-core-verification-id (:source-path payload) verification)
     :receipt-id expected-receipt-id :verification verification}}))

(defn verify-checked-core-js-specialization
  "Revalidate a supplied JS C11 product and receipt against a prepared job.
   The current C11 owner verifier is replayed; product, verification and
   receipt identities must all match their exact content."
  [job mir receipt]
  (:report (verify-js-specialization job mir receipt)))

(defn recheck-checked-core-inputs!
  "Revalidate a prepared job and resnapshot its source and compiler owners.
   Does not rerun the source reader. Used at target publication boundaries."
  [job]
  (let [{:keys [source-path candidate evidence preauthorization]} (checked-core-target-payload job)]
    (validate-checked-core-preauthorization candidate evidence preauthorization)
    (bootstrap/recheck-selector-inputs! source-path candidate)))

(defn checked-core-artifacts
  "Detached portable products for the target driver. Keep the physical
   receipt, source path, live job and all mutable backing arrays private."
  [job]
  (let [{:keys [candidate evidence preauthorization]} (checked-core-target-payload job)
        source (recheck-checked-core-inputs! job)]
    {:package (:package candidate) :package-id (:digest candidate)
     :source-bytes (uc01/utf8-bytes (:text source))
     :package-bytes (aclone ^bytes (:bytes candidate))
     :join-bytes (aclone ^bytes (:bytes evidence)) :join-id (:report-id evidence)
     :plan-bytes (aclone ^bytes (:bytes preauthorization)) :plan-id (:plan-id preauthorization)
     :plan (:plan preauthorization)}))

(defn- js-emission-input [job input owner mir verification receipt receipt-id]
  (let [{:keys [candidate evidence preauthorization]} (checked-core-target-payload job)
        producer (:producer candidate)
        admission (first (:admissions producer))
        source (assoc (:source admission) :path (get-in admission [:policy :source-path]))
        report (:verification producer)
        ;; U07 orders these three projections for printing. Transport plain
        ;; maps across the comparator-free MIR boundary, keeping the exact
        ;; UC01 preimage. Never coerce a caller-supplied map.
        receipt (reduce (fn [r k] (update r k #(into {} %)))
                        receipt ["bindingMap" "siteMap" "functionMap"])
        facts {:artifact :uniform/checked-core-js-application
               :schema-version 1 :status :accepted :authority :none
               :source source :source-target :js-ts :source-policy-receipt admission
               :checked-core input :core-verification report
               :mir-module mir :mir-verification verification
               :compiler-host {:implementation :clojure-stage0-seed :target :jvm :self-hosted? false}
               :compiler-bindings {:producer (:owner-hashes report) :builder (:builder-pins report)
                                   :c11 (select-keys owner [:source-mode :source-content-hash
                                                            :builder-semantic-hash :verifier-semantic-hash
                                                            :functions-semantic-hash :plan-semantic-hash])}
               :commitments {:package-id (:digest candidate) :producer-id (:producer-id candidate)
                             :source-id (get-in candidate [:package "integrity" "sourceId"])
                             :package-evidence-id (get-in candidate [:package "integrity" "evidenceId"])
                             :evidence-join-id (:report-id evidence) :plan-id (:plan-id preauthorization)
                             :request (:target-request-metadata input)
                             :receipt receipt :receipt-id receipt-id}}]
    (assoc facts :artifact-id (bootstrap/p15-s23-c11-mir-digest facts))))

(defn checked-core-js-handoff
  "Build the exact application for the canonical JS route. The returned data
   is descriptive. Only the process-local job can request emission."
  [job]
  (recheck-checked-core-inputs! job)
  (let [{:keys [input owner specialization]} (build-js-specialization job checked-core-js-request)
        {:keys [mir verification receipt receipt-id]} specialization]
    (js-emission-input job input owner mir verification receipt receipt-id)))

(defn recheck-checked-core-js!
  "Bind every field to the job, current owner and fresh C11 verifier again
   before publishing the target product. Return only the source snapshot."
  [job application]
  (let [path (:source-path (checked-core-target-payload job))]
    (bootstrap/p15-s23-c11-mir-require-trusted-carrier! path :js-application application :reject)
    (let [mir (:mir-module application)
          receipt (get-in application [:commitments :receipt])
          {:keys [input owner report]} (verify-js-specialization job mir receipt)
          expected (js-emission-input job input owner mir (:verification report) receipt (:receipt-id report))]
      (bootstrap/p15-s23-c11-mir-require-strict-structure!
       path expected application :exact-checked-core-js-handoff)
      (recheck-checked-core-inputs! job))))

(defn checked-core-to-js-module!
  "Emit the prepared job's JS specialization into a fresh output directory.
   Options are exactly the Node 20 ES2022 ESM request and output path."
  [job options]
  ((requiring-resolve 'uniform.backend.js-checked-mir/compile-checked-core!) job options))

(defn forward-checked-core-silicon
  "Return the exact original Checked Core byte sequence for the independently
   validated Silicon request. This adapter performs no C11 construction."
  [job]
  (let [payload (checked-core-target-payload job)
        context (checked-core-target-context payload "silicon-i64"
                                              checked-core-silicon-request)
        bytes ^bytes (get-in payload [:candidate :bytes])]
    {:bytes (aclone bytes) :c11-products 0
     :package-id (:package-id context)
     :request-id (:evidence-request-id context)
     :evidence-request-id (:evidence-request-id context)
     :package-request-id (:package-request-id context)
     :core-id (:core-id context)
     :evidence-bound true :authority :none}))

(defn with-destinations
  "Run a build on one source using an ordered vector of locked R2 destinations.
   The first entry is primary. Recheck all portable configurations before
   returning or publishing the product. Compiler sources retain their own target."
  [source-path descriptors build!]
  (reader/with-build source-path descriptors :reproducible build!))

(defn current-source-to-verified-mir
  "Compile an actual .uform source file under an explicit source policy.

   Policy must contain exactly :profile, :target, :effects, :capabilities and
   :safety, matching the source declaration. This entrypoint supports the
   hosted/safe JVM or canonical :js-ts scalar functions with checked I64 addition, Bool branches,
   eager local bindings and nonrecursive fixed-arity direct calls.
   It returns source-bound checked Core, verified MIR, actual verifier reports
   and current owner identities. Owned diagnostics are thrown on rejection.
   Caller-supplied Core, MIR, verifier reports or authority are not accepted."
  [source-path policy]
  (bootstrap/p15-s23-current-source-to-verified-mir source-path policy))

(defn authorize-source-target
  "Check one requested target against the source-owned scalar-select policy.

   This source-only policy boundary accepts one request per call and returns
   an admission record. It does not construct or relabel Checked Core, MIR,
   executable code, a program image, or runtime authority."
  [source-path requested-target]
  (bootstrap/authorize-source-target source-path requested-target))

(defn export-checked-core
  "Export a freshly checked scalar-select.0 source file. Returns the unsigned
   UC01 :package, exact :bytes, :digest, two :request-ids, and a local
   :producer record and :producer-id. Only :bytes are the interchange file.
   Neither the file nor the record authorizes execution."
  [source-path]
  (bootstrap/export-selector-checked-core source-path))

(defn verify-checked-core-export!
  "Check an export against a fresh build from source. Refuse stale or modified
   packages, source or producer evidence. This is an offline replay."
  [source-path candidate]
  (bootstrap/verify-selector-checked-core! source-path candidate))

(defn validate-checked-core-evidence
  "Validate sidecar bytes and all local producer-to-Core joins without source
   replay. The result says only that this supplied sidecar matches this
   supplied producer record. It checks the record identity, package bytes
   and both request commitments."
  [candidate evidence]
  (bootstrap/validate-selector-checked-core-evidence-envelope! candidate)
  (selector-evidence/validate-evidence-join candidate evidence))

(defn validate-checked-core-preauthorization
  "Recompute an unsigned private plan and both exact request preimages. This
   validates local consistency only and carries no target authority."
  [candidate evidence plan]
  (bootstrap/validate-selector-checked-core-evidence-envelope! candidate)
  (selector-evidence/validate-preauthorization-plan candidate evidence plan))

(defn export-checked-core-evidence
  "Export the unchanged UC01 selector package with a separately encoded,
   private evidence-join sidecar. The source-only export performs fresh C6-C10
   replay before the sidecar is built. Neither artifact grants authority."
  [source-path]
  (let [candidate (export-checked-core source-path)
        evidence (selector-evidence/create-evidence-join candidate)
        preauthorization (selector-evidence/create-preauthorization-plan candidate evidence)]
    (validate-checked-core-preauthorization candidate evidence preauthorization)
    {:checked-core candidate :evidence evidence :preauthorization preauthorization
     :authority :none}))

(defn verify-checked-core-evidence!
  "Freshly replay a supplied package, sidecar and unsigned preauthorization
   plan. This performs the high-cost source check once."
  [source-path candidate evidence plan]
  (let [verified (verify-checked-core-export! source-path candidate)]
    (when-not (= :passed (:status verified))
      (throw (ex-info "Checked Core evidence source replay did not pass"
                      {:id "U05-SOURCE-REPLAY"})))
    (let [plan-result (validate-checked-core-preauthorization candidate evidence plan)]
      (assoc plan-result :source-freshness :passed
             :evidence-join-digest (:digest evidence)
             :evidence-join-id (:report-id evidence)))))

(defn verify-checked-core-entry
  "Validate one explicit scalar entry request against a decoded Checked Core
   package, independently of the source exporter and its local producer
   receipt. The request names module, export, entry, target, profile and the
   ordered parameter/result types. This consumer check returns graph facts
   and carries no execution authority. A caller that retains the original
   bytes should use the three-argument form to bind validation to the exact
   canonical byte sequence."
  ([package request]
   (checked-core-export/validate-entry-request package request))
  ([package-bytes package request]
   (checked-core-export/validate-entry-request package-bytes package request)))

(defn current-source-to-js-module
  "Compile hosted/safe :js-ts source and atomically publish a standalone module.

   The two-argument entrypoint discovers policy during the first authoritative
   Reader/module ingress. The three-argument entrypoint accepts an explicit
   matching five-key source policy. Both use the same constructor and genuine
   source replay; no preliminary product is supplied as accepted IR. Options contain
   exactly :output-path, :target (:js-ts or the :js emission alias), :runtime
   :node20, :language :es2022 and :module-format :esm. The output directory must
   be fresh. I64 uses checked BigInt and Bool uses boolean. No accepted IR,
   verifier reports, compiler bindings or authority tokens are caller inputs."
  ([source-path options]
   ((requiring-resolve 'uniform.backend.js-checked-mir/compile-source!) source-path options))
  ([source-path policy options]
   ((requiring-resolve 'uniform.backend.js-checked-mir/compile-source!) source-path policy options)))
