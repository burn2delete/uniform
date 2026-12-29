(ns uniform.compiler.selector-evidence
  "Joins from authenticated reader and resolver coordinates to the pure
   selector builder. No input to this adapter grants target authority."
  (:require [uniform.compiler.uc01 :as uc01]))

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
    [id {:id id :syntax syntax :span (span form)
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
