(ns uniform.compiler.checked-core-binding-report-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.compiler.application :as application]
            [uniform.compiler.checked-core-binding-report :as binding-report]
            [uniform.compiler.checked-core-identity :as checked-core-identity]
            [uniform.compiler.scalar-source :as scalar-source]
            [uniform.compiler.uc01 :as uc01])
  (:import [java.io File]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private selector "examples/checked-core/choose.uform")

(defn- with-source [text run]
  (let [path (Files/createTempFile "scalar-binding-report-" ".uform"
                                   (make-array FileAttribute 0))]
    (try
      (spit (.toFile path) text :encoding "UTF-8")
      (run (str path))
      (finally (Files/deleteIfExists path)))))

(defn- source-facts [path]
  (let [canonical-path (.getCanonicalPath (File. path))
        text (slurp canonical-path :encoding "UTF-8")
        stage0 ((deref (ns-resolve 'uniform.bootstrap 'application-stage0-syntax))
                canonical-path text)]
    (scalar-source/facts canonical-path text (:forms stage0) (:records stage0))))

(defn- build-report [path]
  (let [result (application/export-checked-core path)
        producer (:producer result)
        source (source-facts path)
        resolved (get-in producer [:parent-projection :resolved])
        identities (checked-core-identity/producer-identities
                    {:checked-core (:checked-core producer)
                     :verification (:verification producer)
                     :resolved resolved :source source})
        tables (binding-report/producer-tables
                source resolved (:checked-core producer) (:verification producer)
                (:package result) identities)
        report (binding-report/project tables (:package result))]
    {:result result :source source :resolved resolved :identities identities
     :tables tables :report report}))

(defn- refusal [run]
  (try (run) nil
       (catch clojure.lang.ExceptionInfo error (ex-data error))))

