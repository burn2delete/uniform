(ns uniform.reader.projection-test
  "Execute the Uniform projection owner independently of selector matching."
  (:require [clojure.edn :as edn]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]))

(def ^:private plan
  (delay
    (let [path "language/compiler/src/uniform/compiler/reader_projection.uform"
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan
       emitter path (slurp path :encoding "UTF-8")))))

(defn- invoke [function & args]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :reader-projection-test :compiler-artifact-plan? true}
   @plan function (vec args)))

(deftest portable-comparison-checks-every-arity-without-relying-on-row-order
  (let [unary {:name 'encode :arity 1 :parameter-types [:uniform/i64]
               :result-type :uniform/i64 :latent-effects #{} :throws #{} :capabilities #{}}
        binary (assoc unary :arity 2 :parameter-types [:uniform/i64 :uniform/bool]
                      :latent-effects #{:error/raise} :throws #{:error/numeric})
        other (assoc unary :name 'decode)
        signatures [unary binary other]
        compare-rows (fn [reference observed]
                       (invoke 'rc-compare-apis
                               [{:target :jvm :exports reference}
                                {:target :js-ts :exports observed}]))]
    (doseq [candidate [[unary binary other] [other binary unary] [binary unary other]]]
      (is (= {:status :accepted :signatures signatures}
             (compare-rows signatures candidate))))
    (doseq [missing [[unary other] [binary other] [unary binary]]]
      (is (= "RC-PORTABILITY" (:id (compare-rows signatures missing))))
      (is (= "RC-PORTABILITY" (:id (compare-rows missing signatures)))))
    (doseq [changed [(assoc binary :name 'renamed)
                     (assoc binary :parameter-types [:uniform/bool :uniform/i64])
                     (assoc binary :result-type :uniform/bool)
                     (assoc binary :latent-effects #{})
                     (assoc binary :throws #{})
                     (assoc binary :capabilities #{:io/stdout})]]
      (is (= "RC-PORTABILITY" (:id (compare-rows signatures [unary changed other])))))
    (doseq [invalid [[unary unary] [unary (assoc unary :result-type :uniform/bool)]
                     [(assoc binary :arity 1)]
                     [(assoc unary :parameter-types [nil])]]]
      (is (= "RC-PORTABILITY" (:id (compare-rows invalid invalid)))))))

(deftest reader-registry-is-closed
  (let [{:keys [revision platforms backends]}
        (edn/read-string (slurp "contracts/reader-platforms.edn" :encoding "UTF-8"))
        entries (set (keys platforms))]
    (is (= "uniform.platforms/1" revision))
    (is (= #{:target :runtime :os :arch :hardware :platform}
           (set (map :dimension (vals platforms)))))
    (doseq [[target {:keys [selectors platforms]}] backends]
      (is (contains? platforms target))
      (is (set/subset? platforms selectors))
      (is (set/subset? selectors entries)))
    (is (contains? entries :uniform-board))
    (is (not-any? #(contains? (:platforms %) :uniform-board) (vals backends)))))

(defn- node [kind & children]
  {:kind kind :children (vec children)})

(defn- leaf [v]
  {:kind (if (keyword? v) :keyword :symbol) :children [] :scalar v})

(deftest authorize-the-unconditional-header
  (let [graph {:ns (node :list :head :module :t) :head (leaf 'ns) :module (leaf 'm)
               :t (node :list :targets :dest) :targets (leaf :targets)
               :dest (node :set :j :s) :j (leaf :jvm) :s (leaf :js-ts)
               :h (leaf :silicon-i64) :choice (node :reader-conditional :args)
               :args (node :list :j :t :s :t)}
        authorize #(invoke 'rc-authority % [:ns] :jvm)]
    (is (= #{:jvm :js-ts} (:targets (authorize graph))))
    (doseq [invalid [(node :set :j :j) (node :set :s) (node :set :s :h) (node :vector :j)]]
      (is (= "RC-TARGET" (:id (authorize (assoc graph :dest invalid))))))
    (is (= "RC-AUTHORITY" (:id (authorize (assoc graph :dest (node :set :j :choice))))))
    (is (= "RC-AUTHORITY" (:id (authorize (assoc graph :ns (node :list :head :module :choice))))))
    (is (= "RC-AUTHORITY" (:id (invoke 'rc-authority
                                       (assoc graph :args (node :list :j :s :s :ns)) [:choice] :jvm))))))

(def ^:private nested
  {:outer (node :reader-conditional :pairs)
   :pairs (node :list :j :body :s :other)
   :j (leaf :jvm) :s (leaf :js-ts)
   :body (node :vector :x :insert :y)
   :x (leaf 'x) :y (leaf 'y) :z (leaf 'z)
   :insert (node :reader-splice :ipairs)
   :ipairs (node :list :j :extra :s :none)
   :extra (node :list :z) :none (node :vector)
   :other (node :reader-conditional :error)
   :error (node :list :j :hidden) :hidden (leaf 'unbound)})

(deftest splice-edges-preserve-original-occurrences
  (let [choice {:status :accepted :index 0}
        choices {:outer choice :insert choice
                 :other {:status :rejected :id "RC-NO-MATCH"}}
        run #(invoke 'rc-project %1 [:outer] %2)
        result (run nested choices)
        empty-result (run nested (assoc-in choices [:insert :index] 1))]
    (is (= :accepted (:status result)))
    (is (= [:body :x :z :y] (:selected-occurrences result)))
    (is (= [:x :z :y] (get-in result [:edges :body])))
    (is (= [[:body] [:z]] (mapv :inserted (:decisions result))))
    (is (= [:body :x :y] (:selected-occurrences empty-result)))
    (is (= [[:body] []] (mapv :inserted (:decisions empty-result))))
    (testing "only selected errors escape"
      (is (= "RC-NO-MATCH" (:id (run nested (assoc-in choices [:outer :index] 1))))))
    (testing "recheck sequence legality after insertion"
      (is (= "RC-MAP" (:id (run (assoc-in nested [:body :kind] :map) choices))))
      (is (= "RC-POSITION"
             (:id (run (assoc nested :body (node :abbreviation :insert)) choices)))))))

(deftest selected-metadata-is-validated-on-projected-children
  (let [selector-pairs (node :list :jvm :right :default :wrong)
        base {:wrapper (node :metadata-wrapper :metadata :target)
              :metadata (node :map :key :choice)
              :key (leaf :k)
              :choice (node :reader-conditional :pairs)
              :pairs selector-pairs
              :jvm (leaf :jvm) :default (leaf :default)
              :right (leaf :right) :wrong (leaf :wrong)
              :target (leaf 'f)}
        choice {:status :accepted :index 0}
        map-value (invoke 'rc-project base [:wrapper] {:choice choice})
        direct (invoke 'rc-project
                       (assoc base :metadata (node :reader-conditional :pairs))
                       [:wrapper] {:metadata choice})
        invalid (invoke 'rc-project
                        (-> base
                            (assoc :metadata (node :reader-conditional :invalid-pairs))
                            (assoc :invalid-pairs (node :list :jvm :number :default :right))
                            (assoc :number {:kind :integer :children [] :scalar 17}))
                        [:wrapper] {:metadata choice})
        reserved (invoke 'rc-project
                         (-> base
                             (assoc :metadata (node :map :choice :one))
                             (assoc :choice (node :reader-conditional :reserved-pairs))
                             (assoc :reserved-pairs
                                    (node :list :jvm :reserved :default :right))
                             (assoc :reserved (leaf :uniform.reader/form-id))
                             (assoc :one {:kind :integer :children [] :scalar 1}))
                         [:wrapper] {:choice choice})
        spliced (invoke 'rc-project
                        (-> base
                            (assoc :metadata (node :map :splice))
                            (assoc :splice (node :reader-splice :splice-pairs))
                            (assoc :splice-pairs
                                   (node :list :jvm :pair-vector :default :other-vector))
                            (assoc :pair-vector (node :vector :key :one))
                            (assoc :other-vector (node :vector :other-key :two))
                            (assoc :one {:kind :integer :children [] :scalar 1})
                            (assoc :other-key (leaf :other))
                            (assoc :two {:kind :integer :children [] :scalar 2}))
                        [:wrapper] {:splice choice})
        odd-splice (invoke 'rc-project
                           (-> base
                               (assoc :metadata (node :map :splice))
                               (assoc :splice (node :reader-splice :splice-pairs))
                               (assoc :splice-pairs
                                      (node :list :jvm :pair-vector :default :other-vector))
                               (assoc :pair-vector (node :vector :key))
                               (assoc :other-vector (node :vector :other-key :two))
                               (assoc :other-key (leaf :other))
                               (assoc :two {:kind :integer :children [] :scalar 2}))
                           [:wrapper] {:splice choice})]
    (is (= :accepted (:status map-value)))
    (is (= [:key :right] (get-in map-value [:edges :metadata])))
    (is (= :accepted (:status direct)))
    (is (= [:right :target] (get-in direct [:edges :wrapper])))
    (doseq [leaf-kind [:integer :string :keyword :boolean :ratio]]
      (let [rejection (invoke 'rc-project (assoc base :target (node leaf-kind))
                              [:wrapper] {:choice choice})]
        (is (= ["C2-METADATA" :target] ((juxt :id :form-id) rejection)))))
    (is (= :accepted
           (:status (invoke 'rc-project
                            (assoc base :target (assoc (node :ratio) :deferred-ratio? true))
                            [:wrapper] {:choice choice}))))
    (is (= "C2-METADATA" (:id invalid)))
    (is (= "C2-METADATA" (:id reserved)))
    (is (= :accepted (:status spliced)))
    (is (= [:key :one] (get-in spliced [:edges :metadata])))
    (is (= "RC-MAP" (:id odd-splice)))))
