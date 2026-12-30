(ns uniform.reader.selectors-test
  "Run the shared R2 corpus on production Uniform owners. For a coordinated
   build supply -J-Duniform.specs.root=<specs-tree>."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [clojure.walk :as walk]
            [uniform.reader.conditionals :as reader]
            [uniform.digest :as digest]
            [uniform.reader.selectors :as selectors]))

(defn- read-shared-fixtures []
  ;; Pinned byte-for-byte snapshot of uniform-specs@10fd526. A standalone
  ;; checkout runs the same cases as a coordinated build.
  (let [snapshot (slurp "contracts/reader-conditionals-cases.edn" :encoding "UTF-8")
        root (System/getProperty "uniform.specs.root")]
    (is (= "eec71c2859374c1df13261542094ef27d55030fd4dafe621a46fe00f1b3d6317"
           (digest/sha256-hex snapshot)))
    (when root
      (doseq [[shared local] [["fixtures/cases.edn" "reader-conditionals-cases.edn"]
                              ["registry.edn" "reader-platforms.edn"]]]
        (is (= (slurp (io/file root "reader-conditionals" shared) :encoding "UTF-8")
               (slurp (io/file "contracts" local) :encoding "UTF-8")))))
    (edn/read-string snapshot)))

(defn- result-field [result key]
  (case key
    :target (get-in result [:descriptor :target])
    :locked? (get-in result [:descriptor :locked?])
    :version (get-in result [:descriptor :platforms :jvm])
    :value (get-in result [:branch :value])
    :strategy (get-in result [:match :strategy])
    (get result key)))

(defn- result-view [expected result]
  (into {} (map (fn [[key _]] [key (result-field result key)]) expected)))

(defn- check-case! [case result]
  (let [expected (:expect case)
        actual (result-view expected result)]
    (is (= expected actual) (str (:id case) ": expected " expected ", got " actual))))

(deftest shared-registry-version-descriptor-and-selection-cases
  (let [fixtures (read-shared-fixtures)
        registry (edn/read-string (slurp "contracts/reader-platforms.edn" :encoding "UTF-8"))
        descriptors (:descriptors fixtures)
        registry-result (selectors/invoke! 'rc-registry-validate [registry])]
    (is (= :accepted (:status registry-result)))
    (doseq [case (:version-cases fixtures)]
      (testing (:id case)
        (check-case!
         case
         (if (contains? case :input)
           (selectors/invoke! 'rc-version-normalize [(:input case) :decimal])
           (selectors/invoke! 'rc-version-compare [(:left case) (:right case) :decimal])))))
    (doseq [case (:descriptor-cases fixtures)]
      (testing (:id case)
        (check-case!
         case
         (selectors/invoke! 'rc-descriptor-validate
                            [(get descriptors (:descriptor case)) registry (:mode case)]))))
    (doseq [case (:selection-cases fixtures)]
      (testing (:id case)
        (let [branches (mapv (fn [branch value] (assoc branch :value value))
                             (:branches case) (:values case))]
          (check-case!
           case
           (selectors/invoke! 'rc-select-branches
                              [branches (get descriptors (:descriptor case)) registry])))))))

(defn- permutations [items]
  (if (empty? items)
    [[]]
    (mapcat (fn [head]
              (map (fn [tail] (cons head tail))
                   (permutations (remove #(= head %) items))))
            items)))

(deftest simple-selector-priority-is-independent-of-declaration-order
  (let [fixtures (read-shared-fixtures)
        registry (edn/read-string (slurp "contracts/reader-platforms.edn" :encoding "UTF-8"))
        wildcard (symbol "_")
        v17 [:jvm/v17 wildcard]
        v21 [:jvm/v21 wildcard]
        declarations [:jvm v17 v21 :jvm/v22]
        expected-by-descriptor
        [[:jvm-11 :jvm :bare-platform]
         [:jvm-17 v17 :inclusive-minimum]
         [:jvm-20 v17 :inclusive-minimum]
         [:jvm-21 v21 :inclusive-minimum]
         [:jvm-22 :jvm/v22 :exact]
         [:jvm-23 v21 :inclusive-minimum]]]
    (is (= 24 (count (permutations declarations))))
    (doseq [order (permutations declarations)
            [descriptor-id expected-selector expected-strategy] expected-by-descriptor]
      (testing (str descriptor-id " order=" order)
        (let [branches (mapv (fn [selector] {:selector selector}) order)
              expected-index (first (keep-indexed
                                     (fn [index selector]
                                       (if (= selector expected-selector) index nil))
                                     order))
              result (selectors/invoke!
                      'rc-select-branches
                      [branches (get-in fixtures [:descriptors descriptor-id]) registry])]
          (is (= {:status :accepted
                  :index expected-index
                  :selector expected-selector
                  :strategy expected-strategy}
                 (result-view {:status nil :index nil :selector nil :strategy nil} result))))))))

(defn- fixture-value [form]
  (walk/postwalk
   (fn [node]
     (case (:kind node)
       :metadata-wrapper
       (let [annotation (:annotation node)
             fields (cond
                      (keyword? annotation) {annotation true}
                      (= :map (:kind annotation)) (apply hash-map (:forms annotation))
                      :else {:type annotation})]
         (vary-meta (:target node) merge fields))
       :quote (list 'quote (:datum node))
       node))
   form))

(deftest project-shared-source-cases-before-expansion
  (let [{:keys [descriptors tree-cases]} (read-shared-fixtures)
        cases (filterv :source tree-cases)
        path "examples/reader-conditionals/version.uform"]
    (is (seq cases))
    (doseq [{:keys [source id descriptor expect]} cases]
      (testing id
        (let [outcome (try
                        (reader/with-build path [(get descriptors descriptor)] :reproducible
                          #(reader/read-views! path source))
                        (catch clojure.lang.ExceptionInfo e (ex-data e)))]
          (if (= :rejected (:status expect))
            (do (is (= (:id expect) (:id outcome)))
                (is (map? (:source-span outcome))))
            (let [expected [(fixture-value (:tree expect))]
                  observed (:parsed-values outcome)]
              (is (some? (:reader-selection outcome)))
              (is (= expected observed))
              ;; Value equality ignores metadata, including on selected operators.
              (doseq [[wanted actual] (map vector (tree-seq coll? seq expected)
                                                  (tree-seq coll? seq observed))
                      :when (seq (meta wanted))]
                (is (= (meta wanted) (meta actual)))))))))))
