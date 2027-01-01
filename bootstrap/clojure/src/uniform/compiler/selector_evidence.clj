(ns uniform.compiler.selector-evidence
  "Joins from authenticated reader and resolver coordinates to the pure
   selector builder. No input to this adapter grants target authority."
  (:require [clojure.string :as str]
            [uniform.compiler.checked-core-binding-report :as checked-bindings]
            [uniform.compiler.uc01 :as uc01]))

(defn check! [ok reason]
  (when-not ok
    (throw (ex-info "Checked Core export requires fresh, matching compiler evidence"
                    {:id "U02-VERIFY" :stage :checked-core-export :missing-fact reason}))))

(defn- unique-table [key-fn records]
  (let [table (into {} (map (juxt key-fn identity)) records)]
    (check! (and (not (contains? table nil)) (= (count records) (count table)))
            :unambiguous-producer-table)
    table))

(defn- span [form]
  ((juxt :byte-start :byte-end) (:span form)))

(defn- require-binding! [binding]
  (let [lexical? (= :lexical (:binding-class binding))]
    (check! (= [(if lexical? :lexical :namespace)
                (if lexical? :local :function) (if lexical? :lexical :public)
                'convergence.scalar [:core] [:policy/scalar-select.0]
                :safe [] []]
               ((juxt :binding-class :kind :visibility :namespace :profile-set
                      :target-set :safety :effects :capabilities) binding))
            :selector-binding-policy)))

