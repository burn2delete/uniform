(ns gravity.self-hosting.sh02-unmetered-envelope-test
  (:require [clojure.test :refer [deftest is]]
            [gravity.bootstrap :as bootstrap]
            [gravity.self-hosting.sh02-authenticated-envelope-test]))

(def ^:private fixture
  (delay (#'gravity.self-hosting.sh02-authenticated-envelope-test/fixture-case
          "accepted/envelope-comparison.gravity")))
(def ^:private descriptor
  (delay (#'gravity.self-hosting.sh02-authenticated-envelope-test/descriptor @fixture)))
(def ^:private options {:source :development-current})
(defn- build [input]
  (bootstrap/p15-s23-stage2-sh02-descriptor-envelope
   :sh02-fixture :gravity/sh02-fixture-plan input (:source-path @fixture) options))
(defn- verify [original candidate]
  (bootstrap/p15-s23-stage2-sh02-descriptor-envelope-verify!
   candidate :sh02-fixture :gravity/sh02-fixture-plan original (:source-path @fixture) options))
(defn- failure [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo error (ex-data error))))

(deftest actual-current-source-builds-and-freshly-verifies-schema-two
  (let [input @descriptor before (pr-str input) product (build input)
        rule (:source-rule product) sealed (:sealed-artifact product)
        current-path (#'gravity.self-hosting.sh02-authenticated-envelope-test/path
                      "language/compiler/src/gravity/compiler/authenticated_envelope.gravity")]
    (is (= 2 (:schema-version input)))
    (is (not (contains? input :bounds)))
    (is (= :accepted (:status product)))
    (is (= 1 (:schema-version product)))
    (is (= 2 (:schema-version sealed)))
    (is (not (contains? sealed :bounds)))
    (is (= :development-unadmitted (:admission-status rule)))
    (is (= (str "sha256:" (bootstrap/sha256-hex (slurp current-path)))
           (:source-content-hash rule)))
    (is (every? string? ((juxt :plan-semantic-hash :functions-semantic-hash
                               :builder-semantic-hash :verifier-semantic-hash) rule)))
    (is (= :passed (verify input product)))
    (is (= product (build input)))
    (is (= before (pr-str input)))))

(deftest current-source-selection-does-not-renew-default-admission
  (let [input @descriptor historical
        (failure #(bootstrap/p15-s23-stage2-sh02-descriptor-envelope
                   :sh02-fixture :gravity/sh02-fixture-plan input (:source-path @fixture)))]
    (is (map? historical))
    (is (= :error (:severity historical)))
    (is (not= :accepted (:status historical))))
  (doseq [selection [nil {:source :unknown} {:source :development-current :extra true}
                     {:reader :development-current}]]
    (is (map? (failure #(bootstrap/p15-s23-stage2-sh02-descriptor-envelope
                        :sh02-fixture :gravity/sh02-fixture-plan @descriptor
                        (:source-path @fixture) selection))))))

