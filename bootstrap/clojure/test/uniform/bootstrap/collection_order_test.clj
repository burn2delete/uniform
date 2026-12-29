(ns uniform.bootstrap.collection-order-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as b]
            [uniform.stage0-output :as output]
            [uniform.cli.dispatch :as dispatch]
            [uniform.bootstrap.collection-order :as order]
            [uniform.bootstrap.occurrence-record :as record]
            [uniform.bootstrap.quoted-datum :as quoted]))

(def path "examples/order.uform")
(def header "(ns examples.order (:profile :hosted) (:target :jvm)
  (:effects #{:io/write}) (:capabilities #{:io/stdout}))\n")

(defn- source [body]
  (str header "(defn main [] " body ")\n"))

(defn- expand [text]
  (let [artifact (b/macro-source-artifact path text)]
    (assoc (:module artifact) :forms (:expanded-forms artifact))))

(defn- compile-text [text]
  (b/stage0-compiled-core-plan path text (expand text)))

(defn- refused [operation]
  (try (operation) nil
       (catch clojure.lang.ExceptionInfo ex (ex-data ex))))

(defn- observe [f]
  (let [events (atom [])
        value (binding [order/*observe* #(swap! events conj %)] (f))]
    (is (= (range (count @events)) (map :event-ordinal @events)))
    [value @events]))

(defn- compare-routes [text]
  (let [hosted (observe #(b/run-main (expand text)))
        plan (compile-text text)
        compiled (observe #(b/execute-stage0-compiled-plan plan))
        from-disk (edn/read-string (pr-str plan))]
    (is (= hosted compiled))
    (is (= compiled (observe #(b/execute-stage0-compiled-plan from-disk))))
    (is (= (:occurrence-record plan) (record/validate! (:occurrence-record from-disk))))
    compiled))

(deftest data-construction-follows-reached-occurrences
  (let [[output trace]
        (compare-routes
         (source "(println (get {(do (println \"k1\") :x) (do (println \"v1\") 1)
                                 (do (println \"k2\") :x) (do (println \"v2\") 2)} :x))"))]
    (is (= "k1\nv1\nk2\nv2\n2\n" output))
    (is (= [:collection-enter :key-start :key-normal :value-start :value-normal :pair-commit
            :key-start :key-normal :value-start :value-normal :pair-commit :collection-normal]
           (mapv :event trace)))
    (is (= 4 (count (set (map :static-occurrence-id
                              (filter #(#{:key-start :value-start} (:event %)) trace)))))))
  (doseq [[program answer]
          [["(println (get {:x 1 (do :x) 2} :x))" "2\n"]
           ["(println (count #{(println \"x\") (println \"x\")}))" "x\nx\n1\n"]
           ["(println (count [(println \"second\") (println \"first\")]))" "second\nfirst\n2\n"]
           ["(println (get (hash-map :x 1 :x 2) :x))" "2\n"]
           ["(println (count '[unbound unbound]))" "2\n"]
           ["(println (count '#{(:x) [:x]}))" "2\n"]
           ["(println (pr-str '#{(:x) [:x]}))" "#{(:x) [:x]}\n"]
           ["(println (pr-str '{(:x) 3 [:x] 4}))" "{(:x) 3, [:x] 4}\n"]
           ["(println (get '{(:x) 3 [:x] 4} '(:x)))" "3\n"]
           ["(println (get '{(:x) 3 [:x] 4} '[:x]))" "4\n"]
           ["(println [(count []) (count {}) (count #{})])" "[0 0 0]\n"]]]
    (testing program (is (= answer (first (compare-routes (source program))))))))

(deftest quoted-tagged-keys-survive-hosted-and-persisted-execution
  (let [id "#uuid \"550e8400-e29b-41d4-a716-446655440000\""
        time "#inst \"2020-01-02T03:04:05.006Z\""
        later "#inst \"2020-01-02T03:04:05.007Z\""]
    (doseq [[body result]
            [[(str "(count '#{" id " " time " " later "})") "3"]
             [(str "(get '{" time " 1 " id " 2} '" id ")") "2"]
             [(str "(get '{" later " 2 " time " 1} '" time ")") "1"]]]
      (is (= (str result "\n")
             (first (compare-routes (source (str "(println " body ")")))))))
    (doseq [item [id time]]
      (is (= "C4-COLLECTION-DUPLICATE"
             (:id (refused #(expand (source (str "(println '#{" item " " item "})"))))))))))

(deftest dynamic-calls-do-not-reuse-execution-identities
  (let [[out trace] (compare-routes
                     (str header "(defn f [v] (get {:a v} :a))\n"
                          "(defn main [] (println (f 1) (f 2)))"))
        keys (filter #(= :key-start (:event %)) trace)]
    (is (= "1 2\n" out))
    (is (= [[0] [1]] (mapv :invocation-path keys)))
    (is (apply = (map :static-occurrence-id keys)))))

(deftest same-first-transfer-keeps-the-effect-prefix
  (doseq [[expr prefix commits]
          [["{:x (println \"ok\") (do :x) (do (println \"stop\") (/ 1 0))
              :z (println \"late\")}" "ok\nstop\n" 1]
           ["{(do (println \"key\") (/ 1 0)) (println \"bad\")}" "key\n" 0]
           ["#{(println \"first\") (/ 1 0) (println \"late\")}" "first\n" 0]
           ["[(println \"first\") (/ 1 0) (println \"late\")]" "first\n" 0]
           ["(hash-map :x (do (println \"abort\") (/ 1 0)) :y (println \"late\"))"
            "abort\n" 0]]]
    (let [text (source expr)
          mod (expand text)
          m (assoc mod :function-table (b/stage0-function-table mod))
          p (compile-text text)
          collect (fn [f]
                    (let [error (atom nil)
                          [out events] (observe #(with-out-str (reset! error (refused f))))]
                      [out (:id @error) (mapv :event events)]))
          observed (collect #(b/invoke-stage0-function m 'main []))
          compiled (collect #(b/execute-stage0-compiled-function p 'main []))]
      (is (= observed compiled))
      (is (= [prefix "L2-BUILTIN-ERROR"] (subvec observed 0 2)))
      (is (= commits (count (filter #{:pair-commit} (last compiled)))))
      (when (seq (last compiled))
        (is (= :transfer (peek (last compiled))))))))

(deftest invalid-skipped-branch-never-performs-the-first-effect
  (doseq [[body code] [["[missing]" "L2-UNKNOWN-SYMBOL"]
                       ["{:ok (get 1)}" "L2-BUILTIN-ARITY"]
                       ["#{(main 1)}" "L2-FUNCTION-ARITY"]
                       ["[{:ok (if true)}]" "L2-BUILTIN-ARITY"]]]
    (let [text (source (str "(println 0) (if true 0 " body ")"))]
      (doseq [run [#(b/run-main (expand text)) #(b/run-compiled-source path text)]]
        (let [calls (atom 0)
              rejected (with-redefs [clojure.core/println (fn [& _] (swap! calls inc))]
                         (refused run))]
          (is (= code (:id rejected)))
          (is (zero? @calls)))))))

(defn- reseal [plan] (assoc plan :plan-id (order/plan-id plan)))

(deftest a-recomputed-id-cannot-hide-a-broken-schedule
  (let [program (source "(println \"no effects\") (if true 42 {:a 0 (do :a) 1})")
        plan (compile-text program)
        field [:functions 'main :instructions 1 :else]
        c (get-in plan field)
        bad [(dissoc c :occurrences)
             (update c :entries #(vec (reverse %)))
             (update c :entries pop)
             (update c :occurrences pop)
             (assoc-in c [:occurrences 1 :ordinal] 0)
             (assoc-in c [:occurrences 2 :pair-ordinal] 0)
             (assoc-in c [:occurrences 2 :child-form-id] :missing)
             (assoc-in c [:occurrences 1 :role] :map-key)
             (assoc-in c [:occurrences 1 :occurrence-id] (get-in c [:occurrences 0 :occurrence-id]))
             (assoc-in c [:occurrences 0 :span] nil)]]
    (doseq [candidate (concat (map #(reseal (assoc-in plan field %)) bad)
                              [(dissoc plan :schema-version :request :occurrence-record)
                               (assoc plan :kind :uniform/stage2-hosted-core-compiled-plan)
                               (reseal (assoc plan :schema-version 1))
                               (reseal (assoc-in plan [:request :contract :version] "0.0"))
                               (reseal (assoc-in plan [:request :macro-environment-id] "old"))])]
      (let [executions (atom 0)
            error (with-redefs [b/execute-stage0-instruction (fn [& _] (swap! executions inc))]
                    (refused #(b/execute-stage0-compiled-plan candidate)))]
        (is (= "C16-STALE" (:id error)))
        (is (zero? @executions))))
    (is (= "no effects\n" (b/execute-stage0-compiled-plan plan)))))

(deftest cold-warm-ordered-cache-and-rollback
  (let [a (source "{:z (println \"Z\") :a (println \"A\")}")
        b (source "{:a (println \"A\") :z (println \"Z\")}")
        events (atom [])]
    (binding [order/*cache-event* #(swap! events conj %)]
      (b/with-stage0-plan-cache
       (fn []
         (let [cold (compile-text a)
               warm (compile-text a)
               reverse-plan (compile-text b)
               failed (refused #(b/stage0-compiled-core-plan path a (expand b)))
               after (compile-text a)]
           (is (= :source-mismatch (:reason failed)))
           (is (identical? cold warm))
           (is (identical? cold after))
           (is (= "Z\nA\n" (b/execute-stage0-compiled-plan warm)))
           (is (= "A\nZ\n" (b/execute-stage0-compiled-plan reverse-plan)))
           (is (not= (:request-id cold) (:request-id reverse-plan)))
           (is (not= (get-in cold [:request :occurrence-id])
                     (get-in reverse-plan [:request :occurrence-id])))
           (is (= [:miss :hit :miss :hit] (mapv :status @events)))))))))

(deftest a-rebuilt-checksum-cannot-substitute-an-operand
  (let [text (source "(println \"not reached\") (if false {:a 1 :b 2} {})")
        plan (compile-text text)
        site [:functions 'main :instructions 1 :then]
        instruction (get-in plan site)
        edge (get-in instruction [:occurrences 1])
        update-edge
        (fn [value edge]
          (let [bare (dissoc edge :operand-id)
                operand (order/content-id :uniform/collection-operand-v1 [bare value])]
            (-> instruction
                (assoc-in [:entries 0 :value] value)
                (assoc-in [:occurrences 1] (assoc bare :operand-id operand)))))]
    (doseq [replacement [(update-edge {:op :literal :value 2} edge)
                         (update-edge {:op :literal :value 1N} edge)
                         (update-edge {:op :literal :value 1}
                                      (update-in edge [:span :byte-end] inc))
                         (update-edge {:op :literal :value 1}
                                      (assoc edge :expansion-path []))
                         {:op :literal :value {}}]]
      (is (= "C16-STALE"
             (:id (refused #(order/validate-plan!
                             (reseal (assoc-in plan site replacement))))))))))

(deftest a-broken-origin-or-graph-is-not-a-schedule
  (let [text (source "(println {:ok [1] :other #{2}})")
        plan (compile-text text)
        r (:occurrence-record plan)
        last-node (dec (count (:nodes r)))
        call (first (:expansions r))
        outer (first (:expanded-root-node-ids r))]
    (doseq [bad [(assoc r :version "0.0")
                 (assoc-in r [:nodes 0 :children 0 :node-id] outer)
                 (assoc-in r [:nodes 0 :children 0 :role] :item)
                 (assoc-in r [:nodes last-node :expansion-path] [])
                 (assoc-in r [:nodes last-node :origins 0 :parent-expansion-id] "foreign")
                 (assoc-in r [:nodes 0 :origins 0 :span :module-uri] "file:/local")
                 (update r :nodes conj (assoc (last (:nodes r)) :id :detached))
                 (update r :containers pop)
                 (update r :expanded-root-node-ids conj outer)
                 (assoc-in r [:expansions 0 :output-node-ids] [])
                 (assoc-in r [:expansions 0 :parent-expansion-id] (:id call))
                 (assoc-in r [:expansions 0 :definition-unit-sha256] "other")]]
      (is (= "C16-STALE" (:id (refused #(record/validate! bad))))))))

(deftest computed-collisions-retain-first-representatives
  (let [[out trace] (compare-routes
                     (source "(println (get {(do 1N) :first (do 1) :last} 1))
                              (println (count #{(do 1N) (do 1)}))"))
        [m s] (map :result (filter #(= :collection-normal (:event %)) trace))]
    (is (= ":last\n1\n" out))
    (is (= 1 (count m) (count s)))
    (is (instance? clojure.lang.BigInt (ffirst m)))
    (is (instance? clojure.lang.BigInt (first s)))
    (is (= 2 (count (filter #(= :member-normal (:event %)) trace))))))

(deftest byte-identity-is-separate-from-logical-order
  (let [x (source "(println {:é 1 :a 2})")
        y (str "\n" x)
        p (compile-text x)
        q (compile-text y)
        other (binding [*print-length* 1 *print-level* 1 *print-meta* true]
                (order/plan-id p))
        edges (fn [p] (get-in p [:functions 'main :instructions 0 :args 0 :occurrences]))]
    (is (= other (:plan-id p)))
    (is (not= (:request-id p) (:request-id q)))
    (is (= [0 1 2 3] (mapv :ordinal (edges p)) (mapv :ordinal (edges q))))
    (is (= [3 1 2 1] (mapv (fn [{:keys [span]}] (- (:byte-end span) (:byte-start span)))
                            (edges p))))
    (is (= (mapv #(inc (get-in % [:span :byte-start])) (edges p))
           (mapv #(get-in % [:span :byte-start]) (edges q))))))

(deftest inert-plan-conflicts-respect-datum-traversal
  (doseq [[body expected]
          [["(println '{:x 0 :y #{:m :n}})" :repeated-key]
           ["(println '{#{:m :n} 0 :x 1 :y 2})" :repeated-member]]]
    (let [record (:occurrence-record (compile-text (source body)))
          changed (update record :nodes
                          (fn [nodes]
                            (mapv (fn [{:keys [literal-value] :as node}]
                                    (if-let [other (get {:y :x :n :m} literal-value)]
                                      (assoc node :literal-value other)
                                      node)) nodes)))
          diagnostic (refused #(quoted/constants changed))]
      (is (= :stage0-quoted-datum (:stage diagnostic)))
      (is (= expected (:reason diagnostic)))
      (is (= (:source-span diagnostic) (:repeated-span diagnostic)))
      (is (< (get-in diagnostic [:first-span :start-byte])
             (get-in diagnostic [:repeated-span :start-byte])))
      (is (not= (:first-occurrence-id diagnostic) (:repeated-occurrence-id diagnostic)))
      (is (seq (:first-origins diagnostic)))
      (is (seq (:repeated-origins diagnostic))))))

(deftest observed-nonexception-transfers-preserve-the-original-object
  (let [root (last (:forms (expand (source "(println {:first 1 :last 2})"))))
        literal (first (filter map? (tree-seq sequential? seq root)))
        error (AssertionError. "transfer")]
    (doseq [observer-fails? [false true]]
      (let [events (atom [])
            observe! (fn [event]
                       (swap! events conj (:event event))
                       (when (and observer-fails? (= :transfer (:event event)))
                         (throw (ex-info "observer" {}))))
            actual (binding [order/*observe* observe!]
                     (try (order/evaluate-literal literal (fn [_] (throw error)))
                          (catch Throwable ex ex)))]
        (is (identical? error actual))
        (is (= [:collection-enter :key-start :transfer] @events))))))

(deftest legacy-set-refusal-includes-recursively-closed-members
  (doseq [literal ["#{{:a 1} {:a 1}}" "#{{:a [1]} {:a [1]}}"
                   "#{{:z true :b :y} {:b :y :z true}}"
                   "#{#{:a :b} #{:b :a}}" "#{[true] [true]}"
                   "#{'x 'x}" "#{1.5 1.5}" "#{:x/y :x/y}"]]
    (let [text (source (str "(do (println \"unreachable\") " literal ")"))
          failure (refused #(expand text))]
      (is (= "C2-SET" (:id failure)) (str literal " " (pr-str failure)))
      (is (= :legacy-hosted-static (:rule failure)) literal)
      (is (= path (get-in failure [:source-span :source])) literal)
      (is (= :first-literal (get-in failure [:related 0 :role])) literal)
      (is (= path (get-in failure [:related 0 :span :source])) literal)
      (is (not= (:first-form-id failure) (:form-id failure)) literal)))
  ;; A literal-looking enclosing map must not conceal a computation.
  (doseq [literal ["#{{:a (do :x)} {:a (do :x)}}" "#{[(do true)] [(do true)]}"
                   "#{x x}" "#{@x @x}" "#{^:a x ^:a x}"]]
    (is (some? (:forms (expand (source literal)))) literal)))

(deftest main-is-not-a-resealable-choice
  (let [text (str header "(defn other [] (println \"wrong\"))\n(defn main [] (println \"right\"))\n")
        plan (compile-text text)
        redirected (reseal (assoc plan :entrypoint 'other))
        calls (atom [])]
    (is (= "right\n" (b/execute-stage0-compiled-plan plan)))
    (binding [output/*on-transfer* #(swap! calls conj %)]
      (is (= "C16-STALE" (:id (refused #(b/execute-stage0-compiled-plan redirected))))))
    (is (= [""] @calls))))

(deftest omitted-else-retains-the-literal-nil-instruction
  (let [text (source "(println [(if false 1) (if true 2)])")
        plan (compile-text text)]
    (is (= {:op :literal :value nil}
           (get-in plan [:functions 'main :instructions 0 :args 0 :items 0 :else])))
    (is (= "[nil 2]\n" (b/run-main (expand text))
           (b/execute-stage0-compiled-plan plan)))))

(deftest public-calls-report-the-transfer-prefix-exactly-once
  (let [text (source "{:k (println \"first\") (do :k) (do (println \"second\") (/ 1 0))
                      :other (println \"never\")}")
        mod (expand text)
        plan (compile-text text)]
    (doseq [run [#(b/run-main mod) #(b/execute-stage0-compiled-plan plan)]]
      (let [prefixes (atom [])]
        (binding [output/*on-transfer* #(swap! prefixes conj %)]
          (is (= "L2-BUILTIN-ERROR" (:id (refused run)))))
        (is (= ["first\nsecond\n"] @prefixes)))
      (binding [output/*on-transfer* (fn [_] (throw (ex-info "sink failed" {:id "SINK"})))]
        (is (= "L2-BUILTIN-ERROR" (:id (refused run))))))
    (let [file (java.io.File/createTempFile "ordered-prefix-" ".uform")
          resolver #(ns-resolve 'uniform.bootstrap %)
          error (atom nil)]
      (try
        (doseq [command ["run" "run-compiled"]]
          (let [args [command (.getCanonicalPath file)]]
            (doseq [program [text (source "#{(println \"first\")
                                           (do (println \"second\") (/ 1 0))
                                           (println \"never\")}")]]
              (spit file program :encoding "UTF-8")
              (is (= "first\nsecond\n"
                     (with-out-str
                       (reset! error (refused #(dispatch/dispatch! resolver args)))))
                  command)
              (is (= "L2-BUILTIN-ERROR" (:id @error)) command))
            (spit file (source "(println \"once\")") :encoding "UTF-8")
            (is (= "once\n" (with-out-str (dispatch/dispatch! resolver args))) command)))
        (finally (.delete file))))))

(deftest legacy-emitter-refuses-map-or-set-before-any-execution
  (doseq [op [:map-literal :set-literal]]
    (let [unsupported (if (= op :map-literal) {:op op :entries []} {:op op :items []})
          expression {:op :if :test {:op :literal :value true}
                      :then {:op :literal :value 1}
                      :else {:op :vector-literal :items [unsupported]}}
          base {:kind :uniform/stage2-hosted-core-compiled-plan
                :entrypoint 'main :source {:path path} :module {:target :jvm}
                :compiler {:rule-source :p15-s23-stage2-plan-emitter
                           :plan-assembly-owner :uniform-source :plan-assembly-invoked? true}
                :instruction-summary {:literal 1}
                :functions {'main {:params [] :instructions
                                   [{:op :println :args [{:op :literal :value "never"}]}
                                    expression]}}}
          sealed (assoc base :plan-id
                        (b/c4-artifact-id
                         (b/c-backend-canonical-value (update base :source dissoc :path))))
          seen (atom [])]
      (is (= unsupported (order/unordered-emitter-instruction sealed)))
      (is (nil? (order/unordered-emitter-instruction
                 (assoc-in sealed [:functions 'main :instructions 1]
                           {:op :quote :value unsupported}))))
      (binding [output/*on-transfer* #(swap! seen conj %)]
        (let [error (refused #(b/execute-stage0-compiled-plan sealed))]
          (is (= "C16-STALE" (:id error)))
          (is (= :missing-stage2-source-schedule (:reason error)) (pr-str error))))
      (is (= [""] @seen))
      (doseq [run [#(b/p15-s23-stage2-runtime-execute-plan {} sealed)
                   #(b/p15-s23-stage2-runtime-execute-function {} sealed 'main [])]]
        (let [error (refused run)]
          (is (= "P15S23X002" (:id error)))
          (is (= op (:unsupported-operation error))))))))
