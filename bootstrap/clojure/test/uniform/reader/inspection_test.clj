(ns uniform.reader.inspection-test
  "Exercise the production C3/C4/C5 command dispatch and evidence chains."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap]
            [uniform.cli.dispatch :as dispatch]
            [uniform.reader.conditionals :as reader])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private version "examples/reader-conditionals/version.uform")
(def ^:private destination "examples/reader-conditionals/jvm.edn")

(defn- inspect [command path]
  (let [observed (atom nil)
        invoke (fn [sym]
                 (let [operation (ns-resolve 'uniform.bootstrap sym)]
                   (fn [& args]
                     (let [result (apply operation args)]
                       (reset! observed result)
                       result))))
        output (with-out-str
                 (is (dispatch/dispatch! invoke [command path "--destination" destination])))]
    (is (pos? (count output)))
    (is (not (reader/current-request? path)))
    (is (str/starts-with? (:artifact-id @observed) "sha256:"))
    @observed))

(defn- assert-syntax [syntax indexes]
  (let [reader (:c2-reader-artifact syntax)
        selection (:reader-selection reader)]
    (is (= :uniform/stage0-c3-syntax-object-artifact (:kind syntax)))
    (is (= "22" (get-in selection [:descriptor :platforms :jvm])))
    (is (= indexes (mapv :index (:decisions selection))))
    (is (some? (:full-c2-artifact reader)))
    (is (= (get-in reader [:full-c2-artifact :artifact-id]) (:source-artifact-id selection)))
    (is (seq (:syntax-object-stream syntax)))
    reader))

(deftest selected-views-survive-each-inspection-command
  (doseq [[command macro-key]
          [["compiler-c3-syntax" nil]
           ["compiler-c4-macro" :sh05-macro-expansion-artifact]
           ["compiler-c5-resolution" :sh05-macro-artifact]]]
    (testing command
      (let [artifact (inspect command version)
            syntax (if macro-key
                     (get-in artifact [macro-key :uniform-macro-boundary :authenticated-sh04-artifact])
                     artifact)
            reader (assert-syntax syntax [0 0])]
        (when macro-key
          (is (= (:artifact-id syntax)
                 (get-in artifact [macro-key :sh04-syntax-artifact :artifact-id]))))
        (is (= '(defn main [] (let [version "exact"] (println version)))
               (last (:parsed-semantic-values reader))))
        (is (seq (:capability-based-proof artifact)))
        (case command
          "compiler-c4-macro"
          (do
            (is (= :uniform/stage0-c4-macro-expansion-artifact (:kind artifact)))
            (is (false? (get-in artifact [:execution-boundary :self-hosting-credit?])))
            (is (= (:expanded-syntax-stream artifact)
                   (get-in artifact [:sh05-macro-expansion-artifact :expanded-syntax-stream])))
            (is (seq (:expanded-syntax-stream artifact))))
          "compiler-c5-resolution"
          (do
            (is (= :uniform/sh06-resolution-artifact (:kind artifact)))
            (is (= :accepted (:status artifact)))
            (is (empty? (:diagnostics artifact)))
            (is (seq (:resolution-table artifact)))
            (let [refs (get-in artifact [:uniform-resolution-boundary :authenticated-resolution-request :references])
                  call (first (filter #(= 'println (:symbol %)) refs))
                  span (:source-span call)
                  site (:reader-occurrence span)
                  node (first (filter #(= (:form-id site) (:form-id %)) (:form-tree reader)))]
              (is (= 'println (:value node)))
              (is (= [2 2 2 0] (:expanded-path site)))
              (is (= 16 (get-in span [:primary :line-start])))
              (is (= (get-in node [:span :byte-start]) (get-in span [:primary :byte-start])))
              (is (= (get-in site [:owner-span :primary]) (second (:all span))))))
          nil)))))

(deftest selected-template-expands-the-chosen-initializer-and-body
  (let [fixture "bootstrap/clojure/fixtures/accepted/compiler-c4-macro-engine.uform"
        source (-> (slurp fixture :encoding "UTF-8")
                   (str/replace "\"captured\"" "#?(:jvm \"chosen\" :default (never-expand 7))")
                   (str/replace "(do (splice-unquote body))"
                                "(do #?@(:jvm [42] :default [(never-expand 8)]) (splice-unquote body))"))
        path (Files/createTempFile "uniform-template-" ".uform" (make-array FileAttribute 0))]
    (try
      (spit (.toFile path) source :encoding "UTF-8")
      (let [artifact (inspect "compiler-c4-macro" (str path))
            forms (mapv :form (:expanded-syntax-stream artifact))
            decisions (get-in artifact [:macro-expansion-input :reader-selection :decisions])]
        (is (= [0 0] (mapv :index decisions)))
        (is (some #{'(def captured-value (let [local-name "chosen"] (do 42 local-name)))} forms))
        (is (not-any? #{'never-expand} (tree-seq coll? seq forms)))
        (is (seq (:hygiene-capture-records artifact)))
        (is (= :passed (get-in artifact [:trace-replay-report :status]))))
      (finally (Files/deleteIfExists path)))))

(deftest selected-native-macros-retain-capture-and-replay-evidence
  (let [fixture "bootstrap/clojure/fixtures/accepted/compiler-c4-macro-engine.uform"
        source (str/replace (slurp fixture :encoding "UTF-8")
                            "(stage0-build 42)"
                            "#?(:jvm (stage0-build 42) :default (never-expand 7))")
        path (Files/createTempFile "uniform-conditional-c4-" ".uform" (make-array FileAttribute 0))]
    (try
      (spit (.toFile path) source :encoding "UTF-8")
      (let [artifact (inspect "compiler-c4-macro" (str path))
            selection (get-in artifact [:macro-expansion-input :reader-selection])]
        (is (= "22" (get-in selection [:descriptor :platforms :jvm])))
        (is (= [0] (mapv :index (:decisions selection))))
        (is (some? (:identity selection)))
        (is (= (:identity selection)
               (get-in artifact [:expansion-cache-key :payload :reader-and-namespace-config
                                 :reader-selection-id])))
        (is (seq (get-in artifact [:c3-syntax-object-artifact :syntax-object-stream])))
        (is (seq (:hygiene-capture-records artifact)))
        (is (= :passed (get-in artifact [:trace-replay-report :status])))
        (is (= :complete (get-in artifact [:macro-safety-report :status])))
        (is (true? (get-in artifact [:capability-based-proof :generated-unsafe-checked?])))
        (is (seq (:macro-expansion-trace artifact)))
        (is (not-any? #{'never-expand}
                      (tree-seq coll? seq (mapv :form (:expanded-syntax-stream artifact))))))
      (finally (Files/deleteIfExists path)))))