(deftest prior-schema-quota-fields-and-semantic-substitutions-fail
  (let [input @descriptor product (build input)]
    (doseq [invalid [(assoc input :schema-version 1) (assoc input :bounds {})
                     (assoc-in input [:fact-transitions 0 :output-count] -1)
                     (assoc-in input [:reference-closure :observed-node-count] 999)
                     (assoc-in input [:source-revision :logical-source-path] "../escape")]]
      (is (map? (failure #(build invalid)))))
    (doseq [candidate [(assoc-in product [:sealed-artifact :schema-version] 1)
                       (assoc-in product [:sealed-artifact :bounds] {})
                       (assoc-in product [:source-rule :source-content-hash] "sha256:bad")
                       (update product :source-rule dissoc :admission-status)
                       (assoc product :semantic-envelope-id (:provenance-binding-id product))]]
      (is (map? (failure #(verify input candidate)))))
    (let [altered (assoc-in input [:source-revision :logical-source-path] "other/logical-source")
          coherently-resealed (build altered)]
      (is (not= (:semantic-envelope-id product) (:semantic-envelope-id coherently-resealed)))
      (is (map? (failure #(verify input coherently-resealed)))))))

(deftest native-kind-unicode-and-lazy-carriers-remain-invalid
  (let [calls (atom 0)
        opaque (reify Object (toString [_] (swap! calls inc) (throw (ex-info "opaque" {}))))
        lazy-value (lazy-seq (swap! calls inc) (throw (ex-info "lazy" {})))
        input @descriptor]
    (doseq [invalid [opaque (assoc input :semantic-projections lazy-value)
                     (with-meta input {:foreign true})
                     (assoc-in input [:source-revision :logical-source-path] "bad\ud800")]]
      (is (map? (failure #(build invalid)))))
    (is (= 0 @calls))))

(defn- invoke-current-envelope [function arguments]
  (#'gravity.self-hosting.sh02-authenticated-envelope-test/invoke-envelope
   function arguments))

(deftest seed-nth-checks-native-vector-and-bounds-before-reading
  (let [plan (deref (var-get #'gravity.self-hosting.sh02-authenticated-envelope-test/envelope-plan))
        nth-item #(bootstrap/p15-s23-stage2-runtime-invoke-builtin plan 'nth %)
        payload (Object.)
        calls (atom 0)
        foreign (reify clojure.lang.Indexed
                  (count [_] (swap! calls inc) 1)
                  (nth [_ _] (swap! calls inc) payload)
                  (nth [_ _ _] (swap! calls inc) payload))]
    (is (identical? payload (nth-item [(subvec [nil payload] 1) 0N])))
    (doseq [args [[foreign 0] [[payload] -1] [[payload] 1]
                  [[payload] 9223372036854775808N] [[payload] 0.0] [[payload] "0"]]]
      (is (= "L2-BUILTIN-ERROR" (:id (failure #(nth-item args))))))
    (is (zero? @calls))))

(deftest envelope-vector-membership-uses-stored-value-equality
  (doseq [[values value expected]
          [[[] nil false]
           [(subvec [:discard :node] 1) :node true]
           [[nil false :node 'node "node" 1] nil true]
           [[nil false :node 'node "node" 1] false true]
           [[nil false :node 'node "node" 1] 1N true]
           [[:node 'node "node"] :missing false]
           [[:node :node] :node true]]]
    (is (= expected (invoke-current-envelope 'ae-vector-contains?
                                             [values value]))))
  (let [calls (atom 0)
        foreign (reify Object
                  (equals [_ _] (swap! calls inc) false)
                  (hashCode [_] (swap! calls inc) 0))]
    (doseq [args [[[1 foreign] 1] [[1] foreign] [#{1} 1] [[1 3/2] 1]]]
      (is (= "L2-BUILTIN-ERROR"
             (:id (failure #(invoke-current-envelope 'ae-vector-contains? args))))))
    (is (zero? @calls))))

(deftest envelope-digest-reference-requires-one-keyword-and-a-nonnegative-integer
  (doseq [value [{:digest-ref 0} {:digest-ref 9223372036854775808N}
                 (sorted-map :digest-ref 11)]]
    (is (true? (invoke-current-envelope 'ae-exact-digest-ref? [value]))))
  (doseq [value [nil [] {} {:digest-ref nil} {:digest-ref -1}
                 {:digest-ref 1.0} {:digest-ref 1/2} {:digest-ref 1 :extra 0}
                 {"digest-ref" 1} {:other 1}]]
    (is (false? (invoke-current-envelope 'ae-exact-digest-ref? [value]))))
  (let [calls (atom 0)
        foreign (reify Object
                  (equals [_ _] (swap! calls inc) false)
                  (hashCode [_] (swap! calls inc) 0))]
    (is (false? (invoke-current-envelope 'ae-exact-digest-ref? [(array-map foreign 1)])))
    (is (zero? @calls))))

(deftest envelope-reference-ids-accept-only-the-established-scalar-families
  (let [ids [:node 'node -1 9223372036854775808N "graph/node" "sha256:leaf"]
        invalid [nil false \a 1/2 "/graph/node" "C:/graph/node" "graph/../node"]]
    (doseq [id ids]
      (is (true? (invoke-current-envelope 'ae-scalar-identity? [id]))))
    (doseq [id invalid]
      (is (false? (invoke-current-envelope 'ae-scalar-identity? [id]))))
    (is (true? (invoke-current-envelope 'ae-scalar-identity-vector? [ids])))
    (is (false? (invoke-current-envelope 'ae-scalar-identity-vector? [(conj ids false)])))
    (is (false? (invoke-current-envelope 'ae-scalar-identity-vector? [(seq ids)])))))

(deftest envelope-vector-predicates-check-every-stored-member
  (let [digest (str "sha256:" (apply str (repeat 64 "a")))]
    (doseq [[function value expected]
            [['ae-keyword-vector? [] true]
             ['ae-keyword-vector? [:a :b] true]
             ['ae-keyword-vector? (subvec [nil :a] 1) true]
             ['ae-keyword-vector? [:a false] false]
             ['ae-keyword-vector? '(:a) false]
             ['ae-sha256-vector? [] true]
             ['ae-sha256-vector? [digest digest] true]
             ['ae-sha256-vector? [digest "sha256:bad"] false]
             ['ae-sha256-vector? (list digest) false]]]
      (is (= expected (invoke-current-envelope function [value]))))))

(deftest envelope-nonemptiness-observes-the-native-outer-carrier
  (doseq [value [nil "" [] {} #{} '() (subvec [1] 1)]]
    (is (false? (invoke-current-envelope 'ae-nonempty? [value]))))
  (doseq [value ["x" [nil] {:x nil} #{false} '(nil) (subvec [:discard nil] 1)]]
    (is (true? (invoke-current-envelope 'ae-nonempty? [value]))))
  (let [calls (atom 0)
        foreign (reify clojure.lang.Counted (count [_] (swap! calls inc) 1))]
    (is (false? (invoke-current-envelope 'ae-nonempty? [foreign])))
    (is (zero? @calls))))

(deftest envelope-integer-sign-checks-exact-native-values
  (doseq [[value nonnegative? positive?]
          [[0 true false] [1 true true] [-1 false false]
           [9223372036854775808N true true] [-9223372036854775809N false false]
           [(biginteger "0") true false] [0.0 false false] [1/2 false false]
           [nil false false] ["1" false false]]]
    (is (= nonnegative? (invoke-current-envelope 'ae-nonnegative-integer? [value])))
    (is (= positive? (invoke-current-envelope 'ae-positive-integer? [value])))))

(deftest envelope-sha256-id-checks-the-exact-ascii-format
  (let [digits (apply str (repeat 4 "0123456789abcdef"))
        valid (str "sha256:" digits)]
    (is (true? (invoke-current-envelope 'ae-sha256-id? [valid])))
    (doseq [value [nil :sha256 (str "SHA256:" digits) (str "sha256:" digits "0")
                   (subs valid 0 70) (str "sha256:G" (subs digits 1))]]
      (is (false? (invoke-current-envelope 'ae-sha256-id? [value]))))))

(deftest envelope-scalar-id-uniqueness-checks-values-and-observed-ids
  (doseq [[values observed expected]
          [[[] [:node :node] true]
           [[:node 'node "node" false nil 1] [] true]
           [[1 1N] [] false]
           [[nil false] [false] false]
           [(subvec [:skip :one :two] 1) [:one] false]
           [[:node] ["node" 'node] true]]]
    (is (= expected (invoke-current-envelope 'ae-all-unique? [values observed]))))
  (doseq [arguments [[[1 1 3/2] []] [[1] [1 3/2]]]]
    (is (= "L2-BUILTIN-ERROR"
           (:id (failure #(invoke-current-envelope 'ae-all-unique? arguments)))))))

(deftest current-owner-has-an-acyclic-function-call-graph
  ;; The complete owner must pass C7's structural recursion gate before body
  ;; inference can inspect it. This is a seed-plan regression, not SH acceptance.
  (let [plan @(deref #'gravity.self-hosting.sh02-authenticated-envelope-test/envelope-plan)
        calls (fn [definition]
                (loop [pending (vec (:instructions definition)) found #{}]
                  (if (empty? pending)
                    found
                    (let [instruction (peek pending)]
                      (recur
                       (into (pop pending)
                             (bootstrap/p15-s23-stage2-module-instruction-children
                              instruction))
                       (if (= :function-call (:op instruction))
                         (conj found (:function instruction))
                         found))))))
        graph (into {} (map (fn [[name definition]] [name (calls definition)]))
                    (:functions plan))
        recursive? (fn [start]
                     (loop [pending (vec (get graph start)) seen #{}]
                       (if (empty? pending)
                         false
                         (let [node (peek pending)]
                           (cond
                             (= start node) true
                             (contains? seen node) (recur (pop pending) seen)
                             :else (recur (into (pop pending) (get graph node))
                                          (conj seen node)))))))]
    (is (= [] (filterv recursive? (sort (keys graph)))))))

(deftest iterative-envelope-traversals-preserve-discovery-and-identity
  (let [refs (array-map {:digest-ref 2} [{:digest-ref 3} {:digest-ref 2}]
                        :later (list {:digest-ref 4}
                                     {:nested {:digest-ref 5}}))]
    (is (= [9 3 2 4 5]
           (invoke-current-envelope 'ae-collect-digest-refs [refs [9 3]]))))
  (doseq [[value expected]
          [[nil [:nil]] [false [:boolean false]] [true [:boolean true]]
           [-1 [:integer -1]] [17 [:integer 17]] ["17" [:string "17"]]
           ['item [:symbol 'item]] [:item [:keyword :item]]
           [\x [:character \x]] [1.5 [:unsupported-scalar 1.5]]
           [{:digest-ref 0} [:digest-ref 0]]
           [(sorted-map :digest-ref 1) [:digest-ref 1]]
           [(sorted-map 'digest-ref 0) [:map #{[:entry [:symbol 'digest-ref] [:integer 0]]}]]
           [{:digest-ref -1} [:map #{[:entry [:keyword :digest-ref] [:integer -1]]}]]
           [{:digest-ref 1 :other 2}
            [:map #{[:entry [:keyword :digest-ref] [:integer 1]]
                    [:entry [:keyword :other] [:integer 2]]}]]
           [[] [:vector []]] ['() [:list []]] [#{} [:set #{}]] [{} [:map #{}]]
           [[1 :item] [:vector [[:integer 1] [:keyword :item]]]]
           [[[1] [] '(2) nil]
            [:vector [[:vector [[:integer 1]]] [:vector []]
                      [:list [[:integer 2]]] [:nil]]]]
           ['(1 :item) [:list [[:integer 1] [:keyword :item]]]]
           [#{1 :item} [:set #{[:integer 1] [:keyword :item]}]]]]
    (is (= expected (invoke-current-envelope 'ae-digest-intern-key [value]))))
  (is (= (invoke-current-envelope 'ae-digest-intern-key [(array-map :first 1 :last 2)])
         (invoke-current-envelope 'ae-digest-intern-key [(array-map :last 2 :first 1)]))))

(deftest iterative-envelope-traversals-reject-late-and-nested-physical-input
  (doseq [value [(array-map :first [:valid] :last {:actual-path "/tmp/physical"})
                 {[:key {:workspace-root "/tmp/physical"}] :value}
                 [1 '(2 {:digest-ref 0})]
                 {:logical-source-path "../outside"}
                 {:file "physical.gravity"}]]
    (is (false? (invoke-current-envelope 'ae-path-neutral-semantic-value? [value]))))
  (doseq [value [{:digest-ref -1} {:digest-ref 0 :other :value}
                 {:logical-source-path "compiler/source.gravity"}
                 {:file (str "sha256:" (apply str (repeat 64 "a")))}]]
    (is (true? (invoke-current-envelope 'ae-path-neutral-semantic-value? [value])))))

(deftest iterative-envelope-traversals-use-data-depth-instead-of-call-depth
  ;; This depth is an executable regression input, not an accepted-data quota.
  (let [depth 512
        nest (fn [value] (nth (iterate vector value) depth))
        encoded (invoke-current-envelope 'ae-digest-intern-key [(nest :leaf)])]
    (is (= [19]
           (invoke-current-envelope 'ae-collect-digest-refs [(nest {:digest-ref 19}) []])))
    (is (false? (invoke-current-envelope 'ae-path-neutral-semantic-value?
                                        [(nest {:path "/tmp/physical"})])))
    (is (true? (invoke-current-envelope 'ae-path-neutral-semantic-value? [(nest :leaf)])))
    (is (= [:keyword :leaf]
           (loop [value encoded remaining depth]
             (if (zero? remaining)
               value
               (if (and (= :vector (first value)) (= 1 (count (second value))))
                 (recur (first (second value)) (dec remaining))
                 [:invalid-container remaining])))))))

(deftest digest-request-search-preserves-present-missing-and-empty-results
  (let [product (invoke-current-envelope 'authenticated-envelope-build-template [@descriptor])
        requests (:digest-requests product)
        last-request (last requests)
        preimage (:preimage last-request)]
    (is (= (:key last-request)
           (invoke-current-envelope 'ae-request-key-for-preimage [requests preimage])))
    (is (nil? (invoke-current-envelope 'ae-request-key-for-preimage
                                      [requests [::missing-preimage]])))
    (is (nil? (invoke-current-envelope 'ae-request-key-for-preimage [[] preimage])))))

(deftest digest-dependencies-follow-prior-request-order
  (let [requests (mapv #(hash-map :ordinal %) (range 13))]
    (is (= [2 5 10 12]
           (invoke-current-envelope 'ae-order-digest-dependencies [requests [12 2 10 5]])))
    (is (= [12 13 2]
           (invoke-current-envelope 'ae-order-digest-dependencies [requests [12 13 2]])))
    (is (= []
           (invoke-current-envelope 'ae-order-digest-dependencies [requests []])))
    (is (= [2 12]
           (invoke-current-envelope 'ae-order-digest-dependencies [(subvec requests 2) [12N 2N]])))
    (is (= [2 12]
           (invoke-current-envelope 'ae-order-digest-dependencies [(apply list requests) [12N 2N]])))
    (let [calls (atom 0)
          payload (reify Object (equals [_ _] (swap! calls inc) false))
          foreign (reify clojure.lang.Counted (count [_] (swap! calls inc) 1))]
      (is (= [] (invoke-current-envelope 'ae-order-digest-dependencies [[payload] []])))
      (is (= "L2-BUILTIN-ERROR"
             (:id (failure #(invoke-current-envelope 'ae-order-digest-dependencies
                                                      [foreign [2]])))))
      (is (= "L2-BUILTIN-ERROR"
             (:id (failure #(invoke-current-envelope 'ae-order-digest-dependencies
                                                      [[payload] [2]])))))
      (is (zero? @calls)))
    (let [calls (atom 0)
          row (sorted-map-by (fn [a b] (swap! calls inc) (compare a b))
                             :ordinal 9223372036854775808N
                             :unrelated :inert)]
      (reset! calls 0)
      (is (= [9223372036854775808N]
             (invoke-current-envelope 'ae-order-digest-dependencies
                                      [[row] [9223372036854775808N]])))
      (is (zero? @calls)))
    (doseq [row [{} {:ordinal nil} {:ordinal -1} {:ordinal "2"}]]
      (is (= "L2-BUILTIN-ERROR"
             (:id (failure #(invoke-current-envelope 'ae-order-digest-dependencies
                                                      [[row] [2]]))))))))

(deftest digest-request-state-retains-order-and-reuses-duplicates
  (let [initial {:next-ordinal 0 :requests []}
        first-preimage {:domain :fixture :value 1}
        first-result (invoke-current-envelope 'ae-add-digest-request [initial first-preimage])
        first-state (:state first-result)
        second-preimage {:domain :fixture :parent (:ref first-result)}
        second-result (invoke-current-envelope 'ae-add-digest-request [first-state second-preimage])
        second-state (:state second-result)
        duplicate (invoke-current-envelope 'ae-add-digest-request [second-state first-preimage])]
    (is (= {:digest-ref 0} (:ref first-result) (:ref duplicate)))
    (is (= {:digest-ref 1} (:ref second-result)))
    (is (= 2 (:next-ordinal second-state)))
    (is (= [first-preimage second-preimage] (mapv :preimage (:requests second-state))))
    (is (= [[] [0]] (mapv :depends-on (:requests second-state))))
    (is (identical? second-state (:state duplicate)))))

(deftest checked-digest-request-equality-preserves-cross-width-values
  (let [double-value [1.5] float-value [(float 1.5)]]
    (is (= 19 (invoke-current-envelope 'ae-request-key-for-preimage
                                       [[{:key 19 :preimage double-value}] float-value])))
    (is (= 20 (invoke-current-envelope 'ae-request-key-for-preimage
                                       [[{:key 20 :preimage float-value}] double-value]))))
  (let [calls (atom 0)
        hostile (reify Object (equals [_ _] (swap! calls inc) false))
        plan (deref (var-get #'gravity.self-hosting.sh02-authenticated-envelope-test/envelope-plan))]
    (is (= "L2-BUILTIN-ERROR"
           (:id (failure #(bootstrap/p15-s23-stage2-runtime-invoke-builtin
                           plan 'native-data-equal? [[hostile] [nil]])))))
    (is (zero? @calls))))

(deftest projections-validate-kinds-and-counts-from-checked-fields
  (let [contract (:projection-contract @descriptor)
        projection (first (:semantic-projections @descriptor))
        contract-valid? #(invoke-current-envelope 'ae-projection-contract-valid? [%])
        projection-valid? #(invoke-current-envelope 'ae-projection-valid? [%])]
    (is (true? (contract-valid? contract)))
    (is (true? (projection-valid? projection)))
    (doseq [[key value] [[:contract-version 1.0] [:contract-version -1]
                         [:profile "meta"] [:required-fact-families [:same :same]]
                         [:required-identity-subjects (list :not-a-vector)]]]
      (is (false? (contract-valid? (assoc contract key value)))))
    (doseq [[key value] [[:name "projection"] [:role false] [:entry-count -1]
                         [:entry-count (inc (:entry-count projection))]]]
      (is (false? (projection-valid? (assoc projection key value)))))))

(deftest record-validation-retains-only-the-names-accepted-in-order
  (doseq [[records function invalid-key]
          [[(:semantic-projections @descriptor) 'ae-projections-valid? :role]
           [(:fact-transitions @descriptor) 'ae-fact-transitions-valid? :disposition]
           [(:identity-subjects @descriptor) 'ae-identity-subjects-valid? :domain]]]
    (let [record (first records)
          names [(:name record)]
          validate #(invoke-current-envelope function [% []])]
      (is (= {:valid? true :names (mapv :name records)} (validate records)))
      (is (= {:valid? false :names names} (validate [record record])))
      (is (= {:valid? false :names names}
             (validate [record (assoc record invalid-key false
                                     :name :invalid)]))))))

(deftest preservation-and-lineage-check-ordered-native-records
  (let [{:keys [fact-transitions lineage preservation]} @descriptor
        names (mapv :name fact-transitions)
        valid-preservation? #(invoke-current-envelope
                              'ae-preservation-valid? [% fact-transitions names])
        valid-lineage? #(invoke-current-envelope 'ae-lineage-valid? [% []])]
    (is (true? (valid-preservation? preservation)))
    (is (false? (valid-preservation? (update preservation :preserves conj :extra))))
    (is (true? (valid-lineage? lineage)))
    (is (false? (valid-lineage? (conj lineage (first lineage)))))))

(deftest source-revision-validates-values-from-checked-fields
  (let [revision (:source-revision @descriptor)
        valid? #(invoke-current-envelope 'ae-source-revision-valid? [%])]
    (is (true? (valid? revision)))
    (doseq [[field value] [[:owner "compiler"] [:source-language [:gravity]]
                           [:source-byte-count -1] [:source-byte-count 0.5]
                           [:builder-function "build"] [:function-shapes []]]]
      (is (false? (valid? (assoc revision field value)))))))

(deftest envelope-entry-count-validates-native-collections-without-reading-payloads
  (doseq [[value expected] [[nil 0] [:scalar 1] [false 1] ["text" 1] [{} 0]
                            [{:key :value} 1] [(subvec [0 1 2] 1) 2]
                            [(list nil 'sample) 2] [(cons nil (list :tail)) 2] [#{1 2} 2]]]
    (is (= expected (invoke-current-envelope 'ae-value-entry-count [value]))))
  (let [calls (atom 0)
        values (sorted-set-by (fn [a b] (swap! calls inc) (compare a b)) 1 2 3)
        foreign-tail (lazy-seq (swap! calls inc) (list :unrealized))]
    (reset! calls 0)
    (is (= 3 (invoke-current-envelope 'ae-value-entry-count [values])))
    (is (= "L2-BUILTIN-ERROR"
           (:id (failure #(invoke-current-envelope 'ae-value-entry-count [(cons :head foreign-tail)])))))
    (is (zero? @calls))))

(deftest checked-map-datum-preserves-stored-value-and-ignores-comparators
  (let [plan (deref (var-get #'gravity.self-hosting.sh02-authenticated-envelope-test/envelope-plan))
        calls (atom 0)
        payload (Object.)
        row (sorted-map-by (fn [a b] (swap! calls inc) (compare a b))
                           :preimage payload :present-nil nil)
        lookup #(bootstrap/p15-s23-stage2-runtime-invoke-builtin plan 'native-map-datum [row %])]
    (reset! calls 0)
    (is (identical? payload (lookup :preimage)))
    (is (nil? (lookup :present-nil)))
    (is (nil? (lookup :missing)))
    (is (= "L2-BUILTIN-ERROR" (:id (failure #(lookup "preimage")))))
    (is (zero? @calls))))

(deftest digest-traversal-classifies-native-sorted-sets-without-comparison
  (let [calls (atom 0)
        entries (sorted-set-by
                 (fn [a b]
                   (swap! calls inc)
                   (compare (:digest-ref a) (:digest-ref b)))
                 {:digest-ref 4} {:digest-ref 1})]
    (reset! calls 0)
    (is (= [1 4] (invoke-current-envelope 'ae-collect-digest-refs [entries []])))
    (is (zero? @calls))))

(deftest digest-traversal-walks-native-list-links-without-realizing-foreign-tails
  (let [refs (cons {:digest-ref 8} (list {:digest-ref 2} {:digest-ref 8}))]
    (is (= [8 2] (invoke-current-envelope 'ae-collect-digest-refs [refs []]))))
  (let [calls (atom 0)
        tail (lazy-seq (swap! calls inc) (list {:digest-ref 2}))]
    (is (= "L2-BUILTIN-ERROR"
           (:id (failure #(invoke-current-envelope 'ae-collect-digest-refs
                                                   [(cons {:digest-ref 1} tail) []])))))
    (is (zero? @calls))))

(deftest digest-interning-checks-members-before-set-hashing
  (let [calls (atom 0)
        foreign (reify Object (hashCode [_] (swap! calls inc) 0))]
    (is (= "L2-BUILTIN-ERROR"
           (:id (failure #(invoke-current-envelope 'ae-digest-intern-key
                                                   [(array-map :slot foreign)])))))
    (is (zero? @calls))))

(deftest map-traversal-snapshots-stored-entry-order-without-key-lookup
  (let [calls (atom 0)
        payload (Object.)
        value (sorted-map-by (fn [a b] (swap! calls inc) (compare a b))
                             :z 2 :a payload)]
    (reset! calls 0)
    (let [entries (invoke-current-envelope 'ae-map-children [value])]
      (is (= [:a :z 2] [(get entries 0) (get entries 2) (get entries 3)]))
      (is (identical? payload (get entries 1))))
    (is (zero? @calls)))
  (is (= [] (invoke-current-envelope 'ae-map-children [{}])))
  (is (false? (invoke-current-envelope 'ae-path-neutral-semantic-value? [{:path "physical"}])))
  (doseq [[value blocked?] [[{:logical-source-path "../bad"} true]
                            [{:logical-source-path "src/good.gravity"} false]
                            [{:file "disk/path"} true]
                            [{:source (str "sha256:" (apply str (repeat 64 \a)))} false]
                            [{:source :logical} false]
                            [{"path" "literal string key"} false]
                            [{[:path] "structured key"} false]]]
    (is (= (not blocked?) (invoke-current-envelope 'ae-path-neutral-semantic-value? [value]))))
  (is (= "L2-BUILTIN-ERROR"
         (:id (failure #(invoke-current-envelope 'ae-map-children [[[:a 1]]]))))))

(deftest pending-traversal-prefix-preserves-order-and-shares-the-tail
  (let [suffix (list :tail)
        payload (Object.)
        prefixed (invoke-current-envelope 'ae-push-children
                                          [(subvec [:discard payload :child] 1) suffix])]
    (is (identical? payload (first prefixed)))
    (is (= :child (second prefixed)))
    (is (identical? suffix (nthrest prefixed 2)))
    (is (identical? suffix (invoke-current-envelope 'ae-push-children [[] suffix])))
    (doseq [args [[(list :not-vector) suffix] [[:child] [:not-list]]]]
      (is (= "L2-BUILTIN-ERROR"
             (:id (failure #(invoke-current-envelope 'ae-push-children args))))))))

(deftest maximum-reference-depth-follows-first-discovery
  (let [edges [{:from :root :to :near}
               {:from :root :to :shared}
               {:from :near :to :shared}
               {:from :shared :to :far}
               {:from :far :to :root}]]
    (is (= {:valid? true :reachable [:root :near :shared :far] :maximum-depth 2}
           (invoke-current-envelope 'ae-reference-graph-validation [:root edges])))
    (is (= {:valid? true :reachable [:root] :maximum-depth 0}
           (invoke-current-envelope 'ae-reference-graph-validation [:root []]))))
  (let [edges [{:from :root :to 1}
               {:from 1N :to 'same}
               {:from 'same :to "same"}
               {:from "same" :to 1N}]]
    (is (= {:valid? true :reachable [:root 1 'same "same"] :maximum-depth 3}
           (invoke-current-envelope 'ae-reference-graph-validation [:root edges])))))
