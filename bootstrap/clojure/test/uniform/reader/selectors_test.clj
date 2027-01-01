(ns uniform.reader.selectors-test
  "Run the shared R2 corpus on production Uniform owners. For a coordinated
   build supply -J-Duniform.specs.root=<specs-tree>."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.walk :as walk]
            [uniform.reader :as syntax]
            [uniform.reader.conditionals :as reader]
            [uniform.digest :as digest]
            [uniform.reader.selectors :as selectors]))

(defn- read-shared-fixtures []
  ;; Pinned snapshot of uniform-specs/reader-conditionals/fixtures/cases.edn.
  ;; A standalone checkout runs the same cases as a coordinated build.
  (let [snapshot (slurp "contracts/reader-conditionals-cases.edn" :encoding "UTF-8")
        root (System/getProperty "uniform.specs.root")]
    (is (= "ac9b355d8a455e558219192381c60fca94747a98ddeb339c1c215ed6ba1be7e4"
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
          (let [expected (:expect case)
                shape-error? (and (= :rejected (:status expected))
                                  (not (#{"RC-NO-MATCH" "RC-MISSING-VERSION"} (:id expected))))
                validation (selectors/invoke! 'rc-validate-branches
                                              [branches (get descriptors (:descriptor case)) registry])]
            (check-case! (assoc case :expect (if shape-error?
                                               (select-keys expected [:status :id :index])
                                               {:status :accepted}))
                         validation))
          (check-case!
           case
           (selectors/invoke! 'rc-select-branches
                              [branches (get descriptors (:descriptor case)) registry])))))))

(deftest whole-source-choices-validate-every-selector-before-demand
  (let [descriptor (edn/read-string (slurp "examples/reader-conditionals/jvm.edn"))
        registry (selectors/registry)
        prepare (fn [entries] (selectors/invoke! 'rc-prepare-choices [entries descriptor registry]))
        entries [[30 [{:selector :js-ts}]]
                 [33 [{:selector '[:linux/v2 _] :span {:start-byte 101}} {:selector :default}]]
                 [35 [{:selector :jvm :value :bare} {:selector :jvm/v22 :value :exact}]]]
        choices (prepare entries)]
    (is (= :accepted (:status choices)))
    (is (= "RC-NO-MATCH" (get-in choices [:choices 30 :id])))
    (is (= "RC-MISSING-VERSION" (get-in choices [:choices 33 :id])))
    (is (= :exact (get-in choices [:choices 35 :branch :value])))
    (doseq [[id branches] entries]
      (is (= (selectors/invoke! 'rc-select-branches [branches descriptor registry])
             (get-in choices [:choices id]))))
    (let [bad (prepare (conj entries [37 [{:selector :jvm}
                                          {:selector :unknown-platform :span {:start-byte 197}}]]))]
      (is (= {:status :rejected :id "RC-UNKNOWN" :form-id 37 :index 1 :source-span {:start-byte 197}}
             (select-keys bad [:status :id :form-id :index :source-span])))
      (is (not (contains? bad :choices))))))

(defn- permutations [items]
  (if (empty? items)
    [[]]
    (mapcat (fn [head]
              (map (fn [tail] (cons head tail))
                   (permutations (remove #(= head %) items))))
            items)))

(deftest simple-selector-priority-is-independent-of-declaration-order
  (let [fixtures (read-shared-fixtures)
        registry (selectors/registry)
        strategies {:legacy :bare-platform :compatible :inclusive-minimum
                    :modern :inclusive-minimum :exact :exact}]
    (is (= 2 (count (:permutation-properties fixtures))))
    (doseq [{:keys [id descriptor-prefix platforms selectors expected-by-version
                    requested-versions permutation-count]} (:permutation-properties fixtures)]
      (let [orders (permutations selectors)]
        (is (= 24 permutation-count (count (distinct orders))))
        (doseq [order orders
                version requested-versions]
          (testing (str id " requested=" version " order=" (mapv :selector order))
            (let [expected (get expected-by-version version)
                  index (first (keep-indexed (fn [i row] (when (= expected (:value row)) i)) order))
                  descriptor (assoc descriptor-prefix :platforms (assoc platforms :jvm version))
                  result (selectors/invoke! 'rc-select-branches [(vec order) descriptor registry])]
              (is (= {:status :accepted
                      :index index
                      :value expected
                      :selector (:selector (nth order index))
                      :strategy (get strategies expected)}
                     (result-view {:status nil :index nil :value nil :selector nil :strategy nil}
                                  result))))))))))

(defn- padded-version [^java.util.Random rng parts]
  (str/join "." (mapv (fn [part]
                        (str (apply str (repeat (.nextInt rng 4) "0")) part))
                      (into parts (repeat (.nextInt rng 4) 0)))))

(deftest generated-decimal-order-agrees-with-integer-components
  ;; Equal-width vectors give an independent oracle for implicit zero padding.
  ;; The generated spelling can have extra zeros at either end of a component
  ;; list, and the integers can exceed a machine word.
  (let [seed 190029
        rng (java.util.Random. seed)
        component (fn [] (case (.nextInt rng 5)
                           0 0
                           1 (+ 18446744073709551616N (.nextInt rng 1000))
                           (.nextInt rng 1000)))
        version #(vec (repeatedly (inc (.nextInt rng 5)) component))
        pad #(into % (repeat (- 5 (count %)) 0))
        order #(get (selectors/invoke! 'rc-version-compare [%1 %2 :decimal]) :comparison)]
    (dotimes [i 96]
      (let [left (version)
            right (cond
                    (zero? (mod i 3)) left
                    (even? i) (conj (pop left) (component))
                    :else (version))
            a (padded-version rng left)
            b (padded-version rng right)
            expected (compare (pad left) (pad right))]
        (testing (str "seed=" seed " case=" i " " a " vs " b)
          (is (= expected (order a b)))
          (is (= (- expected) (order b a)))
          (is (zero? (order a (padded-version rng left)))))))))

(deftest decimal-components-keep-their-entire-magnitude
  (let [prefix (apply str (repeat 512 "9"))
        padding (apply str (repeat 512 ".000"))
        compare-versions (fn [a b] (selectors/invoke! 'rc-version-compare [a b :decimal]))]
    ;; One call per trailing component used to exhaust a 1 MiB stack.
    (let [spelling (str "020.010" (apply str (repeat 8192 ".0")))]
      (is (= {:status :accepted :normalized "20.10" :components ["20" "10"]}
             (selectors/invoke! 'rc-version-normalize [spelling :decimal]))))
    (is (= {:status :accepted :normalized "0" :components ["0"]}
           (selectors/invoke! 'rc-version-normalize [(str "000" padding) :decimal])))
    (is (= -1 (:comparison (compare-versions (str prefix "8") (str prefix "9")))))
    (is (= 0 (:comparison (compare-versions (str "000" prefix padding) prefix))))
    (is (= "RC-VERSION" (:id (compare-versions prefix (str prefix ".000.")))))))

(defn- fixture-value [form]
  (walk/postwalk
   (fn [node]
     (case (:kind node)
       :metadata-wrapper
       (let [annotation (:annotation node)
             fields (cond
                      (keyword? annotation) {annotation true}
                      (map? annotation) annotation
                      :else {:type annotation})]
         (vary-meta (:target node) merge fields))
       :map (apply hash-map (:forms node))
       :set (set (:forms node))
       :quote (list 'quote (:datum node))
       :syntax-quote (list 'syntax-quote (:datum node))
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
              ;; Compare equal occurrences too. A host set alone discards them.
              (let [tree (:tree expect)
                    quoted? (contains? #{:quote :syntax-quote} (:kind tree))
                    datum (if quoted? (:datum tree) tree)]
                (when (= :set (:kind datum))
                  (let [value (if quoted? (second (first observed)) (first observed))
                        edges (syntax/ordered-occurrences value)]
                    (is (= (:forms datum) (mapv :value edges)))
                    (is (apply distinct? (map :form-id edges))))))
              ;; Value equality ignores metadata, including on selected operators.
              (doseq [[wanted actual] (map vector (tree-seq coll? seq expected)
                                           (tree-seq coll? seq observed))
                      :when (seq (meta wanted))]
                (if (vector? wanted)
                  ;; A selected binding vector also owns occurrence metadata.
                  (do (is (some? (:uniform.reader/form-id (meta actual))))
                      (is (= wanted (mapv :value (syntax/ordered-occurrences actual))))
                      (is (= (meta wanted)
                             (dissoc (meta actual) :uniform.reader/form-id
                                     :uniform.reader/ordered-occurrences))))
                  (is (= (meta wanted) (meta actual))))))))))))

(defn- mutate-registry [registry [operation path value]]
  (case operation
    :set (assoc-in registry path value)
    :include (update-in registry path conj value)
    :exclude (update-in registry path disj value)))

(deftest closed-registry-rejects-inconsistent-support-sets
  (let [registry (selectors/registry)
        fixtures (read-shared-fixtures)
        check #(selectors/invoke! 'rc-registry-validate [%])]
    (is (seq (:registry-cases fixtures)))
    (doseq [case (:registry-cases fixtures)]
      (testing (:id case)
        (let [mutated (mutate-registry registry (:mutation case))]
          (check-case! case (check mutated))
          (check-case! case (selectors/invoke!
                             'rc-descriptor-validate
                             [(get-in fixtures [:descriptors :jvm-20]) mutated :reproducible])))))
    (let [extended (-> registry
                       (assoc :revision "uniform.platforms/test")
                       (assoc-in [:platforms :extra-os] {:dimension :os :scheme :decimal})
                       (update-in [:backends :jvm :selectors] conj :extra-os)
                       (update-in [:backends :jvm :platforms] conj :extra-os))]
      (is (= :accepted (:status (check extended))))
      (is (= :accepted
             (:status (selectors/invoke! 'rc-selector-compile [:extra-os extended])))))))

(deftest board-selection-requires-explicit-backend-support
  ;; Exercise all six dimensions without assigning the production backend a board.
  (let [registry (selectors/registry)
        extended (-> registry
                     (assoc :revision "uniform.platforms/test")
                     (update-in [:backends :js-ts :selectors] conj :uniform-board)
                     (update-in [:backends :js-ts :platforms] conj :uniform-board))
        facts {:js-ts nil :node "20" :linux nil :arm64 nil :uniform "1"}
        branches [{:selector '[:js-ts :node :linux :arm64 :uniform [:uniform-board/v2.10 _]]}
                  {:selector :default}]
        destination (fn [r platforms]
                      {:schema-version 1 :registry (:revision r) :target :js-ts
                       :platforms platforms :locked? true})
        board #(assoc facts :uniform-board %)]
    (is (= "RC-UNSUPPORTED"
           (:id (selectors/invoke! 'rc-descriptor-validate
                                   [(destination registry (board "2.10")) registry :reproducible]))))
    (is (= "RC-UNSUPPORTED"
           (:id (selectors/invoke! 'rc-select-branches [branches (destination registry facts) registry]))))
    (is (= "RC-MISSING-VERSION"
           (:id (selectors/invoke! 'rc-select-branches
                                   [branches (destination extended (board nil)) extended]))))
    (doseq [[platforms expected] [[(board "2.10.0") 0] [(board "2.9") 1] [facts 1]
                                  [(dissoc (board "3") :uniform) 1]]]
      (let [descriptor (destination extended platforms)
            single (selectors/invoke! 'rc-select-branches [branches descriptor extended])
            batch (selectors/invoke! 'rc-prepare-choices [[[:site branches]] descriptor extended])]
        (is (= expected (:index single)) (pr-str platforms))
        (is (= single (get-in batch [:choices :site])))))))

(deftest compound-operand-order-and-diagnostic-classes
  (let [registry (selectors/registry)
        parse #(selectors/invoke! 'rc-selector-compile [% registry])
        both (parse '[:jvm/v21 :jvm/v21.0])
        either (parse '[[:linux] [:linux]])]
    (doseq [[operator result] [[:and both] [:or either]]]
      (let [children (get-in result [:selector :children])]
        (is (= :accepted (:status result)))
        (is (= operator (get-in result [:selector :kind])))
        (is (= 2 (count children)))
        (is (= (first children) (second children)))))
    (doseq [[selector code] [['[:jvm/v20.x _] "RC-VERSION"]
                             ['[[:jvm/v20.x _] :linux] "RC-VERSION"]
                             [:jvm/v "RC-VERSION"]
                             [:jvm/major "RC-SELECTOR"]
                             [:unknown/v20.x "RC-UNKNOWN"]
                             [[:default :linux] "RC-SELECTOR"]]]
      (is (= code (:id (parse selector))) (pr-str selector)))))
