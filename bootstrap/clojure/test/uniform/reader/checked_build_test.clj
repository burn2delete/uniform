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

(deftest current-reader-checks-the-selected-namespace-after-raw-reader-errors
  (in-temporary-root
   (fn [dir]
     (let [cache (.getCanonicalPath dir)
           jvm (destinations "jvm")
           observe
           (fn [name text]
             (let [source (.getCanonicalPath (io/file dir (str name ".uform")))]
               (spit source text :encoding "UTF-8")
               (try
                 (application/with-destinations
                  source jvm
                  #(bootstrap/compiler-c2-reader-file-artifact-current-cached source cache))
                 (catch clojure.lang.ExceptionInfo error (ex-data error)))))]
       (doseq [[name text diagnostic]
               [["ordinary-comment" "(ns 42) ; #?(:jvm 0)" "C2-NS-SHAPE"]
                ["ordinary-string" "(ns 42) \"#?@(:jvm [])\"" "C2-NS-SHAPE"]
                ["nonliteral" "(ns 42) #?(:jvm 1 :default #?([:jvm (probe)] 2))" "RC-SELECTOR"]
                ["identity" "(ns 42) #?(flag 1)" "RC-AUTHORITY"]
                ["hidden" "(ns m (#?(:jvm :requires :default ns) [dep]))" "RC-AUTHORITY"]
                ["selected" "(ns m (:exports #?(:jvm 42 :default [x])))" "L1-NS-SHAPE"]
                ["malformed" "(ns m (:exports 42)) #?(:jvm 7)" "L1-NS-SHAPE"]]]
         (testing name
           (doseq [_ (range 2)]
             (let [result (observe name text)]
               (is (= diagnostic (:id result)))
               (is (nil? (:c2-reader-artifact result)))))))
       (let [source "(ns m (#?(:jvm :requires :default :imports) [example.dep :as dep]))"
             cold (observe "deps" source)
             warm (observe "deps" source)
             selected (:c2-reader-artifact warm)]
         (is (= :stored (get-in cold [:cache-evidence :status])))
         (is (= :hit (get-in warm [:cache-evidence :status])))
         (is (= (:artifact-id selected) (get-in cold [:c2-reader-artifact :artifact-id])))
         (is (= '[(ns m (:requires [example.dep :as dep]))]
                (mapv :form (bootstrap/c2-reader-artifact-top-level-records selected))))
         (is (some #(= :reader-conditional (:kind %))
                   (get-in warm [:raw-c2-reader-artifact :form-tree]))))))))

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

(deftest portable-single-target-still-checks-each-version
  (in-temporary-root
    (fn [dir]
      (let [source (io/file dir "jvm-versions.uform")
            path (.getCanonicalPath source)
            jvm22 (first (destinations "jvm"))
            matrix [jvm22 (assoc-in jvm22 [:platforms :jvm] "23")]
            policy {:target :jvm :profile :hosted :effects #{:error/raise}
                    :capabilities #{} :safety :safe}]
        (spit source
              (str "(ns reader.example.versions (:profile :hosted) (:targets #{:jvm})\n"
                   "  (:effects #{:error/raise}) (:capabilities #{})\n"
                   "  (:safety :safe) (:exports [score]))\n"
                   "(defn score [^I64 x ^I64 y]\n"
                   "  #?(:jvm/v22 (+ x y) [:jvm/v21 _] (+ y x)))\n")
              :encoding "UTF-8")
        (let [product (application/with-destinations
                        path matrix #(application/current-source-to-verified-mir path policy))
              report (:portable-api product)
              rows (:configurations report)]
          (is (= :passed (:status report)))
          (is (= #{:jvm} (:declared-targets report)))
          (is (= matrix (mapv :descriptor rows)))
          (is (= [0 1] (mapv #(get-in % [:decisions 0 :index]) rows)))
          (is (= [2] (mapv :arity (:public-api-signatures report))))
          (is (= #{(get-in product [:source :content-hash])} (set (map :source-hash rows))))
          (is (= 2 (count (set (map :application-id rows)))))
          (is (= 2 (count (set (map :checked-core-id rows))))))))))

(deftest portable-scalar-construction-cannot-certify-only-one-clause
  ;; The reader may select multiple clauses. The present scalar constructor
  ;; supports one fixed arity and must never publish a partial signature.
  (in-temporary-root
    (fn [dir]
      (let [source (io/file dir "clauses.uform")
            path (.getCanonicalPath source)
            policy {:target :jvm :profile :hosted :effects #{:error/raise}
                    :capabilities #{} :safety :safe}
            header (str "(ns reader.example.overloads (:profile :hosted) (:targets #{:jvm})\n"
                        "  (:effects #{:error/raise}) (:capabilities #{})\n"
                        "  (:safety :safe) (:exports [score]))\n")]
        (doseq [[expected program]
                [["C5-UNRESOLVED" "#?(:jvm (defn score ([^I64 x] (+ x x)) ([^I64 x ^I64 y] (+ x y))))"]
                 ["C5-UNRESOLVED" "(defn score ([^I64 x] (+ x x)) #?@(:jvm [([^I64 x ^I64 y] (+ x y))]))"]
                 ["C5-AMBIGUOUS" "(defn score [^I64 x] (+ x x))\n#?(:jvm (defn score [^I64 x ^I64 y] (+ x y)))"]]]
          (spit source (str header program "\n") :encoding "UTF-8")
          (let [failure (refused
                         #(application/with-destinations
                            path (destinations "jvm")
                            (fn [] (application/current-source-to-verified-mir path policy))))]
            (is (= expected (:id failure)) program)
            (is (= :name-resolution (:stage failure)))
            (is (map? (:source-span failure)))
            (is (nil? (:portable-api failure)))))))))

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

(defn- manual-codec [provider jvm?]
  ;; Retain the same authority for comparison of the selected syntax.
  ;; A plain R1 JS application cannot grant itself a dependency by doing so.
  (str "(ns reader.example.codec (:profile :hosted) (:targets #{:jvm :js-ts})"
       " (:requires [" provider " :as impl])"
       (when jvm? " (:imports [example.jdk :as system :profile :hosted :boundary :interop])")
       " (:effects #{}) (:capabilities #{}) (:exports [encode]) (:safety :safe))\n"
       "(defn encode [^I64 value] (impl/encode value))"))

(defn- dependency-observation [path text descriptor provider cache]
  (let [jvm? (= :jvm (:target descriptor))
        manual (manual-codec provider jvm?)
        expected (mapv :form (bootstrap/read-source-form-records path manual))
        expected-modules (cond-> [provider] jvm? (conj 'example.jdk))]
    (application/with-destinations
     path [descriptor]
     (fn []
       (let [seed (bootstrap/read-source-form-records path text)
             analysis #(bootstrap/module-source-artifact-from-records path text %)
             cold (analysis seed)
             result (bootstrap/compiler-c2-reader-file-artifact-current-cached path cache)
             active (:c2-reader-artifact result)
             selected (bootstrap/c2-reader-artifact-top-level-records active)
             replay (analysis selected)
             fields [:module-dependency-graph :alias-table :import-export-table
                     :profile-boundary-records :namespace-effect-summary
                     :namespace-capability-summary :diagnostics]]
         (is (= descriptor (get-in active [:reader-selection :descriptor])))
         (is (= (:target descriptor) (get-in replay [:namespace-table 0 :target])))
         (is (= expected (mapv :form seed) (mapv :form selected)))
         (is (= expected-modules (mapv :module (get-in replay [:module-dependency-graph :dependencies]))))
         (is (= (select-keys cold fields) (select-keys replay fields)))
         (is (= [] (:diagnostics replay)))
         {:raw-id (get-in result [:raw-c2-reader-artifact :artifact-id])
          :key (get-in result [:cache-evidence :semantic-key-id])
          :status (get-in result [:cache-evidence :status])
          :active-id (:artifact-id active)})))))

(deftest alternating-dependencies-reuse-only-the-raw-c2-entry
  (in-temporary-root
   (fn [dir]
     (let [path (.getCanonicalPath (io/file (fixture "codec")))
           source (slurp path :encoding "UTF-8")
           jvm #(assoc-in (first (destinations "jvm")) [:platforms :jvm] %)
           js (first (destinations "node"))
           cases [[(jvm "11") 'example.codec.jvm] [js 'example.codec.portable]
                  [(jvm "17") 'example.codec.jvm17] [js 'example.codec.portable]
                  [(jvm "20") 'example.codec.jvm17] [js 'example.codec.portable]
                  [(jvm "21") 'example.codec.jvm21] [js 'example.codec.portable]
                  [(jvm "22") 'example.codec.jvm22] [js 'example.codec.portable]
                  [(jvm "23") 'example.codec.jvm21] [js 'example.codec.portable]
                  [(jvm "11") 'example.codec.jvm]]
           observations (mapv (fn [[descriptor provider]]
                                (testing (pr-str descriptor)
                                  (dependency-observation path source descriptor provider
                                                          (.getCanonicalPath dir))))
                              cases)]
       (is (= :stored (:status (first observations))))
       (is (every? #(= :hit (:status %)) (rest observations)))
       (doseq [field [:key :raw-id]]
         (is (every? string? (map field observations)))
         (is (apply = (map field observations))))
       (is (= 7 (count (set (map :active-id observations)))))
       (is (= (:active-id (first observations)) (:active-id (last observations))))
       (is (apply = (map :active-id (take-nth 2 (rest observations)))))))))

(defn- with-jvm-version [path version f]
  (let [descriptor (assoc-in (first (destinations "jvm")) [:platforms :jvm] version)]
    (application/with-destinations path [descriptor] f)))

(defn- source-at [^String text {:keys [byte-start byte-end]}]
  (String. (.getBytes text StandardCharsets/UTF_8) (int byte-start) (int (- byte-end byte-start))
           StandardCharsets/UTF_8))

(deftest selected-metadata-type-references-keep-the-original-spans
  (in-temporary-root
    (fn [dir]
      (let [source (io/file dir "annotations.uform")
            path (.getCanonicalPath source)
            input (str "(ns reader.example.annotation (:profile :hosted) (:target :jvm)\n"
                       "  (:effects #{}) (:capabilities #{}) (:safety :safe) (:exports [score])) ; \u03bb\n"
                       "(defn ^{:type #?(:jvm/v23 MissingR :default I64)} score\n"
                       "  [^{:type #?(:jvm/v22 MissingP :default I64)} x]\n"
                       "  x)\n")
            resolve-at (fn [version]
                         (with-jvm-version path version
                           #(bootstrap/compiler-c5-resolution-file-artifact path)))]
        (spit source input :encoding "UTF-8")
        (let [accepted (resolve-at "21")
              references (get-in accepted [:uniform-resolution-boundary
                                           :authenticated-resolution-request :references])
              types (filterv #(= :type (:position %)) references)]
          (is (= :accepted (:status accepted)))
          (is (= '[I64 I64] (mapv :symbol types)))
          (is (= [[2 1 0] [2 1 1 0 0]]
                 (mapv #(get-in % [:source-span :reader-occurrence :expanded-path]) types)))
          (is (= 2 (count (set (map #(get-in % [:source-span :reader-occurrence :form-id]) types))))))
        (doseq [[version expected line expanded-path] [["22" 'MissingP 4 [2 1 1 0 0]]
                                                      ["23" 'MissingR 3 [2 1 0]]]]
          (let [failure (refused #(resolve-at version))
                span (get-in failure [:source-span :primary])]
            (is (= ["C5-UNRESOLVED" :name-resolution expected]
                   ((juxt :id :stage :symbol) failure)))
            (is (= [path line] ((juxt :source :line-start) span)))
            (is (= (str expected) (source-at input span)))
            (is (= expanded-path (get-in failure [:source-span :reader-occurrence :expanded-path])))
            (is (= [:source :generated] (mapv :kind (:origin-chain failure))))))))))

(deftest only-the-selected-version-reaches-semantic-checks
  (in-temporary-root
    (fn [dir]
      (let [source (io/file dir "isolation.uform")
            path (.getCanonicalPath source)
            policy {:target :jvm :profile :hosted :effects #{} :capabilities #{} :safety :safe}
            compile-at (fn [version]
                         (with-jvm-version path version
                           #(application/current-source-to-verified-mir path policy)))]
        (spit source
              (str "(ns reader.example.isolation (:profile :hosted) (:target :jvm)\n"
                   "  (:effects #{}) (:capabilities #{}) (:safety :safe) (:exports [score]))\n"
                   "(defn score [^I64 x]\n"
                   "  #?(:jvm/v21 x\n"
                   "     :jvm/v22 (+ x true)\n"
                   "     :jvm/v20 (unbound x)\n"
                   "     :jvm/v23 (unbound x)\n"
                   "     :jvm/v24 (+ x x)\n"
                   "     :default (never/run)))\n")
              :encoding "UTF-8")
        (let [application (compile-at "21")
              score (get-in application [:mir-module :functions 'score])]
          (is (= :accepted (:status application)))
          (is (= [0] (mapv :index (get-in application [:reader-selection :decisions]))))
          (is (= :uniform/i64 (:returns score)))
          (is (= {:latent-effects #{} :throws #{} :capabilities #{}}
                 (select-keys score [:latent-effects :throws :capabilities]))))
        (let [failure (refused #(compile-at "22"))
              span (:source-span failure)]
          (is (= ["C7-TYPE-MISMATCH" :type-check] ((juxt :id :stage) failure)))
          (is (= [5 15 25] [(get-in span [:start :line]) (get-in span [:start :column])
                            (get-in span [:end :column])]))
          (is (= "(+ x true)" (source-at (slurp source :encoding "UTF-8") span))))
        (let [failure (refused #(compile-at "23"))
              span (get-in failure [:source-span :primary])]
          (is (= ["C5-UNRESOLVED" :name-resolution 'unbound]
                 ((juxt :id :stage :symbol) failure)))
          (is (= [path 7 16 23] ((juxt :source :line-start :column-start :column-end) span)))
          (is (= "unbound" (source-at (slurp source :encoding "UTF-8") span)))
          (is (seq (:origin-chain failure)))
          (is (some? (get-in failure [:source-span :reader-occurrence :form-id]))))
        (let [failure (refused #(compile-at "24"))]
          (is (= ["C8-UNDECLARED" :effect-check] ((juxt :id :stage) failure)))
          ;; The declaration is the subject of this aggregate effect check.
          (is (= 'score (get-in failure [:facts :function])))
          (is (= :error/raise (get-in failure [:facts :effect])))
          (is (= 3 (get-in failure [:source-span :start :line]))))))))