(defn- require-use! [form reference binding]
  (let [role (:position reference)
        lexical? (= role :expression)
        expected-kind (case role
                        :operator :special-form
                        :type :type
                        :expression :local
                        nil)
        ;; Only defn changes its operator through the authenticated expansion.
        name (if (and (= :operator role) (= 'defn (:value form))) 'def (:value form))]
    (check! (and expected-kind
                 (= name (:symbol reference) (:name binding))
                 (= expected-kind (:kind binding))
                 (= (if lexical?
                      [:lexical 'convergence.scalar :local-lexical-binding]
                      [:core 'uniform.core :profile-allowed-core-binding])
                    [(:binding-class binding) (:namespace binding)
                     (:resolution-order reference)]))
            :resolved-occurrence)))

(defn- scalar-cell [forms definitions references bindings [id coordinate]]
  (let [form (get forms id)
        syntax (:projected-syntax-id coordinate)
        definition (get definitions syntax)
        reference (get references syntax)
        value (:value form)]
    (check! (and form syntax (:projected-form-id coordinate)) :complete-source-projection)
    (when (= :symbol (:kind form))
      (check! (not= (some? definition) (some? reference)) :defined-or-resolved))
    (when definition
      (require-binding! definition)
      (check! (= [value :symbol] [(:name definition) (:kind form)]) :declaration-name))
    (when reference
      (require-use! form reference (get bindings (:binding-id reference))))
    [id {:id id :syntax syntax :projected-form (:projected-form-id coordinate)
         :span (span form)
         :kind (:kind form) :children (:children form)
         :value (when (contains? #{:symbol :integer :boolean} (:kind form)) value)
         :definition (:binding-id definition) :use (:binding-id reference)
         :role (:position reference)}]))

(defn- export-origin [forms ns-id]
  (let [clause (some (fn [id]
                       (let [row (get forms id)]
                         (when (and (= :list (:kind row)) (= :exports (first (:value row))))
                           row)))
                     (:children (get forms ns-id)))
        names (get forms (second (:children clause)))
        name (get forms (first (:children names)))]
    (check! (and (= ['choose] (:value names)) (= 'choose (:value name))) :one-export)
    (span name)))

(defn builder-input [front resolved policy parents]
  (let [forms (unique-table :form-id (:form-tree front))
        [ns-id function-id :as roots] (:top-level-form-ids front)
        [decl :as decls] (:declarations resolved)
        bindings (unique-table :binding-id (:bindings resolved))
        definitions (unique-table :definition-syntax-id (:bindings resolved))
        references (unique-table :reference-syntax-id (:resolutions resolved))
        coordinates (:coordinates resolved)
        source-ids (tree-seq (comp seq :children forms) (comp :children forms) function-id)
        cells (into {} (map (partial scalar-cell forms definitions references bindings)) coordinates)
        function-id* (get-in decl [:function-binding :binding-id])
        projected-defs (keep :definition (vals cells))]
    (check! (and (= 2 (count roots)) (= 1 (count decls))
                 (= function-id (:function-form-id decl))
                 (= ['choose :function] ((juxt :name :kind) (get bindings function-id*)))
                 (= 3 (count (:parameters decl)))
                 (= (:source parents) (:source-content-hash resolved)
                    (get-in front [:source-unit-record :bytes-hash]))
                 (= :complete (:status front)))
            :current-source-parents)
    (check! (and (= (count coordinates)
                    (count (unique-table :projected-syntax-id (vals coordinates)))
                    (count source-ids))
                 (= (set source-ids) (set (keys cells)))
                 (= (count projected-defs) (count (set projected-defs)))
                 (= (set projected-defs)
                    (set (keep #(when (contains? #{:namespace :lexical} (:binding-class %))
                                  (:binding-id %)) (:bindings resolved)))))
            :full-declaration-coverage)
    {:forms cells :function-id function-id :function-binding function-id*
     :function-syntax (:function-syntax-id decl)
     :parents (assoc parents :export-span (export-origin forms ns-id))
     :policy (assoc (select-keys policy [:module :profile :declared-targets
                                         :effects :capabilities :safety])
                    :exports ['choose])}))

(defn- consume! [{:keys [cells seen]} {:keys [form syntax span type] :as facts}]
  (let [cell (get cells form)]
    (check! (and cell (not (contains? @seen form))
                 (= [syntax span] [(:syntax cell) (:span cell)])
                 (contains? '#{Bool I64} type)
                 (= {:form form :syntax syntax :span span :type type
                     :effects [] :capabilities [] :exits [] :ownership :copy
                     :lifetime :activation :safety :proven-safe :checks []}
                    facts))
            :exact-scalar-annotation)
    (vswap! seen conj form)
    {:type (str type) :span span}))

(declare project-expression)

(defn- project-binding [{:keys [cells definitions] :as state}
                        {:keys [name ordinal binding facts init]}]
  (let [cell (get cells (:form facts))
        record (assoc (consume! state facts) :name (str name))]
    (check! (and (= ordinal (count @definitions)) binding
                 (= [binding name] [(:definition cell) (:value cell)]))
            :matching-definition)
    (vswap! definitions conj binding)
    (cond-> record init (assoc :init (project-expression state init)))))

(defn- project-expression [{:keys [cells definitions] :as state}
                           {:keys [op facts value name use ordinal test then else bindings body]}]
  (let [cell (get cells (:form facts))
        record (assoc (consume! state facts) :tag op)]
    (case op
      :literal (do (check! (= value (:value cell)) :literal)
                   (assoc record :value value))
      :local (do (check! (and use (= use (:use cell) (get @definitions ordinal))
                              (= name (:value cell)))
                         :resolved-read)
                 (assoc record :name (str name) :ordinal ordinal))
      :if (assoc record :test (project-expression state test)
                 :then (project-expression state then)
                 :else (project-expression state else))
      :let (assoc record :bindings (mapv (partial project-binding state) bindings)
                  :body (project-expression state body))
      (check! false :unknown-scalar-operation))))

(defn project
  "Export only replayed C6 facts, then require exact equality to the
   independent source occurrence tree before computing any portable IDs."
  [input core source]
  (let [function (:function core)
        cells (:forms input)
        state {:cells cells :seen (volatile! #{}) :definitions (volatile! [])}
        facts {:text (:text source) :digest (get-in core [:parents :source])
               :export-span (get-in core [:parents :export-span])
               :function-span (:span function)
               :parameters (mapv (partial project-binding state) (:parameters function))
               :body (project-expression state (:body function))}]
    (check! (and (= :uniform/checked-core-selector (:kind core))
                 (= (:parents input) (:parents core))
                 (= (:policy input) (:policy core))
                 (= [(:function-id input) (:function-syntax input) (:function-binding input)
                     'choose 'I64 [] [] [] []]
                    ((juxt :form :syntax :binding :name :result :effects :capabilities
                           :exits :captures) function))
                 (= (:binding-count core) (count @(:definitions state)))
                 (= facts source))
            :checked-source-correspondence)
    (let [result ((requiring-resolve 'uniform.compiler.checked-core-export/project) facts)]
      (check! (and ((requiring-resolve 'uniform.compiler.checked-core-export/verify-package) result)
                   (every? uc01/digest-string? (:request-ids result)))
              :closed-portable-export)
      result)))

(defn commitments
  "A commitment is the input to a possible future signature. It explicitly
   carries no issuer or permission. Request IDs cover the complete request."
  [{:keys [package request-ids]}]
  (let [header (select-keys package ["kind" "schema" "status"])]
    (mapv (fn [request request-id]
            (check! (and (nil? (get request "seal")) (= [] (get request "grants"))
                         (= request-id (uc01/identity "request" request)))
                    :unsigned-request)
            {:target (get request "target") :request-id request-id
             :authorization (uc01/identity "authorization" (assoc header "request" request))})
          (get package "requests") request-ids)))

(def ^:private evidence-join-keys
  #{"authority" "bindingReport" "bindings" "builderPins" "identityReport"
    "kind" "ownerHashes" "producerReport" "requests" "schema" "sites"
    "status" "subjects"})

(def ^:private producer-fact-keys
  #{:form :syntax :span :type :effects :capabilities :exits :ownership
    :lifetime :safety :checks})
(def ^:private producer-report-keys
  #{"artifactId" "bindingId" "builderPins" "checks" "diagnostics" "id"
    "inputIds" "ownerHashes" "rawReportId" "requestCount" "semanticAuthority"
    "status" "version"})

(defn- evidence-text [value where]
  (let [text (cond
               (string? value) value
               (keyword? value) (when (nil? (namespace value)) (name value))
               (symbol? value) (when (nil? (namespace value)) (name value))
               :else nil)]
    (check! (and text (not (str/blank? text))) [:evidence-text where])
    text))

(defn- evidence-vector [value where]
  (check! (vector? value) [:evidence-vector where])
  (mapv evidence-text value (range)))

(defn- producer-facts [facts projected-form-id where]
  (check! (and (map? facts) (= producer-fact-keys (set (keys facts))))
          [:producer-fact-shape where])
  (let [span (:span facts)]
    (check! (and (vector? span) (= 2 (count span))
                 (every? integer? span) (<= 0 (first span) (second span)))
            [:producer-span where])
    (check! (and (uc01/digest-string? projected-form-id)
                 (uc01/digest-string? (:syntax facts)))
            [:producer-coordinate where])
    (let [capabilities (evidence-vector (:capabilities facts) [where :capabilities])
          checks (evidence-vector (:checks facts) [where :checks])
          effects (evidence-vector (:effects facts) [where :effects])
          exits (evidence-vector (:exits facts) [where :exits])
          lifetime (evidence-text (:lifetime facts) [where :lifetime])
          ownership (evidence-text (:ownership facts) [where :ownership])
          safety (evidence-text (:safety facts) [where :safety])
          type (evidence-text (:type facts) [where :type])]
      (check! (and (= [] capabilities) (= [] checks) (= [] effects) (= [] exits)
                   (= "activation" lifetime) (= "copy" ownership)
                   (= "proven-safe" safety) (contains? #{"Bool" "I64"} type))
              [:m1-producer-facts where])
      {"capabilities" capabilities
       "checks" checks
       "effects" effects
       "exits" exits
       "lifetime" lifetime
       "ownership" ownership
       "safety" safety
       "span" (mapv str span)
       "form" projected-form-id
       "syntax" (:syntax facts)
       "type" type})))

(defn- expression-op [expression]
  (or (:op expression) (:tag expression)))

(defn- expression-children [expression]
  (case (expression-op expression)
    :if [(:test expression) (:then expression) (:else expression)]
    :let (vec (concat (map :init (:bindings expression)) [(:body expression)]))
    (:literal :local) []
    (do (check! false [:producer-expression (expression-op expression)]) [])))

(defn- producer-site-preorder [root]
  (loop [pending [root] result []]
    (if (seq pending)
      (let [expression (peek pending)
            children (expression-children expression)]
        (recur (into (pop pending) (reverse children)) (conj result expression)))
      result)))

(defn- producer-binder-preorder [root]
  (loop [pending [[:expression root]] result []]
    (if (seq pending)
      (let [[kind value] (peek pending)
            rest (pop pending)]
        (if (= kind :binder)
          (recur rest (conj result value))
          (let [more (if (= :let (expression-op value))
                       (concat (mapcat (fn [binding]
                                         [[:binder binding] [:expression (:init binding)]])
                                       (:bindings value))
                               [[:expression (:body value)]])
                       (map #(vector :expression %) (expression-children value)))]
            (recur (into rest (reverse more)) result))))
      result)))

(defn- owner-digest-map [owners where]
  (check! (and (map? owners) (seq owners)) [:owner-map where])
  (let [normalized
        (into (sorted-map)
              (map (fn [[owner digest]]
                     (let [name (evidence-text owner [where :owner])]
                       (check! (uc01/digest-string? digest) [:owner-digest [where name]])
                       [name digest])))
              owners)]
    (check! (= (count owners) (count normalized)) [:duplicate-owner-name where])
    normalized))

(defn- wire-json-value? [value]
  (cond
    (or (nil? value) (boolean? value) (string? value) (integer? value))
    (nil? (meta value))

    (vector? value)
    (and (nil? (meta value)) (every? wire-json-value? value))

    (map? value)
    (and (nil? (meta value))
         (every? (fn [[key item]] (and (string? key) (wire-json-value? item))) value))

    :else false))

(defn- producer-fact-rows [candidate]
  (let [producer (:producer candidate)
        function (get-in producer [:checked-core :function])
        root (:body function)
        nodes (producer-site-preorder root)
        binders (vec (concat (:parameters function) (producer-binder-preorder root)))
        package (:package candidate)
        coordinates (get-in producer [:parent-projection :resolved :coordinates])
        core (get package "core")
        canonical-nodes (get core "nodes")
        canonical-bindings (get core "bindings")
        identity-rows (into {} (map (juxt #(get % "subject") identity)
                                    (get-in producer [:identity-report "rows"])))
        binding-joins (get-in producer [:binding-report "bindingJoins"])
        ;; Keep every occurrence. A last-wins map would hide duplicate reads.
        reads-by-site (group-by #(get % "canonicalNode")
                                (mapcat #(get % "uses") binding-joins))
        lifetime-scopes (into {} (map (juxt #(get % "id") #(get % "scope"))
                                      (get core "lifetimes")))
        origins (into {} (map (juxt #(get % "site") identity)
                              (get-in package ["provenance" "origins"])))]
    (check! (and (map? function) (vector? canonical-nodes) (vector? canonical-bindings)
                 (= (count nodes) (count canonical-nodes))
                 (= (count binders) (count canonical-bindings))
                 (= (count identity-rows)
                    (count (get-in producer [:identity-report "rows"])))
                 (= (count binders) (count binding-joins)))
            :producer-subject-count)
    {:sites
     (mapv (fn [index expression canonical]
             (let [facts (:facts expression)
                   id (str "n" index)
                   origin (get origins id)
                   projected-form-id (get-in coordinates [(:form facts) :projected-form-id])
                   projected-syntax-id (get-in coordinates [(:form facts) :projected-syntax-id])
                   identity-row (get identity-rows id)
                   producer-node (get identity-row "node")
                   read-joins (get reads-by-site id [])
                   checked-facts (producer-facts facts projected-form-id [:site id])]
               (check! (and (= id (get canonical "id"))
                            (= "site" (get identity-row "class"))
                            (uc01/digest-string? producer-node)
                            (= (get identity-row "portableOrigin") (get origin "id"))
                            (= (:syntax facts) projected-syntax-id)
                            (= (evidence-text (expression-op expression) [:site id :tag])
                               (get canonical "tag"))
                            (= (get canonical "type") (get checked-facts "type"))
                            (= (get canonical "effects") (get checked-facts "effects"))
                            (= (get canonical "requires") (get checked-facts "capabilities"))
                            (= (get canonical "exits") (get checked-facts "exits"))
                            (= (get canonical "checks") (get checked-facts "checks"))
                            (= (get canonical "safety") (get checked-facts "safety"))
                            origin
                            (= (get checked-facts "span")
                               [(get origin "start") (get origin "end")])
                            (if (= "local" (get canonical "tag"))
                              (and (= 1 (count read-joins))
                                   (= producer-node
                                      (get-in (first read-joins) ["producerRead" "key" "node"]))
                                   (= (:syntax facts)
                                      (get-in (first read-joins)
                                              ["producerUse" "key" "syntaxId"])))
                              (empty? read-joins)))
                       [:site-join id])
               {"canonicalId" id
                "origin" (get origin "id")
                "producerFacts" checked-facts
                "producerMapping" {"formId" (evidence-text (:form facts) [:site id :form])
                                    "producerId" producer-node
                                    "projectedFormId" projected-form-id
                                    "syntaxId" projected-syntax-id}
                "tag" (get canonical "tag")}))
           (range) nodes canonical-nodes)
     :bindings
     (mapv (fn [index binding canonical]
             (let [facts (:facts binding)
                   id (str "b" index)
                   origin (get origins id)
                   producer-binding (:binding binding)
                   identity-row (get identity-rows id)
                   producer-node (get identity-row "node")
                   binding-join (get binding-joins index)
                   resolved-binding-id (get-in binding-join
                                               ["producerBinding" "key" "bindingId"])
                   producer-definition-node (get-in binding-join
                                                    ["producerDefinition" "key" "node"])
                   projected-form-id (get-in coordinates [(:form facts) :projected-form-id])
                   projected-syntax-id (get-in coordinates [(:form facts) :projected-syntax-id])
                   checked-facts (producer-facts facts projected-form-id [:binding id])
                   expected-role (if (< index (count (:parameters function))) "param" "let")]
               (check! (and (= id (get canonical "id")) origin
                            (= "binder" (get identity-row "class"))
                            (uc01/digest-string? producer-node)
                            (= producer-node producer-definition-node)
                            (uc01/digest-string? resolved-binding-id)
                            (= (:syntax facts) projected-syntax-id)
                            (uc01/digest-string? producer-binding)
                            (= id (get binding-join "canonicalBinding"))
                            (= (get origin "id") (get binding-join "origin"))
                            (= (get checked-facts "span")
                               [(get origin "start") (get origin "end")])
                            (= (get canonical "type") (get checked-facts "type"))
                            (= (get canonical "role") expected-role)
                            (= (get canonical "mode") (get checked-facts "ownership"))
                            (= (get lifetime-scopes (get canonical "lifetime"))
                               (get checked-facts "lifetime"))
                            (or (not= "param" expected-role)
                                (= "r0" (get canonical "site"))))
                       [:binding-join id])
               {"canonicalId" id
                "origin" (get origin "id")
                "producerFacts" checked-facts
                "producerMapping" {"bindingId" producer-binding
                                   "formId" (evidence-text (:form facts) [:binding id :form])
                                    "producerId" producer-node
                                    "projectedFormId" projected-form-id
                                    "resolvedBindingId" resolved-binding-id
                                    "syntaxId" projected-syntax-id}
                "role" (get canonical "role")}))
           (range) binders canonical-bindings)}))

(defn- request-evidence-rows [candidate ids]
  (let [requests (get-in candidate [:package "requests"])]
    (check! (and (vector? requests) (= 2 (count requests))
                 (vector? ids) (= 2 (count ids))) :evidence-request-count)
    (mapv (fn [request request-id]
            (check! (and (= request-id (uc01/identity "request" request))
                         (nil? (get request "seal"))
                         (= [] (get request "grants")))
                    [:evidence-request request-id])
            {"request" request "requestId" request-id})
          requests ids)))

(defn- validate-wire-package! [candidate]
  (check! (and (map? candidate) (nil? (meta candidate))
               (map? (:package candidate)) (nil? (meta (:package candidate)))
               (instance? (class (byte-array 0)) (:bytes candidate))
               (vector? (:request-ids candidate)) (= 2 (count (:request-ids candidate))))
          :candidate-shape)
  (let [package (:package candidate)
        bytes (:bytes candidate)
        canonical (uc01/canonical-bytes package)
        verifier (requiring-resolve 'uniform.compiler.checked-core-export/verify-package)
        entry-verifier (requiring-resolve
                        'uniform.compiler.checked-core-export/validate-entry-request)]
    (check! (and (= (:digest candidate) (uc01/sha256 canonical))
                 (java.util.Arrays/equals ^bytes bytes ^bytes canonical))
            :package-byte-identity)
    (check! (verifier candidate) :package-structure)
    (doseq [[request request-id] (map vector (get package "requests") (:request-ids candidate))]
      (let [selection {:module (get-in package ["core" "modules" 0 "name"])
                       :export (get-in package ["core" "declarations" 0 "name"])
                       :entry (get request "entry")
                       :target (get request "target")
                       :profile (get request "profile")
                       :parameter-types (get-in package ["core" "entries" 0 "signature" "params"])
                       :result-type (get-in package ["core" "entries" 0 "signature" "result"])}
            graph (entry-verifier bytes package selection)
            binders (into {} (map (juxt #(get % "id") identity)
                                  (get-in package ["core" "bindings"])))
            expected-parameters
            (mapv (fn [ordinal id]
                    (let [binding (get binders id)]
                      {:ordinal ordinal :binding id :site (get binding "site")
                       :type (get binding "type")}))
                  (range) (get-in package ["core" "functions" 0 "cases" 0 "params"]))
            expected-bindings
            (mapv (fn [binding]
                    {:id (get binding "id") :role (get binding "role")
                     :site (get binding "site") :type (get binding "type")
                     :mode (get binding "mode") :lifetime (get binding "lifetime")})
                  (get-in package ["core" "bindings"]))]
        (check! (and (= request-id (uc01/identity "request" request))
                     (= :validated (:status graph)) (= :none (:authority graph))
                     (= request-id (:request-id graph))
                     (= (get request "entry") (:entry-id graph))
                     (= (get request "target") (:target graph))
                     (= (get request "profile") (:profile graph))
                     (= expected-parameters (:parameters graph))
                     (= expected-bindings (:bindings graph))
                     (= (get-in package ["core" "entries" 0 "signature" "result"])
                        (:result-type graph)))
                [:request-entry-join request-id])))
    true))

(defn- evidence-join-value [candidate]
  (let [package (:package candidate)
        producer (:producer candidate)
        verification (:verification producer)
        checked-core (:checked-core producer)
        raw-report (:c6-report producer)
        parent (:parents checked-core)
        ids (get package "integrity")
        binding-report (:binding-report producer)
        identity-report (:identity-report producer)
        joins (producer-fact-rows candidate)
        requests (request-evidence-rows candidate (:request-ids candidate))
        producer-report {"artifactId" (:artifact-id checked-core)
                         "bindingId" (:binding-id verification)
                         "builderPins" (owner-digest-map (:builder-pins verification)
                                                         :report-builder-pins)
                         "checks" (evidence-vector (:checks verification) :checks)
                         "diagnostics" (evidence-vector (:diagnostics verification) :diagnostics)
                         "id" (:id verification)
                         "inputIds" (evidence-vector (:input-ids verification) :input-ids)
                         "ownerHashes" (owner-digest-map (:owner-hashes verification)
                                                        :report-owner-hashes)
                         "rawReportId" (:raw-report-id verification)
                         "requestCount" (str (:request-count verification))
                         "semanticAuthority" (evidence-text (:semantic-authority verification)
                                                             :semantic-authority)
                         "status" (evidence-text (:status verification) :status)
                         "version" (str (:version verification))}
        report
        {"authority" "none"
         "bindingReport" binding-report
         "bindings" (:bindings joins)
         "builderPins" (owner-digest-map (:builder parent) :builder-pins)
         "identityReport" identity-report
         "kind" "uniform.checked-core.evidence-join"
         "ownerHashes" (owner-digest-map (:owners parent) :owner-hashes)
         "producerReport" producer-report
         "requests" requests
         "schema" "0.1.0"
         "sites" (:sites joins)
         "status" "validated"
         "subjects" {"bindingReportId" (:binding-report-digest producer)
                      "coreId" (get ids "coreId")
                      "entryId" "e0"
                      "evidenceId" (get ids "evidenceId")
                      "identityReportId" (:identity-report-digest producer)
                      "packageDigest" (:digest candidate)
                      "producerId" (:producer-id candidate)
                      "provenanceId" (get ids "provenanceId")
                      "sourceDigest" (get-in package ["provenance" "sources" 0 "digest"])
                      "sourceId" (get ids "sourceId")}}]
    (validate-wire-package! candidate)
    ;; Do not trust an internally rehashed table. Replay the C5/C6
    ;; coordinate projection, including every ordered operand and payload.
    (let [projection (try
                       (checked-bindings/verify-local-tables! package producer)
                       (checked-bindings/project (:binding-producer-tables producer) package)
                       (catch clojure.lang.ExceptionInfo e
                         (check! false [:u05-identity-reprojection (:id (ex-data e))]))
                       (catch Exception _
                         (check! false :u05-identity-reprojection)))]
      (check! (and (= (:report projection) binding-report)
                   (= (:digest projection) (:binding-report-digest producer))
                   (java.util.Arrays/equals ^bytes (:bytes projection)
                                            ^bytes (uc01/canonical-bytes binding-report)))
              :u05-binding-report))
    (check! (= producer-report-keys (set (keys producer-report)))
            :producer-report-shape)
    (let [source-digest (get-in package ["provenance" "sources" 0 "digest"])
          resolved (get-in producer [:parent-projection :resolved])]
    (check! (and (= :passed (:status verification))
                 (= :uniform-source (:semantic-authority verification))
                 (= 1 (:request-count verification))
                 (vector? (:diagnostics verification))
                 (empty? (:diagnostics verification))
                 (= [:fresh-template-replay :exact-digest-request-replay
                     :bounded-pure-c6-c10-scope]
                    (:checks verification))
                 (map? raw-report)
                 (= #{:artifact-template :checks :diagnostics :digest-graph-root
                      :digest-graph-roots :request-count :semantic-authority :status}
                    (set (keys raw-report)))
                 (= [:passed :uniform-source (:checks verification)
                     (:diagnostics verification) (:request-count verification)]
                    ((juxt :status :semantic-authority :checks :diagnostics :request-count)
                     raw-report))
                 (uc01/digest-string? (:id verification))
                 (uc01/digest-string? (:binding-id verification))
                 (uc01/digest-string? (:raw-report-id verification))
                 (= 1 (:version verification))
                 (vector? (:input-ids verification))
                 (every? uc01/digest-string? (:input-ids verification))
                 (= (owner-digest-map (:owners parent) :owner-hashes)
                    (owner-digest-map (:owner-hashes verification) :verification-owner-hashes))
                 (= (owner-digest-map (:builder parent) :builder-pins)
                    (owner-digest-map (:builder-pins verification) :verification-builder-pins))
                 (uc01/digest-string? (:artifact-id checked-core))
                 (map? binding-report) (map? identity-report)
                 (uc01/digest-string? (:binding-report-digest producer))
                 (uc01/digest-string? (:identity-report-digest producer))
                 (= source-digest (get-in checked-core [:parents :source]))
                 (= source-digest (get-in report ["subjects" "sourceDigest"]))
                 (= (get-in checked-core [:parents :c5]) (:sh06-artifact-id resolved))
                 (= (get-in checked-core [:parents :resolution])
                    (:sh06-semantic-projection-id resolved))
                 (= "uniform.export.bindings.0" (get binding-report "kind"))
                 (= (get ids "coreId") (get binding-report "coreId"))
                 (= (get ids "sourceId") (get binding-report "sourceId"))
                 (= (get ids "provenanceId") (get binding-report "provenanceId"))
                 (= (:artifact-id checked-core) (get binding-report "producerCore"))
                 (= (:id verification) (get binding-report "producerReport"))
                 (= "uniform.export.subjects.0" (get identity-report "kind"))
                 (= (get ids "coreId") (get identity-report "coreId"))
                 (= (get ids "sourceId") (get identity-report "sourceId"))
                 (= (get ids "provenanceId") (get identity-report "provenanceId"))
                 (= (:artifact-id checked-core) (get identity-report "producerCore"))
                 (= (:id verification) (get identity-report "producerReport"))
                 (= (uc01/sha256 (uc01/canonical-bytes binding-report))
                    (:binding-report-digest producer))
                 (= (uc01/sha256 (uc01/canonical-bytes identity-report))
                    (:identity-report-digest producer))
                 (uc01/digest-string? (:producer-id candidate))
                 (= (:digest candidate)
                    (uc01/sha256 ^bytes (:bytes candidate))))
            :verified-producer-report))
    report))

(defn create-evidence-join
  "Create a private deterministic evidence sidecar for one freshly produced
   selector. The input's C6-C10 report and source joins remain bound by the
   producer record. The sidecar carries no authority or signature."
  [candidate]
  (check! (and (map? candidate) (map? (:package candidate)) (map? (:producer candidate)))
          :evidence-candidate-shape)
  (let [report (evidence-join-value candidate)
        bytes (uc01/canonical-bytes report)]
    {:report report
     :bytes bytes
     :digest (uc01/sha256 bytes)
     :report-id (uc01/identity "uniform-evidence-join" report)}))

(defn validate-evidence-join
  "Check a supplied evidence sidecar against one producer record and the
   unchanged UC01 package. This checks local identity, order and fact joins.
   Source freshness requires the application API that replays the producer."
  [candidate sidecar]
  (check! (and (map? sidecar) (nil? (meta sidecar))
               (= #{:report :bytes :digest :report-id} (set (keys sidecar))))
          :evidence-sidecar-shape)
  (let [{:keys [report bytes digest report-id]} sidecar]
    ;; Check the carrier before asking the canonical encoder to inspect it, so
    ;; malformed supplied sidecars receive a compiler refusal instead of an
    ;; implementation exception from the encoder or byte-array operations.
    (check! (and (map? report) (nil? (meta report))
                 (= evidence-join-keys (set (keys report)))
                 (wire-json-value? report)
                 (instance? (class (byte-array 0)) bytes)
                 (uc01/digest-string? digest)
                 (uc01/digest-string? report-id))
            :evidence-report-shape)
    (try
      (let [canonical (uc01/canonical-bytes report)
            expected (evidence-join-value candidate)]
        (check! (and (java.util.Arrays/equals ^bytes canonical ^bytes bytes)
                     (= digest (uc01/sha256 canonical))
                     (= report-id (uc01/identity "uniform-evidence-join" report)))
                :evidence-sidecar-integrity)
        (check! (= expected report) :evidence-subject-mismatch)
        {:status :validated :authority :none :source-freshness :not-checked
         :digest digest :report-id report-id})
      (catch clojure.lang.ExceptionInfo error
        (throw error))
      (catch Exception _
        (throw (ex-info "Checked Core evidence sidecar is malformed"
                        {:id "U05-EVIDENCE-MALFORMED"}))))))

(def ^:private preauthorization-plan-keys
  #{"authority" "evidence" "exportJoin" "integrity" "kind" "requests"
    "requestIds" "schema" "status" "studyPackageDigest"})

(def ^:private export-join-keys
  #{"bindings" "builderPins" "coreId" "kind" "ownerHashes" "producerCore"
    "producerReport" "sites" "sourceDigest" "sourceId" "provenanceId"})

(defn- export-join-projection [evidence-report]
  {"bindings" (get evidence-report "bindings")
   "builderPins" (get evidence-report "builderPins")
   "coreId" (get-in evidence-report ["subjects" "coreId"])
   "kind" "uniform.export.subjects.join.0"
   "ownerHashes" (get evidence-report "ownerHashes")
   "producerCore" (get-in evidence-report ["producerReport" "artifactId"])
   "producerReport" (get-in evidence-report ["producerReport" "bindingId"])
   "sites" (get evidence-report "sites")
   "sourceDigest" (get-in evidence-report ["subjects" "sourceDigest"])
   "sourceId" (get-in evidence-report ["subjects" "sourceId"])
   "provenanceId" (get-in evidence-report ["subjects" "provenanceId"])})

(defn- plan-evidence [candidate evidence-report export-join]
  (let [study-evidence (get-in candidate [:package "evidence"])
        producer-report (get evidence-report "producerReport")
        owner (get-in producer-report ["ownerHashes" "checked-core"])
        input-ids (get producer-report "inputIds")
        values-by-key (fn [m] (mapv val (sort-by key m)))
        export-digest (uc01/sha256 (uc01/canonical-bytes export-join))
        c6-row {"dependencies" ["C5"]
                "digest" (get producer-report "id")
                "inputs" input-ids
                "outcome" "passed"
                "producer" (str "uniform.c6-c10.selector/" owner)
                "stage" "C6"
                "version" (get producer-report "version")}
        export-inputs
        (vec (distinct (concat [(get producer-report "id")
                                (get producer-report "bindingId")
                                (get export-join "producerCore")
                                (get export-join "coreId")
                                (get export-join "sourceId")
                                (get export-join "provenanceId")
                                (get export-join "sourceDigest")]
                               (values-by-key (get export-join "ownerHashes"))
                               (values-by-key (get export-join "builderPins")))))
        export-row {"dependencies" ["C6" "C7" "C8" "C9" "C10"]
                    "digest" export-digest
                    "inputs" export-inputs
                    "outcome" "passed"
                    "producer" "uniform.export.subjects.0"
                    "stage" "export"
                    "version" "0.1.0"}
        passes (get study-evidence "passes")
        c6-count (count (filter #(= "C6" (get % "stage")) passes))
        export-count (count (filter #(= "export" (get % "stage")) passes))]
    (check! (and (= 1 c6-count) (= 1 export-count)
                 (= "design" (get study-evidence "trust"))
                 (nil? (get study-evidence "seal")))
            :study-evidence-shape)
    (assoc study-evidence "passes"
           (mapv (fn [pass]
                   (case (get pass "stage")
                     "C6" c6-row
                     "export" export-row
                     pass))
                 passes))))

(defn- preauthorization-plan-value [candidate evidence-report]
  (let [export-join (export-join-projection evidence-report)
        evidence (plan-evidence candidate evidence-report export-join)
        integrity (get-in candidate [:package "integrity"])
        evidence-id (uc01/identity "evidence" evidence)
        plan-integrity {"coreId" (get integrity "coreId")
                        "evidenceId" evidence-id
                        "provenanceId" (get integrity "provenanceId")
                        "sourceId" (get integrity "sourceId")}
        study-requests (get-in candidate [:package "requests"])
        requests (mapv #(assoc % "evidenceId" evidence-id) study-requests)
        request-ids (mapv #(uc01/identity "request" %) requests)]
    (check! (and (vector? study-requests) (= 2 (count study-requests))
                 (= ["js-ts" "silicon-i64"] (mapv #(get % "target") requests))
                 (every? #(and (nil? (get % "seal")) (= [] (get % "grants"))) requests)
                 (every? uc01/digest-string? (vals plan-integrity))
                 (= (count request-ids) (count (set request-ids))))
            :preauthorization-request-closure)
    {"authority" "none"
     "evidence" evidence
     "exportJoin" export-join
     "integrity" plan-integrity
     "kind" "uniform.checked-core.preauthorization-plan"
     "requests" requests
     "requestIds" request-ids
     "schema" "0.1.0"
     "status" "proposal"
     "studyPackageDigest" (:digest candidate)}))

(defn create-preauthorization-plan
  "Create an unsigned private plan whose evidence and two request IDs are
   derived from the unchanged study package and fresh producer evidence."
  [candidate evidence]
  (validate-evidence-join candidate evidence)
  (let [plan (preauthorization-plan-value candidate (:report evidence))
        bytes (uc01/canonical-bytes plan)]
    {:plan plan :bytes bytes :digest (uc01/sha256 bytes)
     :plan-id (uc01/identity "uniform-checked-core-preauthorization-plan" plan)}))

(defn validate-preauthorization-plan
  "Recompute plan evidence, export projection and both ordered request
   preimages. Validation is local and grants no target authority."
  [candidate evidence plan-wrapper]
  (validate-evidence-join candidate evidence)
  (check! (and (map? plan-wrapper) (nil? (meta plan-wrapper))
               (= #{:plan :bytes :digest :plan-id} (set (keys plan-wrapper))))
          :preauthorization-wrapper-shape)
  (let [{:keys [plan bytes digest plan-id]} plan-wrapper]
    (check! (and (map? plan) (= preauthorization-plan-keys (set (keys plan)))
                 (map? (get plan "exportJoin"))
                 (= export-join-keys (set (keys (get plan "exportJoin"))))
                 (wire-json-value? plan)
                 (instance? (class (byte-array 0)) bytes)
                 (uc01/digest-string? digest) (uc01/digest-string? plan-id))
            :preauthorization-plan-shape)
    (try
      (let [canonical (uc01/canonical-bytes plan)
            expected (preauthorization-plan-value candidate (:report evidence))]
        (check! (and (java.util.Arrays/equals ^bytes canonical ^bytes bytes)
                     (= digest (uc01/sha256 canonical))
                     (= plan-id (uc01/identity
                                 "uniform-checked-core-preauthorization-plan" plan)))
                :preauthorization-integrity)
        (check! (= expected plan) :preauthorization-subject-mismatch)
        {:status :proposal :authority :none :source-freshness :not-checked
         :digest digest :plan-id plan-id
         :evidence-id (get-in plan ["integrity" "evidenceId"])
         :request-ids (get plan "requestIds")})
      (catch clojure.lang.ExceptionInfo error
        (throw error))
      (catch Exception _
        (throw (ex-info "Checked Core preauthorization plan is malformed"
                        {:id "U05-PREAUTHORIZATION-MALFORMED"}))))))
