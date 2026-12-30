(ns uniform.reader.portable-api-test
  "The Uniform comparator executes a Stage2 plan and loads the compiler."
  (:require [clojure.test :refer [deftest is]]
            [uniform.compiler.portability :as portability]
            [uniform.compiler.reader-application :as application]
            [uniform.reader.conditionals :as reader]))

(defn- app [target function-name parameter-types result-type effects capabilities]
  (let [core-id (str "sha256:core-" (name target))
        module-id 'demo.portable
        function {:artifact :uniform/mir-function :name function-name :fn-id "root-0"
                  :params (mapv #(str "p" %) (range (count parameter-types)))
                  :param-types parameter-types :returns result-type
                  :latent-effects effects :throws #{} :capabilities capabilities
                  :visibility :public :exported? true}
        core {:artifact :uniform/checked-core :artifact-id core-id
              :source-target target :exports [function-name]
              :root-node-ids ["root-0"] :declaration-order [function-name]
              :functions {function-name "root-0"}
              :source-core-input {:module module-id}}
        mir {:artifact :uniform/mir-module :module-id module-id
             :source-core core-id :source-target target :exports [function-name]
             :function-order [function-name] :functions {function-name function}}]
    {:artifact :uniform/compiler-application :schema-version 1 :status :accepted
     :artifact-id (str "sha256:application-" (name target))
     :source {:content-hash "sha256:shared-source"}
     :source-target target :checked-core core :mir-module mir
     :core-verification {:status :passed :semantic-authority :uniform-source}
     :mir-verification {:status :passed :checked-core-artifact-id core-id
                        :mir-module-id module-id}}))

(deftest portable-comparison-covers-checked-export-contract
  (let [applications {:jvm (app :jvm 'encode [:uniform/i64] :uniform/i64
                                #{:error/raise} #{:io/stdout})
                      :js-ts (app :js-ts 'encode [:uniform/i64] :uniform/i64
                                  #{:error/raise} #{:io/stdout})}
        result (portability/compare-portable-checked-applications
                #{:jvm :js-ts} applications)]
    (is (= :accepted (:status result)))
    (is (= :comparison-only (:authority result)))
    (is (= [:jvm :js-ts] (:declared-targets result)))
    (is (= [{:name 'encode :parameter-types [:uniform/i64]
             :result-type :uniform/i64 :arity 1
             :latent-effects #{:error/raise} :throws #{}
             :capabilities #{:io/stdout}}]
           (:public-api-signatures result)))))

(deftest portable-comparison-rejects-unchecked-or-incomplete-products
  (let [jvm (app :jvm 'encode [:uniform/i64] :uniform/i64 #{} #{})
        js (app :js-ts 'encode [:uniform/i64] :uniform/i64 #{} #{})
        unchecked (assoc js :status :rejected)
        no-types (assoc-in js [:mir-module :functions 'encode :param-types] nil)
        result-unchecked
        (portability/compare-portable-checked-applications
         #{:jvm :js-ts} {:jvm jvm :js-ts unchecked})
        result-incomplete
        (portability/compare-portable-checked-applications
         #{:jvm :js-ts} {:jvm jvm :js-ts no-types})
        missing-target
        (portability/compare-portable-checked-applications
         #{:jvm :js-ts} {:jvm jvm})]
    (is (= :rejected (:status result-unchecked)))
    (is (= "RC-PORTABILITY" (get-in result-unchecked [:diagnostic :id])))
    (is (= :rejected (:status result-incomplete)))
    (is (= :rejected (:status missing-target)))
    (is (= "RC-PORTABILITY" (get-in missing-target [:diagnostic :id])))))

(deftest scalar-comparison-never-drops-a-declaration-or-a-public-function
  (let [base (app :jvm 'encode [:uniform/i64] :uniform/i64 #{} #{})
        extra (assoc (get-in base [:mir-module :functions 'encode])
                     :fn-id "root-1" :params [] :param-types [])
        both (-> base
                 (update-in [:checked-core :root-node-ids] conj "root-1")
                 (update-in [:checked-core :declaration-order] conj 'other)
                 (assoc-in [:checked-core :functions 'other] "root-1")
                 (update-in [:mir-module :function-order] conj 'other)
                 (assoc-in [:mir-module :functions 'other] (assoc extra :name 'other)))
        compare-one #(portability/compare-portable-checked-applications #{:jvm} {:jvm %})]
    (is (= :accepted
           (:status (compare-one (update-in both [:mir-module :functions 'other]
                                            assoc :exported? false :visibility :private)))))
    (doseq [[reason candidate]
            {:undeclared-public both
             :ambiguous-name (assoc-in both [:mir-module :functions 'other] extra)
             :hidden-arity (assoc-in base [:mir-module :functions 'alias] extra)
             :lost-clause (update-in base [:mir-module :function-order] conj 'encode)
             :substituted-root (assoc-in base [:mir-module :functions 'encode :fn-id] "root-1")
             :missing-root (assoc-in base [:checked-core :root-node-ids] [])
             :orphan-root (update-in base [:checked-core :root-node-ids] conj "root-1")
             :unknown-parameter (assoc-in base [:mir-module :functions 'encode :param-types] [nil])}]
      (is (= "RC-PORTABILITY" (get-in (compare-one candidate) [:diagnostic :id])) reason))))

(deftest same-target-versions-compare-against-the-original-module
  ;; Unit-test the matrix join using controlled inputs. The compiler's
  ;; constructor itself never accepts a caller-supplied checked product.
  (let [path "examples/reader-conditionals/portable.uform"
        jvm21 {:schema-version 1 :registry "uniform.platforms/1"
               :target :jvm :platforms {:jvm "21"} :locked? true}
        jvm22 (assoc-in jvm21 [:platforms :jvm] "22")
        primary (assoc (app :jvm 'encode [:uniform/i64] :uniform/i64 #{} #{})
                       :reader-selection {:descriptor jvm21 :declared-targets #{:jvm}
                                          :portable? true :owner-identities (reader/identities)
                                          :source-hash "sha256:shared-source"})
        other (-> primary
                  (assoc :artifact-id "sha256:application-jvm22")
                  (assoc-in [:reader-selection :descriptor] jvm22))
        compare-matrix (fn [second-app]
                         (reader/with-build path [jvm21 jvm22] :reproducible
                           #(try
                              (application/portable-evidence! path primary
                                                              (fn [_ _ _] second-app))
                              (catch clojure.lang.ExceptionInfo e (ex-data e)))))]
    (is (= [jvm21 jvm22] (mapv :descriptor (:configurations (compare-matrix other)))))
    (doseq [[reason changed]
            {:source (-> other
                         (assoc-in [:source :content-hash] "sha256:other")
                         (assoc-in [:reader-selection :source-hash] "sha256:other"))
             :receipt (assoc-in other [:reader-selection :source-hash] "sha256:other")
             :authority (assoc-in other [:reader-selection :declared-targets] #{:jvm :js-ts})
             :singular (assoc-in other [:reader-selection :portable?] false)
             :module (-> other
                         (assoc-in [:mir-module :module-id] 'demo.other)
                         (assoc-in [:mir-verification :mir-module-id] 'demo.other)
                         (assoc-in [:checked-core :source-core-input :module] 'demo.other))
             :contract (assoc-in other [:mir-module :functions 'encode :returns] :uniform/bool)}]
      (let [refused (compare-matrix changed)]
        (is (= "RC-PORTABILITY" (:id refused)) reason)
        (is (= jvm21 (get-in refused [:facts :reference-descriptor])) reason)
        (is (= jvm22 (get-in refused [:facts :descriptor])) reason)))))

(deftest portable-comparison-detects-public-effect-differences
  (let [jvm (app :jvm 'encode [:uniform/i64] :uniform/i64
                 #{:error/raise} #{})
        js (app :js-ts 'encode [:uniform/i64] :uniform/i64 #{} #{})
        result (portability/compare-portable-checked-applications
                #{:jvm :js-ts} {:jvm jvm :js-ts js})]
    (is (= :rejected (:status result)))
    (is (= "RC-PORTABILITY" (get-in result [:diagnostic :id])))))

(deftest reject-drift-in-each-public-contract-component
  (let [jvm (app :jvm 'encode [:uniform/i64] :uniform/i64 #{} #{})
        js (app :js-ts 'encode [:uniform/i64] :uniform/i64 #{} #{})]
    (doseq [[component candidate]
            {:name (app :js-ts 'other [:uniform/i64] :uniform/i64 #{} #{})
             :argument (app :js-ts 'encode [:uniform/bool] :uniform/i64 #{} #{})
             :result (app :js-ts 'encode [:uniform/i64] :uniform/bool #{} #{})
             :arity (app :js-ts 'encode [] :uniform/i64 #{} #{})
             :capability (app :js-ts 'encode [:uniform/i64] :uniform/i64 #{} #{:fs/read})
             :throws (assoc-in js [:mir-module :functions 'encode :throws] #{:error/overflow})
             :source (assoc-in js [:source :content-hash] "sha256:changed")
             :linkage (assoc-in js [:mir-verification :checked-core-artifact-id] "other")}]
      (let [result (portability/compare-portable-checked-applications
                    #{:jvm :js-ts} {:jvm jvm :js-ts candidate})]
        (is (= :rejected (:status result)) component)
        (is (= "RC-PORTABILITY" (get-in result [:diagnostic :id])) component)))))
