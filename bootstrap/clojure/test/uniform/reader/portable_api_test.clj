(ns uniform.reader.portable-api-test
  "The Uniform comparator executes a Stage2 plan and loads the compiler."
  (:require [clojure.test :refer [deftest is]]
            [uniform.compiler.portability :as portability]))

(defn- app [target function-name parameter-types result-type effects capabilities]
  (let [core-id (str "sha256:core-" (name target))
        module-id 'demo.portable
        function {:artifact :uniform/mir-function :name function-name
                  :params (mapv #(str "p" %) (range (count parameter-types)))
                  :param-types parameter-types :returns result-type
                  :latent-effects effects :throws #{} :capabilities capabilities
                  :visibility :public :exported? true}
        core {:artifact :uniform/checked-core :artifact-id core-id
              :source-target target :exports [function-name]
              :source-core-input {:module module-id}}
        mir {:artifact :uniform/mir-module :module-id module-id
             :source-core core-id :source-target target :exports [function-name]
             :functions {function-name function}}]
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