(deftest binding-report-is-a-source-joined-typed-producer-report
  ;; One real export exercises repeated spelling with three distinct lexical
  ;; definitions. All rejection checks reuse the same captured evidence.
  (let [text (str/replace (slurp selector :encoding "UTF-8")
                          "(let [chosen (if flag left right)]\n    chosen)"
                          "(let [left left left (if flag left right)] left)")]
    (with-source
      text
      (fn [path]
        (let [{:keys [result source resolved identities tables report]} (build-report path)
              wire (:report report)
              joins (get wire "bindingJoins")
              local-uses (mapcat #(get % "uses") joins)
              local-order (sort-by #(Integer/parseInt (get % "sourceOrder")) local-uses)
              producer (:producer result)
              core (:checked-core producer)
              package (:package result)]
          (is (= "uniform.export.bindings.0" (get wire "kind")))
          (is (= (get-in package ["integrity" "coreId"]) (get wire "coreId")))
          (is (= (:artifact-id core) (get wire "producerCore")))
          (is (= (get-in producer [:verification :id]) (get wire "producerReport")))
          (is (= wire (:binding-report producer)))
          (is (= (:digest report) (:binding-report-digest producer)))
          (is (= ["b0" "b1" "b2" "b3" "b4"]
                 (mapv #(get % "canonicalBinding") joins)))
          (is (= ["Bool" "I64" "I64" "I64" "I64"]
                 (mapv #(get % "type") joins)))
          (is (= ["left" "left"]
                 (mapv (fn [binding]
                         (get (first (filter #(= (get binding "canonicalBinding")
                                                 (get % "site"))
                                             (get-in package ["provenance" "origins"])))
                              "spelling"))
                       (drop 3 joins))))
          (is (= [["n3"] ["n1"] ["n5"] ["n4"] ["n6"]]
                 (mapv (fn [row] (mapv #(get % "canonicalNode") (get row "uses"))) joins)))
          (is (= ["0" "1" "2" "3" "4"]
                 (mapv #(get % "sourceOrder") local-order)))
          (is (= ["C5" "C5" "C5" "C5" "C5"]
                 (mapv #(get-in % ["producerBinding" "stage"]) joins)))
          (is (= ["C6" "C6" "C6" "C6" "C6"]
                 (mapv #(get-in % ["producerDefinition" "stage"]) joins)))
          (is (= ["0" "1" "2" "3" "4"]
                 (mapv #(get-in % ["producerDefinition" "key" "index"]) joins)))
          (is (= ["1" "3" "4" "5" "6"]
                 (mapv #(get-in % ["producerRead" "key" "index"]) local-order)))
          (is (= (:resolution-index-projection-id tables)
                 (get-in wire ["bindingJoins" 0 "uses" 0 "producerUse" "artifact"])))
          (is (= "uniform.c5-sh07-resolution-index-projection.0"
                 (get-in tables [:resolution-index-projection "kind"])))
          (is (= "1" (get-in tables [:resolution-index-projection "version"])))
          (let [c5 (:resolution-index-projection tables)
                c6 (:subject-index-projection tables)
                c5-id (uc01/identity "uniform.c5-sh07-resolution-index-projection.v1" c5)
                c6-id (uc01/identity "uniform.scalar-c6-index-projection.v1" c6)]
            (is (= c5-id (get c6 "resolutionProjection") (:resolution-index-projection-id tables)))
            (is (= c6-id (:subject-index-projection-id tables)))
            (is (= (mapv :binding-id (:bindings resolved)) (get c5 "definitions")))
            (is (= (:artifact-id core) (get c6 "sourceArtifact")))
            (doseq [binding joins]
              (let [b (get binding "producerBinding")
                    d (get binding "producerDefinition")
                    k (parse-long (get-in b ["key" "ordinal"]))
                    j (parse-long (get-in d ["key" "index"]))]
                (is (= c5-id (get b "artifact")))
                (is (= c6-id (get d "artifact")))
                (is (= (get-in b ["key" "bindingId"]) (get-in c5 ["definitions" k])))
                (is (= (get-in d ["key" "node"]) (get-in c6 ["bindings" j "node"])))
                (doseq [use (get binding "uses")]
                  (let [r (get use "producerRead")
                        u (get use "producerUse")
                        n (parse-long (get-in r ["key" "index"]))
                        m (parse-long (get-in u ["key" "symbolIndex"]))]
                    (is (= c5-id (get u "artifact")))
                    (is (= c6-id (get r "artifact")))
                    (is (= (get-in u ["key" "syntaxId"]) (get-in c5 ["rows" m "syntaxId"])))
                    (is (= (get-in b ["key" "bindingId"]) (get-in c5 ["rows" m "bindingId"])))
                    (is (= (get-in r ["key" "node"]) (get-in c6 ["expressions" n "node"]))))))))
          (is (= "U03-BINDING-UNACCOUNTED-READ"
                 (:id (refusal #(binding-report/project (update tables :locals pop) package)))))
          (is (= 5 (count (:lexical-definitions tables))))
          (is (= 5 (count (:resolved-uses tables))))
          (is (= 5 (count (:bindings tables))))
          (is (= 5 (count (:locals tables))))
          (is (not= (:source-digest tables) (:source-id tables)))
          (is (= (:digest report) (uc01/sha256 ^bytes (:bytes report))))
          (is (java.util.Arrays/equals
               ^bytes (:bytes report)
               ^bytes (:bytes (binding-report/project tables package))))
          (testing "stale source bytes fail before joining"
            (is (= "U03-BINDING-SOURCE-DIGEST"
                   (:id (refusal #(binding-report/producer-tables
                                   (assoc source :digest
                                          (str "sha256:" (apply str (repeat 64 "0"))))
                                   resolved core (:verification producer) package identities))))))
          (testing "producer-node IDs must replay exactly"
            (let [altered (assoc-in identities [0 :node]
                                    "sha256:0000000000000000000000000000000000000000000000000000000000000000")]
              (is (= "U03-BINDING-IDENTITY-TABLE-REPLAY"
                     (:id (refusal #(binding-report/producer-tables
                                     source resolved core (:verification producer)
                                     package altered)))))))
          (testing "duplicated C5 read coordinates are ambiguous"
            (let [altered (update resolved :resolutions conj (first (:resolutions resolved)))]
              (is (= "U03-RESOLUTION-INDEX-PROJECTION-INPUT"
                     (:id (refusal #(binding-report/producer-tables
                                     source altered core (:verification producer)
                                     package identities))))))
          (testing "resolved-vector ordinal is separate from sourceOrder"
            (let [reordered (update resolved :resolutions #(vec (reverse %)))
                  reordered-tables (binding-report/producer-tables
                                    source reordered core (:verification producer)
                                    package identities)
                  reordered-report (binding-report/project reordered-tables package)
                  reordered-uses (->> (get-in reordered-report [:report "bindingJoins"])
                                      (mapcat #(get % "uses"))
                                      (sort-by #(Integer/parseInt (get % "sourceOrder"))))]
              (is (not= (:digest report) (:digest reordered-report)))
              (is (= (mapv #(get % "sourceOrder") local-order)
                     (mapv #(get % "sourceOrder") reordered-uses)))
              (is (not= (mapv #(get-in % ["producerUse" "key" "symbolIndex"]) local-order)
                        (mapv #(get-in % ["producerUse" "key" "symbolIndex"]) reordered-uses)))))
          (testing "wire report is closed over exact package identities"
            (let [altered (assoc-in package ["integrity" "coreId"] (:digest result))]
              (is (= "U03-BINDING-PORTABLE-IDENTITY-MISMATCH"
                     (:id (refusal #(binding-report/project tables altered)))))))))))))
