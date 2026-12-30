(ns uniform.reader.checked-build-test
  "End-to-end R2 qualification on the actual current-source application and Node 20."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.backend.js :as js]
            [uniform.bootstrap :as bootstrap]
            [uniform.bootstrap-free-leaf-test-runner :as json]
            [uniform.compiler.application :as application])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private root "examples/reader-conditionals/")
(defn- fixture [name] (str root name ".uform"))
(defn- destinations [name]
  (let [input (edn/read-string (slurp (str root name ".edn")))]
    (if (vector? input) input [input])))

(deftest checked-file-expands-the-selected-flat-reader-product
  (doseq [[source matrix target] [["version" "jvm" :jvm] ["scalar" "scalar" :js-ts]]]
    (let [path (fixture source)
          ds (destinations matrix)
          product (application/with-destinations path ds #(bootstrap/check-file-artifact path))
          receipt (:reader-selection product)]
      (is (= target (get-in product [:module :target])))
      (is (= (first ds) (:descriptor receipt)))
      (is (:selected-projection-id receipt))
      (is (seq (:macro-expansion-trace product))))))

(defn- in-temporary-root [f]
  (let [dir (Files/createTempDirectory "uniform-conditional-js-" (make-array FileAttribute 0))]
    (try (f (.toFile dir))
         (finally (js/delete-tree! dir)))))

(defn- emit! [source matrix output]
  (let [build #(application/current-source-to-js-module
                source {:output-path (str output) :target :js-ts
                        :runtime :node20 :language :es2022 :module-format :esm})]
    (if matrix (application/with-destinations source matrix build) (build))))

(defn- immutable-text [dir filename]
  (slurp (io/file dir filename) :encoding "UTF-8"))

