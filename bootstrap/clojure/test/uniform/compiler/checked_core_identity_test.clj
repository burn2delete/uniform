(ns uniform.compiler.checked-core-identity-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap]
            [uniform.compiler.application :as application]
            [uniform.compiler.checked-core-binding-report :as binding-report]
            [uniform.compiler.checked-core-identity :as identities]
            [uniform.compiler.scalar-source :as scalar-source]
            [uniform.compiler.uc01 :as uc01]))

(def ^:private selector "examples/checked-core/choose.uform")

(defn- fresh-source-facts [path]
  (let [canonical (.getCanonicalPath (java.io.File. path))
        text (slurp canonical :encoding "UTF-8")
        stage0 ((ns-resolve 'uniform.bootstrap 'application-stage0-syntax) canonical text)]
    (scalar-source/facts canonical text (:forms stage0) (:records stage0))))

(defn- refusal? [f]
  (try (f) false (catch clojure.lang.ExceptionInfo _ true)))

(deftest deterministic-producer-subject-identities
  (let [{:keys [package bytes digest producer]} (application/export-checked-core selector)
        source (fresh-source-facts selector)
        checked-core (:checked-core producer)
        verification (:verification producer)
        resolved (get-in producer [:parent-projection :resolved])
        producer-identities (:producer-identities producer)
        tables (binding-report/producer-tables source resolved checked-core verification
                                               package producer-identities)
        binding-projection (binding-report/project tables package)
        identity-input {:package package :checked-core checked-core
                        :verification verification :resolved resolved :source source
                        :binding-report-digest (:digest binding-projection)}
        replayed-identities
        (identities/producer-identities (dissoc identity-input :package
                                                :binding-report-digest))
        identity-report (identities/project identity-input)
        identity-entries producer-identities
        report (:identity-report producer)
        rows (get report "rows")
        function-entry (first (filter #(= "function" (:class %)) identity-entries))
        function-fact (:source-fact function-entry)
        function-declaration (first (:declarations resolved))
        root-coordinate (get-in resolved [:coordinates (:form function-fact)])
        ordinary-entries (filter #(contains? #{"binder" "site"} (:class %))
                                 identity-entries)
        core (get package "core")]
    (testing "the new private reports do not change UC01 package bytes"
      (is (= 9443 (alength ^bytes bytes)))
      (is (= "sha256:9e60dc893b01747397133b50226f410bb7d0ade36e0b209050f143b32af94bd7"
             digest (uc01/sha256 bytes))))
    (testing "identities are replayed from source and sealed producer facts"
      (is (= identity-entries replayed-identities))
      (is (= "uniform.export.subjects.0" (get report "kind")))
      (is (= (:binding-report producer) (:report binding-projection)))
      (is (= (:binding-report-digest producer) (:digest binding-projection)))
      (is (= (:identity-report-digest producer) (uc01/sha256 (uc01/canonical-bytes report))))
      (is (= (count rows) (count (set (map :node identity-entries)))))
      (is (every? #(uc01/digest-string? (:node %)) identity-entries))
      (is (every? #(uc01/digest-string? (:origin %)) identity-entries))
      (let [base (conj (mapv (:parents checked-core) [:source :c2 :c3 :c4 :c5 :projection :resolution])
                       (:artifact-id checked-core) (:id verification)
                       (:resolution-index-projection-id tables) (:subject-index-projection-id tables))]
        (is (every? #(= base (get % "inputs")) (get report "roots")))
        (doseq [row rows]
          (let [lexical? (or (= "binder" (get row "class")) (= "L0.1.local" (get row "rule")))]
            (is (= (cond-> base lexical? (conj (:binding-report-digest producer)))
                   (get row "inputs"))))))
      (is (= false (:historical-c6-equivalence? producer)))
      (is (= "uniform.scalar-producer.0" (:identity-producer-kind producer)))
      (is (not= (:syntax function-fact) (:projected-syntax-id root-coordinate)))
      (is (= (:syntax function-fact) (:function-syntax-id function-declaration)))
      (is (every? (fn [{:keys [source-fact]}]
                    (= (:syntax source-fact)
                       (get-in resolved [:coordinates (:form source-fact)
                                         :projected-syntax-id])))
                  ordinary-entries))
      (is (every? #(not-any? (set (keys %))
                             [:subject :record :portableOrigin :sourceId])
                  identity-entries))
      (is (= (into ["f0"] (concat (map #(get % "id") (get core "bindings"))
                                  (map #(get % "id") (get core "nodes"))))
             (mapv #(get % "subject") rows)))
      (is (not-any? #(contains? % :fact) identity-entries))
      (let [[f flag left right chosen outer branch test yes no body] identity-entries
            record :producer-record]
        (is (= (mapv :node [flag left right]) (get (record f) "parameters")))
        (is (= (:node outer) (get (record f) "body")))
        (is (= (:node branch) (get (record chosen) "init")
               (get-in (record outer) ["bindings" 0 "init"])))
        (is (= (:node body) (get (record outer) "body")))
        (is (= (mapv :node [test yes no]) (mapv (record branch) ["test" "then" "else"])))
        (is (= ["let" "if" "local" "local" "local" "local"]
               (mapv #(get (record %) "tag") (filter #(= "site" (:class %)) identity-entries))))))
    (testing "different vector positions cannot silently share a producer digest"
      (with-redefs [uc01/identity (fn [_ _] digest)]
        (is (refusal? #(identities/producer-identities identity-input)))))
    (testing "independent report reconstruction rejects a modified row"
      (is (identities/verify! identity-input identity-report))
      (is (refusal? #(identities/verify!
                      identity-input
                      (update-in identity-report [:report "rows" 0 "node"]
                                 (constantly digest))))))
      (let [site (first (filter #(= "site" (:class %)) identity-entries))
            form (get-in site [:source-fact :form])
            original (get-in resolved [:coordinates form :projected-syntax-id])
            replacement (if (= digest original)
                          "sha256:0000000000000000000000000000000000000000000000000000000000000000"
                          digest)
            altered (assoc-in resolved [:coordinates form :projected-syntax-id] replacement)]
        (is (refusal? #(identities/producer-identities
                        (assoc identity-input :resolved altered)))))))

(deftest nested-conditions-have-constant-size-edges
  ;; This checks representation cost in the identity builder, independently
  ;; of the reader's limits. No synthetic inputs are admitted by the exporter.
  (let [build (ns-resolve 'uniform.compiler.checked-core-identity 'identity-entries)
        preorder (ns-resolve 'uniform.compiler.checked-core-identity 'preorder)
        placeholder (str "sha256:" (apply str (repeat 64 "0")))
        coordinate {:coordinate-kind :sh07-form :root-syntax-id placeholder
                    :projected-form-id placeholder :projected-syntax-id placeholder}
        facts (fn [form type] {:form form :syntax placeholder :span [0 1] :type type})
        literal (fn [id type value] {:op :literal :facts (facts id type) :value value})
        depth 96
        root (reduce (fn [rest i]
                       (let [k (* 3 i)]
                         {:op :if :facts (facts k "I64")
                          :test (literal (inc k) "Bool" false)
                          :then (literal (+ k 2) "I64" i)
                          :else rest}))
                     (literal -1 "I64" -1) (range depth))
        nodes (preorder root)
        context {:function (merge (facts "fn" "I64")
                                   {:name 'choose :result "I64" :parameters [] :body root})
                 :nodes nodes :binders [] :facts {:nodes (mapv :facts nodes) :bindings []}
                 :function-coordinate coordinate :binding-coordinates []
                 :site-coordinates (vec (repeat (count nodes) coordinate))}
        rows (build {:checked-core {:artifact-id placeholder} :verification {:id placeholder}}
                    context)
        records (map :producer-record rows)
        branches (filter #(= "if" (get % "tag")) records)
        child-ids (mapcat #(mapv % ["test" "then" "else"]) branches)]
    (is (= (+ 2 (* 3 depth)) (count rows)))
    (is (= depth (count branches)))
    (is (= (* 3 depth) (count child-ids) (count (distinct child-ids))))
    (is (every? uc01/digest-string? child-ids))
    (is (= (set child-ids) (set (map :node (drop 2 rows)))))
    (is (not-any? #(contains? % :fact) rows))))