(defn- normalized-program
  "Erase only the emitter's literal source records and digest strings.
   Keep operations, guards, error dispatch and every exported wrapper."
  [program]
  (-> program
      (str/replace #"\{\"contentHash\":\"sha256:[0-9a-f]{64}\"[^\n]*\}(?=\);$|\);\n)"
                   (fn [text]
                     (let [record (json/read-strict-component-contract text)]
                       (is (= #{"contentHash" "coreNodeId" "mirInstructionId" "path" "span"}
                              (set (keys record))))
                       "<origin>")))
      (str/replace #"\"sha256:[0-9a-f]{64}\"" "\"<digest>\"")))

(defn- run-score! [path directory]
  (let [script (str "const {score} = await import(process.argv[1]);\n"
                    "const values = [true,false].map(flag => String(score(flag,7n,3n)));\n"
                    "try { score(true, 9223372036854775807n, 1n); process.exit(1); }\n"
                    "catch (e) { console.log(JSON.stringify([values,e.kind,e.source.span])); }")
        result (bootstrap/js-ts-backend-run-node-process!
                ["--input-type=module" "--eval" script
                 (str (.toURI (io/file directory "program.mjs")))]
                path "B6-TARGET" "Node failed to execute a freshly emitted module.")]
    (is (zero? (:exit result)))
    (is (str/blank? (:stderr result)) (:stderr result))
    (json/read-strict-component-contract
     (String. (byte-array (map unchecked-byte (:stdout-bytes result))) StandardCharsets/UTF_8))))

(defn- assert-selected-program [path manual selected]
  (let [program (immutable-text selected "program.mjs")
        source (slurp path :encoding "UTF-8")
        source-map (json/read-strict-component-contract
                    (immutable-text selected "program.mjs.map"))
        [values kind span] (run-score! path selected)
        [other other-kind] (run-score! "examples/checked-js/acceptance.uform" manual)
        bytes (.getBytes ^String source StandardCharsets/UTF_8)
        start (get span "byte-start")]
    (is (not (re-find #"(?i)omitted|unavailable|:node|:jvm|platform|#\?" program)))
    (is (= (normalized-program (immutable-text manual "program.mjs"))
           (normalized-program program)))
    (is (= (immutable-text manual "program.d.ts") (immutable-text selected "program.d.ts")))
    (is (= ["10" "7"] values other))
    (is (= ":overflow" kind other-kind))
    (is (= [source] (get source-map "sourcesContent")))
    (is (= [(.getCanonicalPath (io/file path))] (get source-map "sources")))
    (is (= (first (get source-map "sources")) (get span "file")))
    (is (= 14 (get-in span ["start" "line"])))
    (is (= 20 (get-in span ["start" "column"])))
    (is (= "(+ left right)"
           (String. bytes (int start) (int (- (get span "byte-end") start))
                    StandardCharsets/UTF_8)))))

(deftest checked-js-equivalent-to-manual-selection
  (in-temporary-root
    (fn [dir]
      (let [path (fixture "scalar")
            matrix (destinations "scalar")
            manual (io/file dir "manual")
            selected (io/file dir "selected")
            control (emit! "examples/checked-js/acceptance.uform" nil manual)
            result (emit! path matrix selected)
            selection (get-in result [:application :reader-selection])]
        (is (= :emitted (:status control) (:status result)))
        (is (nil? (get-in control [:manifest :reader-selection])))
        (is (= (first matrix) (:descriptor selection)))
        (is (= selection (get-in result [:manifest :reader-selection])
               (get-in result [:provenance :reader-selection])))
        (is (= [1 0 0 0] (mapv :index (:decisions selection))))
        (is (= [0 1 2 1] (mapv (comp count :inserted) (:decisions selection))))
        (is (= (:source-hash selection) (get-in result [:application :source :content-hash])))
        (is (every? string? ((juxt :selected-projection-id :source-artifact-id :identity) selection)))
        (assert-selected-program path manual selected)))))

(defn- refused [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo e (ex-data e))))

(deftest refuse-unsupported-runtime-or-conflicting-request
  (in-temporary-root
    (fn [dir]
      (let [path (fixture "scalar")
            output (io/file dir "invalid")
            matrix (destinations "scalar")]
        (doseq [invalid [(assoc-in matrix [0 :platforms :node] "21")
                         (destinations "jvm")]]
          (is (= "B6-TARGET" (:id (refused #(emit! path invalid output)))))
          (is (not (.exists output))))))))

(deftest portable-checked-products-remain-independent
  (in-temporary-root
    (fn [dir]
      (let [path (fixture "portable")
            matrix (destinations "node")
            output (io/file dir "portable")
            result (emit! path matrix output)
            product (:application result)
            report (:portable-api product)
            [js jvm] (:configurations report)]
        (is (= :passed (:status report)))
        (is (= report (get-in result [:manifest :portable-api])
               (get-in result [:provenance :portable-api])))
        (is (= matrix (mapv :descriptor (:configurations report))))
        (is (= (get-in product [:source :content-hash]) (:source-hash js) (:source-hash jvm)))
        (is (= (get-in product [:checked-core :artifact-id]) (:checked-core-id js)))
        (is (not= (:checked-core-id js) (:checked-core-id jvm)))
        (is (not= (:application-id js) (:application-id jvm)))
        (is (= [0 0] (mapv :index (:decisions js))))
        (is (= [1 1] (mapv :index (:decisions jvm))))
        (is (= ['score] (mapv :name (:public-api-signatures report))))
        (is (= [3] (mapv :arity (:public-api-signatures report))))
        (is (= ["10" "7"] (first (run-score! path output))))))))

(def ^:private differing-exports
  (str "(ns reader.example.incompatible\n"
       "  (:profile :hosted) (:targets #{:jvm :js-ts})\n"
       "  (:effects #{:error/raise}) (:capabilities #{})\n"
       "  (:safety :safe) (:exports [score]))\n"
       "#?(:js-ts (defn score [^I64 x ^I64 y] (+ x y))\n"
       "   :jvm (defn score [^I64 x] (+ x x)))\n"))

(deftest portable-refusal-before-output
  (in-temporary-root
    (fn [dir]
      (let [source (io/file dir "incompatible.uform")
            path (.getCanonicalPath source)
            output (io/file dir "refused")
            matrix (destinations "node")]
        (spit source differing-exports :encoding "UTF-8")
        (testing "a missing locked target is never inferred"
          (let [error (refused #(emit! path [(first matrix)] output))]
            (is (= "RC-PORTABILITY" (:id error)))
            (is (= [:jvm] (get-in error [:facts :missing-targets])))
            (is (not (.exists output)))))
        (testing "two genuinely checked, individually legal public arities disagree"
          (let [error (refused #(emit! path matrix output))]
            (is (= "RC-PORTABILITY" (:id error)))
            (is (= [1 2]
                   (mapv #(get-in error [:facts :uniform-comparison :facts % 0 :arity])
                         [:reference-signatures :observed-signatures])))
            (is (not (.exists output)))))))))

(deftest portable-refusal-identifies-an-additional-version
  (in-temporary-root
    (fn [dir]
      (let [source (io/file dir "version-drift.uform")
            path (.getCanonicalPath source)
            output (io/file dir "refused-version")
            [js jvm22] (destinations "node")
            jvm23 (assoc-in jvm22 [:platforms :jvm] "23")]
        ;; The first JVM and JS products agree. The extra JVM version must
        ;; still get its own checked application and public comparison.
        (spit source (str/replace differing-exports
                                  "   :jvm (defn score [^I64 x]"
                                  (str "   :jvm (defn score [^I64 x ^I64 y] (+ x y))\n"
                                       "   :jvm/v23 (defn score [^I64 x]"))
              :encoding "UTF-8")
        (let [error (refused #(emit! path [js jvm22 jvm23] output))]
          (is (= "RC-PORTABILITY" (:id error)))
          (is (= {:js-ts js :jvm jvm23} (get-in error [:facts :compared-destinations])))
          (is (= [1 2]
                 (mapv #(get-in error [:facts :uniform-comparison :facts % 0 :arity])
                       [:reference-signatures :observed-signatures])))
          (is (not (.exists output))))))))
