(ns uniform.self-hosting.sh01-ownership-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :as test :refer [deftest is testing]]
            [uniform.self-hosting-test-runner :as runner]))

(import '(java.nio.file Files LinkOption Paths)
        '(java.nio.file.attribute FileAttribute))

(defn- repository-root
  []
  (let [resource
        (io/resource "uniform/self_hosting/sh01_ownership_test.clj")]
    (when-not resource
      (throw (ex-info "SH-01 test source is not on the classpath"
                      {:id "SH01-TEST-SOURCE"})))
    (loop [path (.getParent (.toPath (io/file (.toURI resource))))]
      (cond
        (nil? path)
        (throw (ex-info "Repository root could not be located"
                        {:id "SH01-REPOSITORY-ROOT"}))

        (and (.isFile (.toFile (.resolve path "deps.edn")))
             (.isFile
              (.toFile
               (.resolve path "docs/self-hosting-slice-ownership.edn"))))
        path

        :else
        (recur (.getParent path))))))

(def ^:private root (delay (repository-root)))

(defn- path
  [relative]
  (.toFile (.resolve @root relative)))

(defn- ownership-record
  []
  (edn/read-string
   {:readers *data-readers*}
   (slurp (path "docs/self-hosting-slice-ownership.edn"))))

(defn- uniform-module-paths
  []
  (let [source-roots (map path ["bootstrap/uniform/src"
                                "language/compiler/src"
                                "language/runtime/src"])
        root-path @root]
    (->> source-roots
         (mapcat file-seq)
         (filter #(.isFile %))
         (filter #(str/ends-with? (.getName %) ".uform"))
         (map #(str (.relativize root-path (.toPath %))))
         (map #(str/replace % java.io.File/separator "/"))
         set)))

(defn- top-level-paths
  "Returns exact, direct-child paths for a Stage0 root.

  The Stage0 component contract intentionally excludes nested runner and
  self-hosting infrastructure.  Keep this helper exact so an unrelated file
  cannot silently enter the owner projection.
  "
  [relative-root suffix]
  (let [root-file (path relative-root)
        root-path @root]
    (->> (.listFiles root-file)
         (filter #(.isFile %))
         (filter #(str/ends-with? (.getName %) suffix))
         (map #(str (.relativize root-path (.toPath %))))
         (map #(str/replace % java.io.File/separator "/"))
         set)))

(defn- stage0-source-paths
  []
  (top-level-paths "bootstrap/clojure/src/uniform" ".clj"))

(defn- stage0-test-paths
  []
  (top-level-paths "bootstrap/clojure/test/uniform" "_test.clj"))

(defn- all-direct-stage0-test-paths
  []
  (top-level-paths "bootstrap/clojure/test/uniform" ".clj"))

(defn- stage0-component-id
  "Derives the reviewed Stage0 id from one exact source/test stem."
  [relative]
  (some-> (re-find
           #"^bootstrap/clojure/(?:src|test)/uniform/([^/]+?)(?:_test)?\.clj$"
           relative)
          second
          (str/replace "_test" "")
          (str/replace "_" "-")))

(defn- paired-stage0-path
  [relative]
  (when-let [id (stage0-component-id relative)]
    (let [stem (str/replace id "-" "_")]
      (cond
        (str/starts-with? relative "bootstrap/clojure/src/")
        (str "bootstrap/clojure/test/uniform/" stem "_test.clj")

        (str/starts-with? relative "bootstrap/clojure/test/")
        (str "bootstrap/clojure/src/uniform/" stem ".clj")))))

(defn- coordinator-support-paths
  "Return top-level Clojure coordinator reservations outside paired Stage0.

  Coordinator runners and P15 integration surfaces are intentionally not
  Stage0 components and must not be admitted by the leaf projection merely
  because they are direct children of a Stage0 source or test root.
  "
  [record]
  (->> (concat (get-in record [:coordinator-owned :central-routing])
               (get-in record
                       [:coordinator-owned
                        :p15-coordinator-integration-reservations])
               (get-in record
                       [:coordinator-owned
                        :coordinator-runner-integration-reservations]))
       (filter #(re-find
                 #"^bootstrap/clojure/(?:src|test)/uniform/[^/]+\.clj$"
                 %))
       set
       (#(disj %
               "bootstrap/clojure/src/uniform/bootstrap.clj"
               "bootstrap/clojure/test/uniform/bootstrap_test.clj"))))

(deftest ownership-record-is-total-and-unambiguous
  (let [record (ownership-record)
        module-owners (:module-owners record)
        actual-uniform-modules (uniform-module-paths)
        all-direct-stage0-sources (stage0-source-paths)
        all-direct-stage0-tests (all-direct-stage0-test-paths)
        auxiliary (:auxiliary-test-associations record)
        auxiliary-paths (into (set (keys auxiliary)) (map :source-path (vals auxiliary)))
        helper-paths (set (keys (:production-helper-associations record)))
        direct-helper-paths (set (filter #(re-matches #"bootstrap/clojure/src/uniform/[^/]+\.clj" %)
                                        helper-paths))
        support-paths (coordinator-support-paths record)
        support-test-paths
        (set (filter #(str/starts-with?
                      % "bootstrap/clojure/test/uniform/")
                     support-paths))
        actual-stage0-sources
        (set/difference all-direct-stage0-sources support-paths auxiliary-paths)
        actual-stage0-tests
        (set/difference all-direct-stage0-tests support-paths auxiliary-paths)
        actual-stage0-paths (set/union actual-stage0-sources actual-stage0-tests)
        declared-modules (set (keys module-owners))
        slice-ids (set (keys (:slice-owners record)))
        expected-slice-ids
        (set (map #(format "SH-%02d" %) (range 30)))
        declared-uniform-modules
        (set (filter #(or (str/starts-with? % "bootstrap/uniform/src/")
                          (str/starts-with? % "language/compiler/src/")
                          (str/starts-with? % "language/runtime/src/"))
                     declared-modules))
        declared-stage0-paths
        (set/difference
         (set (filter #(re-find
                        #"^bootstrap/clojure/(?:src|test)/uniform/[^/]+$"
                        %)
                       declared-modules))
         support-paths)]
    (testing "the countable plan and all current Uniform modules have one owner"
      (is (= :uniform/self-hosting-slice-ownership-v1 (:schema record)))
      (is (= "SH-01" (:slice record)))
      (is (= :complete (:status record)))
      (is (= :master-coordinator (:integration-owner record)))
      (is (= expected-slice-ids slice-ids))
      (is (= actual-uniform-modules declared-uniform-modules))
      (is (= 78 (count actual-uniform-modules)))
      (is (= :sh-verification (module-owners "language/compiler/src/uniform/formal/kernel.uform")))
      (doseq [reader ["language/compiler/src/uniform/compiler/reader_conditionals.uform"
                      "language/compiler/src/uniform/compiler/reader_projection.uform"]]
        (is (= :sh-reader (module-owners reader)) reader))
      (let [selector "language/compiler/src/uniform/compiler/scalar_select_checked_core.uform"]
        (is (= :master-coordinator (module-owners selector)))
        (is (some #{selector} (get-in record [:coordinator-owned :integration-surfaces]))))
      (is (= :sh-artifact-emission
             (module-owners "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform")))
      (is (= :sh-target-llvm
             (module-owners "language/compiler/src/uniform/backend/b3_native_codegen.uform")))
      (is (= (set/difference (stage0-test-paths) support-paths auxiliary-paths)
             actual-stage0-tests))
      (is (= all-direct-stage0-tests
             (set/union actual-stage0-tests support-test-paths (set (keys auxiliary)))))
      (is (empty? (set/intersection actual-stage0-tests support-paths)))
      (is (= (+ 110 (count direct-helper-paths)) (count actual-stage0-paths)))
      (is (= actual-stage0-paths declared-stage0-paths))
      (is (= (+ 213 (count helper-paths)) (count module-owners)))
      (is (every? keyword? (vals module-owners))))
    (testing "coordinator support paths stay reserved outside paired Stage0"
      (is (= 20 (count support-paths)))
      (doseq [relative ["bootstrap/clojure/src/uniform/stage0_output.clj"
                        "bootstrap/clojure/src/uniform/stage2_plan_compiler.clj"
                        "bootstrap/clojure/test/uniform/compiler_probe_test.clj"
                        "bootstrap/clojure/test/uniform/stage2_plan_compiler_test.clj"
                        "bootstrap/clojure/test/uniform/native_syntax_invocation_test.clj"
                        "bootstrap/clojure/test/uniform/reader_invocation_test.clj"]]
        (is (contains? support-paths relative))
        (is (some #{relative} (get-in record [:coordinator-owned :central-routing]))))
      (is (contains? support-paths
                     "bootstrap/clojure/src/uniform/authenticated_artifact_pipeline.clj"))
      (is (every? #(or (not (contains? module-owners %))
                       (= :master-coordinator (get module-owners %)))
                  support-paths))
      (is (empty? (set/intersection actual-stage0-paths support-paths))))
    (testing "all exact module-owner paths exist and source/test owners are paired"
      (doseq [relative declared-modules]
        (is (.isFile (path relative)) relative))
      (doseq [source (set/difference actual-stage0-sources helper-paths)
              :let [test (paired-stage0-path source)]]
        (is (some? test) source)
        (is (= (get module-owners source)
               (get module-owners test))
            [source test]))
      (doseq [test actual-stage0-tests
              :let [source (paired-stage0-path test)]]
        (is (some? source) test)
        (is (= (get module-owners test)
               (get module-owners source))
            [test source])))
    (testing "coordinator-only integration modules are not assigned to a leaf"
      (doseq [module
              (get-in record [:coordinator-owned :integration-surfaces])
              :when (or (str/starts-with? module "bootstrap/uniform/src/")
                         (str/starts-with? module "language/compiler/src/")
                         (str/starts-with? module "language/runtime/src/"))]
        (is (= :master-coordinator (get module-owners module)) module)))
    (testing "reserved Stage0 ids cover exactly the 55 source components"
      (let [reserved (:reserved-leaf-modules record)
            primary-sources (set/difference actual-stage0-sources helper-paths)
            expected-ids (set (map stage0-component-id primary-sources))]
        (is (= 55 (count reserved)))
        (is (= expected-ids (set (keys reserved))))
        (doseq [source primary-sources
                :let [id (stage0-component-id source)
                      owner (get module-owners source)]]
          (is (some? id) source)
          (is (= owner (get reserved id)) [id source]))))))

(def ^:private macro-helper-path "bootstrap/clojure/src/uniform/macro_run_storage.clj")
(def ^:private macro-helper-consumer
  "bootstrap/clojure/src/uniform/macro.clj")
(def ^:private macro-helper-test
  "bootstrap/clojure/test/uniform/self_hosting/macro_run_storage_test.clj")
(def ^:private reader-helper-path "bootstrap/clojure/src/uniform/reader.clj")
(def ^:private reader-helper-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/foundation/00004-max-reader-form-depth.clj")
(def ^:private reader-helper-test
  "bootstrap/clojure/test/uniform/reader/artifact_test.clj")
(def ^:private syntax-helper-path "bootstrap/clojure/src/uniform/syntax.clj")
(def ^:private syntax-helper-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/compiler/00856-compiler-c3-syntax-source-artifact.clj")
(def ^:private syntax-helper-test "bootstrap/clojure/test/uniform/syntax/pipeline_test.clj")
(def ^:private macro-stage-path "bootstrap/clojure/src/uniform/macro.clj")
(def ^:private macro-stage-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/self-hosting-sh03-sh07/00857-sh05-macro-source-relative-path.clj")
(def ^:private macro-native-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/compiler/00028-compiler-c3-syntax-source-artifact.clj")
(def ^:private macro-stage-test "bootstrap/clojure/test/uniform/macro/pipeline_test.clj")


(def ^:private core-stage-path "bootstrap/clojure/src/uniform/checked_core.clj")
(def ^:private core-stage-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/self-hosting-sh03-sh07/00885-sh07-core-source-relative-path.clj")
(def ^:private core-stage-test "bootstrap/clojure/test/uniform/checked_core/pipeline_test.clj")
(def ^:private types-stage-path "bootstrap/clojure/src/uniform/types.clj")
(def ^:private types-stage-consumer "bootstrap/clojure/src/uniform/c7_type_checker/inference.clj")
(def ^:private types-stage-test "bootstrap/clojure/test/uniform/c7_type_checker_test.clj")
(def ^:private mir-stage-path "bootstrap/clojure/src/uniform/mir.clj")
(def ^:private mir-stage-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00739-p15-s23-c11-mir-validate-terminator.clj")
(def ^:private mir-stage-test "bootstrap/clojure/test/uniform/mir/pipeline_test.clj")
(def ^:private runtime-stage-path "bootstrap/clojure/src/uniform/runtime.clj")
(def ^:private runtime-stage-consumer
  "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00593-p15-s23-stage2-runtime-execute-function.clj")
(def ^:private runtime-stage-test "bootstrap/clojure/test/uniform/runtime/pipeline_test.clj")

(def ^:private optimization-stage-path "bootstrap/clojure/src/uniform/optimization.clj")
(def ^:private optimization-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00750-p15-s23-c13-comparison-fold-reconstruction.clj")
(def ^:private optimization-stage-test "bootstrap/clojure/test/uniform/optimization/pipeline_test.clj")

(def ^:private llvm-data-stage-path "bootstrap/clojure/src/uniform/backend/llvm.clj")
(def ^:private llvm-data-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_llvm/005-lowering-reconstruction-and-builder.clj")
(def ^:private llvm-data-stage-test "bootstrap/clojure/test/uniform/backend/llvm/pipeline_test.clj")

(def ^:private c-emission-stage-path "bootstrap/clojure/src/uniform/backend/c.clj")
(def ^:private c-emission-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00750-p15-s23-c13-c14-b1-authority-token-023-p15-s23-b2-c17-operation-expression-through-p15-s23-b2-c17-discard-cast-records.clj")
(def ^:private c-emission-stage-test "bootstrap/clojure/test/uniform/backend/c/pipeline_test.clj")

(def ^:private wasm-codec-stage-path "bootstrap/clojure/src/uniform/backend/wasm.clj")
(def ^:private wasm-codec-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00756-p15-s23-b4-wasm-authority-token-002-p15-s23-b4-wasm-operation-bytes-through-p15-s23-b4-wasm-canonical-bounded-octet.clj")
(def ^:private wasm-codec-stage-test "bootstrap/clojure/test/uniform/backend/wasm/pipeline_test.clj")

(def ^:private jvm-source-stage-path "bootstrap/clojure/src/uniform/backend/jvm.clj")
(def ^:private jvm-source-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00773-jvm-backend-value-source.clj")
(def ^:private jvm-source-stage-test "bootstrap/clojure/test/uniform/backend/jvm/pipeline_test.clj")

(def ^:private js-source-stage-path "bootstrap/clojure/src/uniform/backend/js.clj")
(def ^:private js-source-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00767-c-backend-file-artifact.clj")
(def ^:private js-source-stage-test "bootstrap/clojure/test/uniform/backend/js/pipeline_test.clj")

(def ^:private lowering-stage-path "bootstrap/clojure/src/uniform/lowering.clj")
(def ^:private lowering-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00750-p15-s23-c13-c14-b1-authority-token-012-p15-s23-c14-policy-base-through-p15-s23-b2-c17-expected-source-content-hash.clj")
(def ^:private lowering-stage-test "bootstrap/clojure/test/uniform/lowering/pipeline_test.clj")

(def ^:private effects-stage-path "bootstrap/clojure/src/uniform/effects.clj")
(def ^:private effects-stage-consumer "bootstrap/clojure/src/uniform/c8_effect_checker/facts.clj")
(def ^:private effects-stage-test "bootstrap/clojure/test/uniform/c8_effect_checker_test.clj")

(def ^:private package-stage-path "bootstrap/clojure/src/uniform/package.clj")
(def ^:private package-stage-consumer "bootstrap/clojure/src/uniform/build/package_selection.clj")
(def ^:private package-policy-consumer "bootstrap/clojure/src/uniform/build/package_policy.clj")
(def ^:private package-stage-test "bootstrap/clojure/test/uniform/package/pipeline_test.clj")

(def ^:private ownership-stage-path "bootstrap/clojure/src/uniform/ownership.clj")
(def ^:private ownership-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00694-p15-s23-closed-core-persistent-aliasing-valid.clj")
(def ^:private ownership-stage-test "bootstrap/clojure/test/uniform/ownership/pipeline_test.clj")

(def ^:private standard-library-stage-path "bootstrap/clojure/src/uniform/standard_library.clj")
(def ^:private standard-library-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/foundation/00081-record-standard-library-call.clj")
(def ^:private standard-library-stage-test "bootstrap/clojure/test/uniform/standard_library/pipeline_test.clj")

(def ^:private tooling-stage-path "bootstrap/clojure/src/uniform/tooling.clj")
(def ^:private tooling-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/platform-phases/00349-p13-tooling-proof.clj")
(def ^:private tooling-stage-test "bootstrap/clojure/test/uniform/tooling/pipeline_test.clj")

(def ^:private bootstrap-literals-stage-path "bootstrap/clojure/src/uniform/bootstrap/module_literals.clj")
(def ^:private bootstrap-literals-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00580-p15-s23-stage2-module-source.clj")
(def ^:private bootstrap-literals-stage-test "bootstrap/clojure/test/uniform/bootstrap/module_literals_test.clj")

(def ^:private build-validation-stage-path "bootstrap/clojure/src/uniform/build.clj")
(def ^:private build-validation-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/foundation/00537-validate-stage0-compiled-ai-provider.clj")
(def ^:private build-validation-stage-test "bootstrap/clojure/test/uniform/build/pipeline_test.clj")

(def ^:private release-inventory-stage-path "bootstrap/clojure/src/uniform/release.clj")
(def ^:private release-inventory-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/release-p18/00906-p18-t02-source-material.clj")
(def ^:private release-inventory-stage-test "bootstrap/clojure/test/uniform/release/pipeline_test.clj")
(def ^:private process-supervision-helper-path
  "bootstrap/clojure/src/uniform/process_supervision.clj")
(def ^:private process-supervision-helper-consumer "tools/ci/run.clj")
(def ^:private process-supervision-helper-test "tools/ci/run_test.clj")

(def ^:private safety-stage-path "bootstrap/clojure/src/uniform/safety.clj")
(def ^:private safety-stage-consumer "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00684-p15-s23-closed-core-recomputed-node-type.clj")
(def ^:private safety-stage-test "bootstrap/clojure/test/uniform/safety/pipeline_test.clj")

(defn- production-helper-record [record source-path]
  (get-in record [:production-helper-associations source-path]))

(defn- production-helper-association
  "Project one contract helper into the EDN ownership representation.

  The component contract is the single source for helper identity, paths,
  namespaces and owners.  The ownership document contributes only its slice
  label; all other fields are checked against this projection below."
  [record helper]
  (let [source (get helper "source")
        consumer (get helper "consumer")
        test (get helper "test")
        source-path (get source "path")
        owner (keyword (get helper "owner"))]
    [source-path
     {:namespace (symbol (get source "namespace"))
      :owner owner
      :slice (:slice (production-helper-record record source-path))
      :consumer-path (get consumer "path")
      :test-path (get test "path")}]))

(defn- production-helper-slice-valid?
  [record owner slice]
  (let [leaf-owner (get-in record [:slice-owners slice :leaf-owner])]
    (or (= owner leaf-owner)
        (and (= owner :master-coordinator)
             (contains? #{"SH-00" "SH-01" "SH-17" "SH-24"} slice))
        (and (= slice "SH-18")
             (contains? #{:sh-target-c :sh-target-llvm :sh-target-mlir :sh-target-gpu :sh-target-hdl :sh-target-workflow :sh-target-query :sh-target-mobile} owner)
             (= :sh-target-native leaf-owner))
        (and (= slice "SH-00")
             (contains? #{:sh-target-js :sh-target-jvm} owner)
             (= :sh-target-wasm leaf-owner)))))

(defn- production-helper-registration-valid? [record contract]
  (let [helpers (get contract "production_helpers")
        source-paths (mapv #(get-in % ["source" "path"]) helpers)
        associations (into {} (map #(production-helper-association record %) helpers))
        module-owners (:module-owners record)
        standalone-test-owners (:standalone-test-owners record)
        valid-helper?
        (fn [helper]
          (let [source (get helper "source")
                consumer (get helper "consumer")
                test (get helper "test")
                source-path (get source "path")
                consumer-path (get consumer "path")
                test-path (get test "path")
                owner (keyword (get helper "owner"))
                association (get associations source-path)
                projected-association (second (production-helper-association record helper))
                slice (:slice association)]
            (and (map? helper)
                 (string? (get helper "id"))
                 (contains? #{"production-stage-helper"
                              "production-verification-helper"}
                            (get helper "kind"))
                 (keyword? owner)
                 (= owner (keyword (get consumer "owner")))
                 (every? string? [source-path (get source "namespace")
                                  consumer-path (get consumer "namespace")
                                  test-path (get test "namespace")
                                  (get test "registration")])
                 (every? #(.isFile (path %))
                         [source-path consumer-path test-path])
                 (map? association)
                 (= projected-association (production-helper-record record source-path))
                 (= association (production-helper-record record source-path))
                 (production-helper-slice-valid? record owner slice)
                 (= owner (get module-owners source-path))
                 (or (not (contains? module-owners test-path))
                     (= owner (get module-owners test-path)))
                 (= (if (contains? standalone-test-owners test-path)
                      "standalone"
                      (if (= "production-verification-helper" (get helper "kind"))
                        "coordinator"
                        "bootstrap-free"))
                    (get test "registration"))
                 (if (= "standalone" (get test "registration"))
                   (= {:namespace (symbol (get test "namespace"))
                       :slice (:slice association)
                       :owner owner}
                      (get standalone-test-owners test-path))
                   true))))]
    (and (vector? helpers)
         (= (count helpers) (count (set (map #(get % "id") helpers))))
         (= (count helpers) (count (set source-paths)))
         (= (set source-paths)
            (set (keys (:production-helper-associations record))))
         (= associations (:production-helper-associations record))
         (every? valid-helper? helpers))))

(deftest process-supervision-helper-has-an-explicit-consumer-and-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers"))
                               "process-supervision")]
    (is (production-helper-registration-valid? record contract))
    (is (not (neg? helper-index)))
    (doseq [relative [process-supervision-helper-path
                      process-supervision-helper-consumer
                      process-supervision-helper-test]]
      (is (.isFile (path relative)) relative))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader.
                          (io/reader (path process-supervision-helper-path)))]
        (is (= 'uniform.process-supervision (second (read reader))))))
    (is (str/includes? (slurp (path process-supervision-helper-consumer))
                       "uniform.process-supervision"))
    (doseq [bad [(update record :module-owners dissoc process-supervision-helper-path)
                 (assoc-in record [:module-owners process-supervision-helper-path] :sh-core)
                 (assoc-in record [:production-helper-associations process-supervision-helper-path
                                   :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations process-supervision-helper-path
                                   :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations process-supervision-helper-path
                                   :test-path] "forged_test.clj")
                 (update record :standalone-test-owners dissoc process-supervision-helper-test)]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "sh-core")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"]
                           "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"]
                           "forged.clj")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"]
                           "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))
    ;; A duplicate source path used to overwrite the first projected entry in
    ;; `associations`, allowing the forged first helper to borrow the valid
    ;; last entry.  Keep this negative as an appended duplicate so the old
    ;; map-overwrite guard would accept it.
    (let [duplicate-helper (assoc (get-in contract ["production_helpers" helper-index])
                                  "id" "process-supervision-duplicate")
          masked-contract (-> contract
                              (update "production_helpers" conj duplicate-helper)
                              (assoc-in ["production_helpers" helper-index "source" "namespace"]
                                        "uniform.forged"))]
      (is (not (production-helper-registration-valid? record masked-contract))))))

(deftest runtime-invocation-helper-has-an-explicit-consumer-and-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (first (keep-indexed #(when (= "runtime-invocation" (get %2 "id")) %1)
                                         (get contract "production_helpers")))]
    (is (production-helper-registration-valid? record contract))
    (is (integer? helper-index))
    (doseq [relative [runtime-stage-path runtime-stage-consumer runtime-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path runtime-stage-path)))]
        (is (= 'uniform.runtime (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc runtime-stage-path)
                 (assoc-in record [:module-owners runtime-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners runtime-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations runtime-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations runtime-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations runtime-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest mir-control-flow-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [mir-stage-path mir-stage-consumer mir-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path mir-stage-path)))]
        (is (= 'uniform.mir (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc mir-stage-path)
                 (assoc-in record [:module-owners mir-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners mir-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations mir-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations mir-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations mir-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" 7 "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" 7 "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" 7 "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" 7 "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest types-products-helper-joins-existing-bootstrap-free-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [types-stage-path types-stage-consumer types-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path types-stage-path)))]
        (is (= 'uniform.types (second (read reader))))))
    (doseq [operation ["types/literal-type" "types/node-type" "types/type-fact"
                      "types/type-environment" "types/constraint-ledger" "types/function-table"]]
      (is (str/includes? (slurp (path types-stage-consumer)) operation)))
    (doseq [bad [(update record :module-owners dissoc types-stage-path)
                 (assoc-in record [:module-owners types-stage-path] :master-coordinator)
                 (assoc-in record [:module-owners types-stage-test] :sh-core)
                 (assoc-in record [:production-helper-associations types-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations types-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations types-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" 6 "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" 6 "test" "registration"] "standalone")
                 (assoc-in contract ["production_helpers" 6 "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" 6 "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest checked-core-runtime-helper-joins-real-source-consumer-and-standalone-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [core-stage-path core-stage-consumer core-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path core-stage-path)))]
        (is (= 'uniform.checked-core (second (read reader))))))
    (doseq [operation ["uniform.checked-core/build-plan-binding!" "uniform.checked-core/execute!"]]
      (is (str/includes? (slurp (path core-stage-consumer)) operation)))
    (doseq [bad [(assoc-in record [:module-owners core-stage-path] :master-coordinator)
                 (assoc-in record [:production-helper-associations core-stage-path :namespace]
                           'uniform.forged)
                 (assoc-in record [:production-helper-associations core-stage-path :consumer-path]
                           "forged.clj")
                 (update record :standalone-test-owners dissoc core-stage-test)]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" 5 "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" 5 "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" 5 "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" 5 "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest macro-runtime-helper-joins-real-stage-consumer-and-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [macro-stage-path macro-stage-consumer macro-native-consumer macro-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path macro-native-consumer)) "(clojure.core/require 'uniform.macro)"))
    (is (str/includes? (slurp (path macro-native-consumer)) "uniform.macro/native-capability-proof"))
    (is (not (str/includes? (slurp (path macro-stage-consumer)) "(clojure.core/require 'uniform.macro)")))
    (let [resources (mapv :resource (edn/read-string (slurp (path "bootstrap/clojure/src/uniform/bootstrap_impl/load_order.edn"))))]
      (is (< -1 (.indexOf ^java.util.List resources "uniform/bootstrap_impl/components/compiler/00028-compiler-c3-syntax-source-artifact.clj")
                (.indexOf ^java.util.List resources "uniform/bootstrap_impl/components/self-hosting-sh03-sh07/00857-sh05-macro-source-relative-path.clj"))))
    (is (str/includes? (slurp (path macro-stage-consumer)) "uniform.macro/build-plan-binding!"))
    (doseq [bad [(assoc-in record [:module-owners macro-stage-path] :master-coordinator)
                 (assoc-in record [:production-helper-associations macro-stage-path :consumer-path] "forged.clj")
                 (update record :standalone-test-owners dissoc macro-stage-test)]]
      (is (not (production-helper-registration-valid? bad contract))))))

(deftest production-helper-joins-real-source-consumer-and-existing-standalone-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (is (.isFile (path macro-helper-path)))
    (is (.isFile (path macro-helper-test)))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path macro-helper-path)))]
        (is (= 'uniform.macro-run-storage (second (read reader)))))
      (with-open [reader (java.io.PushbackReader. (io/reader (path macro-helper-consumer)))]
        (let [consumer (read reader)]
          (is (= 'uniform.macro (second consumer)))
          (is (some #{'[uniform.macro-run-storage :as macro-run-storage]}
                    (rest (last consumer)))))))
    (is (str/includes? (slurp (path macro-helper-consumer)) "(macro-run-storage/exact? runs)"))
    (is (not (.exists (path "bootstrap/clojure/test/uniform/macro_run_storage_test.clj"))))
    (doseq [bad [(assoc-in record [:module-owners macro-helper-path] :master-coordinator)
                 (assoc-in record [:production-helper-associations macro-helper-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations macro-helper-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations macro-helper-path :test-path]
                           "bootstrap/clojure/test/uniform/macro_run_storage_test.clj")
                 (update record :standalone-test-owners dissoc macro-helper-test)
                 (assoc-in record [:production-helper-associations "unreviewed.clj"]
                           (get-in record [:production-helper-associations macro-helper-path]))]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" 0 "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" 0 "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" 0 "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest reader-assembly-helper-joins-the-owned-stage-and-bootstrap-consumer
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [reader-helper-path reader-helper-consumer reader-helper-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path reader-helper-path)))]
        (is (= 'uniform.reader (second (read reader))))))
    (is (str/includes? (slurp (path reader-helper-consumer))
                       "(uniform.reader/read-source-artifact"))
    (doseq [bad [(assoc-in record [:module-owners reader-helper-path] :master-coordinator)
                 (assoc-in record [:production-helper-associations reader-helper-path :namespace]
                           'uniform.forged)
                 (assoc-in record [:production-helper-associations reader-helper-path :consumer-path]
                           "forged.clj")
                 (update record :standalone-test-owners dissoc reader-helper-test)]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" 1 "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" 1 "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" 1 "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest syntax-stage-helper-joins-real-source-consumer-and-standalone-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))]
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [syntax-helper-path syntax-helper-consumer syntax-helper-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path syntax-helper-path)))]
        (is (= 'uniform.syntax (second (read reader))))))
    (is (str/includes? (slurp (path syntax-helper-consumer)) "(uniform.syntax/build"))
    (doseq [bad [(assoc-in record [:module-owners syntax-helper-path] :sh-reader)
                 (update record :standalone-test-owners dissoc syntax-helper-test)
                 (assoc-in record [:production-helper-associations syntax-helper-path :consumer-path]
                           "forged.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" 2 "owner"] "sh-reader")
                 (assoc-in contract ["production_helpers" 2 "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" 2 "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest auxiliary-helper-associations-are-explicit-and-owned
  (let [associations (:auxiliary-test-associations (ownership-record))
        expected {"c2_reader_scalar_spans" [:sh-reader "c2_reader_product_projection/scalar_spans.clj"]
                  "c3_literal_indexes" [:sh-syntax "c3_literal_projection/indexes.clj"]
                  "c3_reader_expansions" [:sh-syntax "c3_reader_expansions.clj"]
                  "c3_reader_lossless_span" [:sh-syntax "c3_literal_projection/spans.clj"]}]
    (is (= (set (map #(str "bootstrap/clojure/test/uniform/" % "_test.clj") (keys expected)))
           (set (keys associations))))
    (doseq [[stem [owner source]] expected
            :let [test-path (str "bootstrap/clojure/test/uniform/" stem "_test.clj")
                  record (get associations test-path)]]
      (is (= #{:owner :source-path :source-namespace} (set (keys record))))
      (is (= owner (:owner record)))
      (is (= (str "bootstrap/clojure/src/uniform/" source) (:source-path record)))
      (is (.isFile (path test-path)))
      (is (.isFile (path (:source-path record))))
      (is (= (:source-namespace record)
             (binding [*read-eval* false]
               (with-open [reader (java.io.PushbackReader. (io/reader (path (:source-path record))))]
                 (second (read reader)))))))))

(deftest coordinator-reservations-and-leaf-conventions-are-explicit
  (let [record (ownership-record)
        coordinator (:coordinator-owned record)
        conventions (:future-path-conventions record)
        reserved-paths
        (concat (:central-routing coordinator)
                (:host-boundary-modules coordinator)
                (:host-boundary-tests coordinator)
                (:legacy-fixture-prefixes coordinator)
                (:integration-surfaces coordinator)
                (:coordination-state coordinator)
                (:coverage-generator-paths coordinator))]
    (testing "all exact coordinator reservations exist"
      (doseq [reserved reserved-paths]
        (is (.exists (path reserved)) reserved)))
    (testing "generated evidence, coverage, and completion state stay central"
      (is (seq (:generated-evidence-prefixes coordinator)))
      (is (seq (:coverage-prefixes coordinator)))
      (is (seq (:completion-state-paths coordinator)))
      (is (every? #(= :master-coordinator (:integration-owner %))
                  (vals (:slice-owners record)))))
    (testing "leaf writers receive only disjoint module, fixture, and test shapes"
      (is (= [:reserved-leaf-module :new-fixture :dedicated-test]
             (:worker-may-create conventions)))
      (is (= "uniform/self_hosting" (:discovery-resource conventions)))
      (is (= 'uniform.self-hosting-test-runner
             (:test-runner conventions)))
      (is (some #{:another-leaf-owner}
                (:worker-must-not-edit conventions))))))

(deftest stage0-compatibility-tests-are-five-exact-owned-paths
  (let [record (ownership-record)
        compatibility (:bootstrap-compatibility-tests record)
        module-owners (:module-owners record)
        stage0-tests (stage0-test-paths)]
    (is (= 5 (count compatibility)))
    (is (= 5 (count (set compatibility))))
    (doseq [test-path compatibility
            :let [source-path (paired-stage0-path test-path)
                  owner (get module-owners test-path)]]
      (is (.isFile (path test-path)) test-path)
      (is (contains? stage0-tests test-path) test-path)
      (is (keyword? owner) test-path)
      (is (= owner (get module-owners source-path)) [test-path source-path]))))

(deftest bootstrap-free-stage0-catalog-is-exact-when-runner-is-available
  (testing "the optional bootstrap-free runner owns exactly the reviewed leaf tests"
    (if-not (io/resource "uniform/bootstrap_free_leaf_test_runner.clj")
      (is true "bootstrap-free runner is not present in this checkout")
      (do
        (require 'uniform.bootstrap-free-leaf-test-runner)
        (let [runner-ns (find-ns 'uniform.bootstrap-free-leaf-test-runner)
              catalog (var-get (ns-resolve runner-ns 'catalog))
              validate! (var-get (ns-resolve runner-ns 'validate-catalog!))
              record (ownership-record)
              stage0-tests (stage0-test-paths)
              expected
              (set/difference
               stage0-tests
               (set (:bootstrap-compatibility-tests record))
               #{"bootstrap/clojure/test/uniform/bootstrap_test.clj"}
               (set (map #(str "bootstrap/clojure/test/uniform/" %)
                         (var-get
                          (ns-resolve runner-ns
                                      'excluded-top-level-test-files)))))]
          (is (= 53 (count catalog)))
          (is (= expected (set (map :test-path catalog))))
          (is (true? (validate!)))
          (is (every? symbol? (map :namespace catalog)))
          (is (= (set (map #(symbol (str "uniform." (str/replace % "_" "-") "-test"))
                           (map #(str/replace % #"^bootstrap/clojure/test/uniform/|_test\.clj$" "")
                                expected)))
                 (set (map :namespace catalog)))))))))

(deftest canonical-sort-regressions-use-the-existing-owned-leaf-module
  ;; Verify ownership, registration and retained test declarations without
  ;; loading or executing a provider namespace.
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        catalog (var-get (ns-resolve 'uniform.bootstrap-free-leaf-test-runner 'catalog))
        relative "bootstrap/clojure/test/uniform/c2_artifact_identity_test.clj"
        entry (some #(when (= relative (:test-path %)) %) catalog)
        source (slurp (path relative))]
    (is (= :sh-reader (get-in record [:module-owners relative])))
    (is (= 'uniform.c2-artifact-identity-test (:namespace entry)))
    (is (= "bootstrap/clojure/src/uniform/c2_artifact_identity.clj" (:source-path entry)))
    (is (= :c2-c3 (:group entry)))
    (is (not (.exists (path "bootstrap/clojure/test/uniform/c2_artifact_identity_sort_decoration_test.clj"))))
    (doseq [name ["decorations-never-change-normalized-carriers-or-full-encoded-preimages"
                  "sort-printer-call-order-and-thrown-object-are-conserved"
                  "full-entry-order-and-stable-ties-survive-canonical-key-collisions"
                  "final-string-printer-failure-precedes-the-injected-hash-callback"]]
      (is (str/includes? source (str "(deftest " name)) name))))

(deftest dedicated-test-routing-does-not-use-the-monolithic-test-file
  (let [deps (edn/read-string (slurp (path "deps.edn")))
        main-options (get-in deps [:aliases :test :main-opts])
        bootstrap-test-source
        (slurp (path "bootstrap/clojure/test/uniform/bootstrap_test.clj"))
        dedicated (runner/dedicated-test-namespaces)]
    (is (= ["-m" "uniform.self-hosting-test-runner"] main-options))
    (is (some #{'uniform.self-hosting.sh01-ownership-test} dedicated))
    (is (= dedicated (vec (sort dedicated))))
    (is (= dedicated (vec (distinct dedicated))))
    (is (= '[uniform.diagnostics-test
             uniform.cli-test
             uniform.bootstrap-test]
           (subvec (runner/test-namespaces) 0 3)))
    (is (not
         (str/includes?
          bootstrap-test-source
          "uniform.self-hosting.sh01-ownership-test")))
    (is (= {:mode :run :namespaces dedicated}
           (select-keys (runner/select-tests ["--dedicated"])
                        [:mode :namespaces])))
    (is (= {:mode :run
            :namespaces ['uniform.self-hosting.sh01-ownership-test]}
           (select-keys
            (runner/select-tests
             ["--namespace"
              "uniform.self-hosting.sh01-ownership-test"])
            [:mode :namespaces])))
    (is (some
         #{'uniform.darwin-publication-test}
         (:namespaces (runner/select-tests ["--list"]))))
    (let [exception
          (try
            (runner/select-tests
             ["--namespace" "uniform.unowned-test"])
            nil
            (catch clojure.lang.ExceptionInfo exception exception))]
      (is (= "SH01-TEST-NAMESPACE" (:id (ex-data exception)))))))

(deftest repeatable-namespace-selection-is-strict-and-deterministic
  (let [selected
        (runner/select-tests
         ["--namespace" "uniform.self-hosting.sh01-ownership-test"
          "--namespace" "uniform.self-hosting.sh01-parallel-test-runner-test"
          "--fail-fast"])]
    (is (= [:run true]
           [(:mode selected) (:fail-fast? selected)]))
    (is (= ['uniform.self-hosting.sh01-ownership-test
            'uniform.self-hosting.sh01-parallel-test-runner-test]
           (:namespaces selected))))
  (doseq [[arguments expected-id]
          [[["--namespace" "uniform.self-hosting.sh01-ownership-test"
             "--namespace" "uniform.self-hosting.sh01-ownership-test"]
            "SH01-TEST-NAMESPACE-DUPLICATE"]
           [["--namespace" "uniform.self-hosting.sh01-does-not-exist"]
            "SH01-TEST-NAMESPACE"]]]
    (let [exception
          (try
            (runner/select-tests arguments)
            nil
            (catch clojure.lang.ExceptionInfo exception exception))]
      (is (= expected-id (:id (ex-data exception)))))))

(deftest run-namespaces-preserves-order-output-and-fail-fast-tail
  (let [events (atom [])
        summary (fn [namespace]
                  (swap! events conj [:run namespace])
                  (binding [test/*test-out* *out*]
                    (println (str "report:" namespace)))
                  {:test 1 :pass 1 :fail 0 :error 0})
        report
        (runner/run-namespaces
         {:namespaces ['uniform.self-hosting.sh01-ownership-test
                       'uniform.self-hosting.sh01-parallel-test-runner-test]
          :fail-fast? true
          :require-fn #(swap! events conj [:require %])
          :run-tests-fn summary})]
    (is (= [[:require 'uniform.self-hosting.sh01-ownership-test]
            [:run 'uniform.self-hosting.sh01-ownership-test]
            [:require 'uniform.self-hosting.sh01-parallel-test-runner-test]
            [:run 'uniform.self-hosting.sh01-parallel-test-runner-test]]
           @events))
    (is (= :passed (:status report)))
    (is (empty? (:skipped-namespaces report)))
    (is (str/includes? (get-in report [:namespace-results 0 :stdout :text])
                       "report:uniform.self-hosting.sh01-ownership-test"))))

(deftest fresh-progress-telemetry-is-bounded-and-path-contained
  (let [relative "target/validation/sh01-fresh-progress-test.edn"
        path (Paths/get relative (make-array String 0))
        outside "/tmp/uniform-fresh-progress-outside.edn"
        link (Paths/get "target/validation/sh01-progress-linkdir"
                        (make-array String 0))
        linked-progress (.resolve link "progress.edn")]
    (try
      (Files/deleteIfExists path)
      (Files/deleteIfExists link)
      (let [emit (#'runner/progress-emitter relative)]
        (is (fn? emit))
        (emit {:event :test-var-start
               :namespace "uniform.bootstrap-test"
               :test-var "uniform.bootstrap-test/p15-s23-whole-language-compiler-artifact-records-current-stage-proof"
               :phase "uniform.bootstrap-test/p15-s23-whole-language-compiler-artifact-records-current-stage-proof"
               :active? true})
        (is (Files/exists path (make-array LinkOption 0)))
        (let [record (edn/read-string (slurp relative))]
          (is (= :uniform/fresh-verification-progress-v1 (:schema record)))
          (is (= :test-var-start (:event record)))
          (is (= 1 (:sequence record)))
          (is (integer? (:timestamp-ms record)))
          (is (true? (:active? record)))))
      (is (nil? (#'runner/progress-emitter outside)))
      (Files/createDirectories (.getParent link)
                               (make-array java.nio.file.attribute.FileAttribute 0))
      (Files/createSymbolicLink link (Paths/get "/tmp" (make-array String 0))
                               (make-array FileAttribute 0))
      (is (nil? (#'runner/progress-emitter (str linked-progress))))
      (finally
        (Files/deleteIfExists path)
        (Files/deleteIfExists link)))))

(deftest fresh-progress-telemetry-identifies-test-var-phase
  (let [events (atom [])
        emit #(swap! events conj %)]
    (#'runner/report-progress-event
     emit
     'uniform.bootstrap-test
     {:type :begin-test-var
      :var #'run-namespaces-preserves-order-output-and-fail-fast-tail})
    (is (= [{:event :test-var-start
             :namespace "uniform.bootstrap-test"
             :test-var "uniform.self-hosting.sh01-ownership-test/run-namespaces-preserves-order-output-and-fail-fast-tail"
             :phase "uniform.self-hosting.sh01-ownership-test/run-namespaces-preserves-order-output-and-fail-fast-tail"
             :active? true}]
           @events))))

(deftest fresh-progress-telemetry-rechecks-parent-before-publication
  (let [directory (Paths/get "target/validation/sh01-progress-race-dir"
                            (make-array String 0))
        progress (.resolve directory "progress.edn")
        outside (Files/createTempDirectory
                 "uniform-fresh-progress-race-outside-"
                 (make-array FileAttribute 0))]
    (try
      (Files/deleteIfExists directory)
      (Files/createDirectories directory
                               (make-array FileAttribute 0))
      (let [emit (#'runner/progress-emitter (str progress))]
        (is (fn? emit))
        ;; Replace the already-validated parent after setup. The per-write
        ;; recheck must disable publication rather than follow the new link.
        (Files/deleteIfExists directory)
        (Files/createSymbolicLink directory outside
                                   (make-array FileAttribute 0))
        (emit {:event :test-var-start
               :namespace "uniform.bootstrap-test"
               :test-var "uniform.bootstrap-test/p15-s23-proof"
               :phase "uniform.bootstrap-test/p15-s23-proof"
               :active? true})
        (is (not (Files/exists (.resolve outside "progress.edn")
                               (make-array LinkOption 0)))))
      (finally
        (Files/deleteIfExists directory)
        (Files/deleteIfExists outside)))))

(deftest run-namespaces-fail-fast-does-not-load-tail-and-reports-error
  (let [events (atom [])
        report
        (runner/run-namespaces
         {:namespaces ['uniform.self-hosting.sh01-ownership-test
                       'uniform.self-hosting.sh01-parallel-test-runner-test]
          :fail-fast? true
          :require-fn #(swap! events conj [:require %])
          :run-tests-fn
          (fn [namespace]
            (swap! events conj [:run namespace])
            (if (= namespace 'uniform.self-hosting.sh01-ownership-test)
              {:test 1 :pass 0 :fail 1 :error 0}
              {:test 1 :pass 1 :fail 0 :error 0}))})]
    (is (= [[:require 'uniform.self-hosting.sh01-ownership-test]
            [:run 'uniform.self-hosting.sh01-ownership-test]]
           @events))
    (is (= :failed (:status report)))
    (is (= 1 (:exit-code report)))
    (is (= ['uniform.self-hosting.sh01-parallel-test-runner-test]
           (:skipped-namespaces report)))
    (is (= :failed (get-in report [:namespace-results 0 :status])))))

(deftest namespace-output-cap-never-emits-a-split-utf8-codepoint
  (let [ascii (apply str (repeat 8191 "a"))
        report
        (runner/run-namespaces
         {:namespaces ['uniform.self-hosting.sh01-ownership-test]
          :require-fn (fn [_] nil)
          :run-tests-fn
          (fn [_]
            (print (str ascii "€"))
            {:test 0 :pass 0 :fail 0 :error 0})})
        output (get-in report [:namespace-results 0 :stdout])]
    (is (= 8191 (:bytes output)))
    (is (= 8194 (:observed-bytes output)))
    (is (not (str/includes? (:text output) "�")))
    (is (= 8191 (count (:text output))))))

(deftest duplicate-dedicated-namespace-mappings-are-rejected
  (let [resource (io/resource "uniform/self_hosting/sh01_ownership_test.clj")
        test-root (.getParentFile (io/file (.toURI resource)))
        directories-var
        (ns-resolve
         'uniform.self-hosting-test-runner
         'file-resource-directories)
        exception
        (with-redefs-fn
          {directories-var (fn [] [test-root test-root])}
          (fn []
            (try
              (runner/dedicated-test-namespaces)
              nil
              (catch clojure.lang.ExceptionInfo exception exception))))]
    (is (= "SH01-TEST-NAMESPACE-COLLISION"
           (:id (ex-data exception))))
    (is (contains?
         (:collisions (ex-data exception))
         'uniform.self-hosting.sh01-ownership-test))))

(deftest optimization-reconstruction-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "optimization-reconstruction")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [optimization-stage-path optimization-stage-consumer optimization-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path optimization-stage-path)))]
        (is (= 'uniform.optimization (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc optimization-stage-path)
                 (assoc-in record [:module-owners optimization-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners optimization-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations optimization-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations optimization-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations optimization-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest llvm-data-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "llvm-data")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [llvm-data-stage-path llvm-data-stage-consumer llvm-data-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path llvm-data-stage-path)))]
        (is (= 'uniform.backend.llvm (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc llvm-data-stage-path)
                 (assoc-in record [:module-owners llvm-data-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners llvm-data-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations llvm-data-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations llvm-data-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations llvm-data-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest c-emission-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "c-emission")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [c-emission-stage-path c-emission-stage-consumer c-emission-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path c-emission-stage-path)))]
        (is (= 'uniform.backend.c (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc c-emission-stage-path)
                 (assoc-in record [:module-owners c-emission-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners c-emission-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations c-emission-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations c-emission-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations c-emission-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest wasm-codec-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "wasm-codec")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [wasm-codec-stage-path wasm-codec-stage-consumer wasm-codec-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path wasm-codec-stage-path)))]
        (is (= 'uniform.backend.wasm (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc wasm-codec-stage-path)
                 (assoc-in record [:module-owners wasm-codec-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners wasm-codec-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations wasm-codec-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations wasm-codec-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations wasm-codec-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest jvm-source-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "jvm-source")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [jvm-source-stage-path jvm-source-stage-consumer jvm-source-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path jvm-source-stage-path)))]
        (is (= 'uniform.backend.jvm (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc jvm-source-stage-path)
                 (assoc-in record [:module-owners jvm-source-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners jvm-source-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations jvm-source-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations jvm-source-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations jvm-source-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest js-source-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "js-source")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [js-source-stage-path js-source-stage-consumer js-source-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path js-source-stage-path)))]
        (is (= 'uniform.backend.js (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc js-source-stage-path)
                 (assoc-in record [:module-owners js-source-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners js-source-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations js-source-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations js-source-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations js-source-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest diagnostic-stage-dependencies-match-the-declared-api-and-real-test-imports
  (let [contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        components (get contract "components")
        by-id (into {} (map (juxt #(get % "id") identity)) components)
        component (get by-id "c15-diagnostics")
        stage-contract ((requiring-resolve 'uniform.c15-diagnostics/c15-engine-contract))
        source-namespaces (set (filter #(str/starts-with? (str %) "uniform.")
                                      (get-in stage-contract [:dependency-direction :requires])))
        test-ns (with-open [reader (java.io.PushbackReader.
                                    (io/reader (path (get-in component ["test" "path"]))))]
                  (edn/read reader))
        test-namespaces (->> (drop 2 test-ns)
                             (filter #(and (seq? %) (= :require (first %))))
                             (mapcat rest) (map first)
                             (filter #(str/starts-with? (str %) "uniform.")) set)
        resolve-dependencies (fn [field]
                               (set (map #(some-> (get-in by-id [% "source" "namespace"]) symbol)
                                         (get component field))))]
    (is (= source-namespaces (resolve-dependencies "direct_source_dependencies")))
    (is (= test-namespaces (resolve-dependencies "direct_test_dependencies")))
    (is (contains? source-namespaces 'uniform.diagnostics))))

(deftest lowering-helper-preserves-the-existing-coordinator-owned-c14-boundary
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "lowering-reconstruction")]
    (is (not (neg? index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [lowering-stage-path lowering-stage-consumer lowering-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path lowering-stage-consumer)) "uniform.lowering/llvm-record"))
    (is (str/includes? (slurp (path lowering-stage-consumer)) "uniform.lowering/assert-llvm-reconstruction!"))
    (doseq [bad [(assoc-in record [:module-owners lowering-stage-path] :sh-effects)
                 (update record :standalone-test-owners dissoc lowering-stage-test)
                 (assoc-in record [:production-helper-associations lowering-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations lowering-stage-path :consumer-path] "forged.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "owner"] "sh-effects")
                 (assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest effects-graph-helper-joins-existing-bootstrap-free-test
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "effects-graph-data")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [effects-stage-path effects-stage-consumer effects-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path effects-stage-path)))]
        (is (= 'uniform.effects (second (read reader))))))
    (doseq [operation ["effects/fact-direct-effects" "effects/effectful-facts" "effects/effect-graph"]]
      (is (str/includes? (slurp (path effects-stage-consumer)) operation)))
    (doseq [bad [(update record :module-owners dissoc effects-stage-path)
                 (assoc-in record [:module-owners effects-stage-path] :master-coordinator)
                 (assoc-in record [:module-owners effects-stage-test] :sh-core)
                 (assoc-in record [:production-helper-associations effects-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations effects-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations effects-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "standalone")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest package-helper-keeps-both-build-consumers-and-the-package-owner
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "package-selection")]
    (is (not (neg? index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [package-stage-path package-stage-consumer package-policy-consumer package-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path package-stage-consumer)) "package/select-exact #'policy/decide"))
    (is (str/includes? (slurp (path package-policy-consumer)) "package/decide-policy request"))
    (doseq [bad [(assoc-in record [:module-owners package-stage-path] :sh-core)
                 (assoc-in record [:production-helper-associations package-stage-path :test-path] "forged_test.clj")
                 (update record :standalone-test-owners dissoc package-stage-test)
                 (assoc-in record [:production-helper-associations package-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations package-stage-path :consumer-path] "forged.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "owner"] "sh-core")
                 (assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest ownership-data-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "ownership-data")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [ownership-stage-path ownership-stage-consumer ownership-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path ownership-stage-path)))]
        (is (= 'uniform.ownership (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc ownership-stage-path)
                 (assoc-in record [:module-owners ownership-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners ownership-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations ownership-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations ownership-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations ownership-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest standard-library-helper-preserves-the-source-owner-and-adjacent-facet
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "standard-library-kernel")]
    (is (not (neg? index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [standard-library-stage-path standard-library-stage-consumer standard-library-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path standard-library-stage-consumer)) "uniform.standard-library/record-call!"))
    (is (str/includes? (slurp (path standard-library-stage-consumer)) "(defn record-facet-call!"))
    (doseq [bad [(assoc-in record [:module-owners standard-library-stage-path] :sh-core)
                 (update record :standalone-test-owners dissoc standard-library-stage-test)
                 (assoc-in record [:production-helper-associations standard-library-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations standard-library-stage-path :consumer-path] "forged.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "owner"] "sh-core")
                 (assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest tooling-helper-keeps-static-evidence-and-native-coverage-boundaries
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "tooling-evidence")]
    (is (not (neg? index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [tooling-stage-path tooling-stage-consumer tooling-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path tooling-stage-consumer)) "uniform.tooling/coverage-record"))
    (is (= :native-coverage-data-and-static-source-evidence
           (:contract-boundary (:uniform/namespace-contract
             (meta (requiring-resolve 'uniform.tooling/coverage-record))))))
    (doseq [bad [(assoc-in record [:module-owners tooling-stage-path] :sh-core)
                 (update record :standalone-test-owners dissoc tooling-stage-test)
                 (assoc-in record [:production-helper-associations tooling-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations tooling-stage-path :consumer-path] "forged.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "owner"] "sh-core")
                 (assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest bootstrap-module-literals-helper-has-an-explicit-boundary
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "bootstrap-module-literals")]
    (is (not (neg? index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [bootstrap-literals-stage-path bootstrap-literals-stage-consumer bootstrap-literals-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path bootstrap-literals-stage-consumer)) "uniform.bootstrap.module-literals/materialize!"))
    (is (= :temporary-seed-module-literal-data
           (:contract-boundary (:uniform/namespace-contract
             (meta (requiring-resolve 'uniform.bootstrap.module-literals/materialize!))))))
    (doseq [bad [(assoc-in record [:module-owners bootstrap-literals-stage-path] :sh-core)
                 (update record :standalone-test-owners dissoc bootstrap-literals-stage-test)
                 (assoc-in record [:production-helper-associations bootstrap-literals-stage-path :namespace] 'uniform.forged)]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest build-metadata-helper-has-an-explicit-boundary
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "build-metadata-validation")]
    (is (not (neg? index)))
    (let [ids (mapv #(get % "id") (get contract "production_helpers"))]
      (is (= (count ids) (count (distinct ids)))))
    (is (= "uniform.build" (get-in contract ["production_helpers" index "source" "namespace"])))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [build-validation-stage-path build-validation-stage-consumer build-validation-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path build-validation-stage-consumer)) "uniform.build/check-graph-effects!"))
    (is (= :stage0-build-metadata-checks
           (:contract-boundary (:uniform/namespace-contract
             (meta (requiring-resolve 'uniform.build/check-graph-effects!))))))
    (doseq [bad [(assoc-in record [:module-owners build-validation-stage-path] :sh-core)
                 (update record :standalone-test-owners dissoc build-validation-stage-test)
                 (assoc-in record [:production-helper-associations build-validation-stage-path :namespace] 'uniform.forged)]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "id"] "bootstrap-module-literals")
                 (assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest release-jar-inventory-helper-has-an-explicit-boundary
  (require 'uniform.bootstrap-free-leaf-test-runner)
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "release-jar-inventory")]
    (is (not (neg? index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [release-inventory-stage-path release-inventory-stage-consumer release-inventory-stage-test]]
      (is (.isFile (path relative))))
    (is (str/includes? (slurp (path release-inventory-stage-consumer)) "uniform.release/jar-inventory-report"))
    (is (= :native-jar-inventory-reports
           (:contract-boundary (:uniform/namespace-contract
             (meta (requiring-resolve 'uniform.release/jar-inventory-report))))))
    (doseq [bad [(assoc-in record [:module-owners release-inventory-stage-path] :sh-core)
                 (update record :standalone-test-owners dissoc release-inventory-stage-test)
                 (assoc-in record [:production-helper-associations release-inventory-stage-path :namespace] 'uniform.forged)]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" index "consumer" "path"] "forged.clj")
                 (assoc-in contract ["production_helpers" index "test" "registration"] "bootstrap-free")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest safety-records-helper-has-a-real-consumer-and-standalone-test
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        helper-index (.indexOf (mapv #(get % "id") (get contract "production_helpers")) "safety-records")]
    (is (not (neg? helper-index)))
    (is (production-helper-registration-valid? record contract))
    (doseq [relative [safety-stage-path safety-stage-consumer safety-stage-test]]
      (is (.isFile (path relative))))
    (binding [*read-eval* false]
      (with-open [reader (java.io.PushbackReader. (io/reader (path safety-stage-path)))]
        (is (= 'uniform.safety (second (read reader))))))
    (doseq [bad [(update record :module-owners dissoc safety-stage-path)
                 (assoc-in record [:module-owners safety-stage-path] :master-coordinator)
                 (assoc-in record [:standalone-test-owners safety-stage-test :owner] :sh-core)
                 (assoc-in record [:production-helper-associations safety-stage-path :namespace] 'uniform.forged)
                 (assoc-in record [:production-helper-associations safety-stage-path :consumer-path] "forged.clj")
                 (assoc-in record [:production-helper-associations safety-stage-path :test-path] "forged_test.clj")]]
      (is (not (production-helper-registration-valid? bad contract))))
    (doseq [bad [(assoc-in contract ["production_helpers" helper-index "owner"] "master-coordinator")
                 (assoc-in contract ["production_helpers" helper-index "test" "registration"] "bootstrap-free")
                 (assoc-in contract ["production_helpers" helper-index "source" "namespace"] "uniform.forged")
                 (assoc-in contract ["production_helpers" helper-index "consumer" "path"] "forged.clj")]]
      (is (not (production-helper-registration-valid? record bad))))))

(deftest specialized-native-backend-helpers-retain-explicit-slice-ownership
  (let [record (ownership-record)
        contract ((requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/read-strict-component-contract))
        ids (mapv #(get % "id") (get contract "production_helpers"))]
    (doseq [[id owner] [["mlir-diagnostic-data" :sh-target-mlir]
                        ["gpu-diagnostic-data" :sh-target-gpu]
                        ["hdl-diagnostic-data" :sh-target-hdl]
                        ["workflow-diagnostic-data" :sh-target-workflow]
                        ["query-diagnostic-data" :sh-target-query]
                        ["mobile-diagnostic-data" :sh-target-mobile]]]
      (let [index (.indexOf ids id)
            helper (get-in contract ["production_helpers" index])
            source-path (get-in helper ["source" "path"])
            test-path (get-in helper ["test" "path"])
            foreign-owner :sh-target-unregistered
            changed-record (-> record
                               (assoc-in [:production-helper-associations source-path :owner] foreign-owner)
                               (assoc-in [:module-owners source-path] foreign-owner)
                               (assoc-in [:standalone-test-owners test-path :owner] foreign-owner))
            changed-contract (-> contract
                                 (assoc-in ["production_helpers" index "owner"] "sh-target-unregistered")
                                 (assoc-in ["production_helpers" index "consumer" "owner"] "sh-target-unregistered"))]
        (is (not (neg? index)))
        (is (= owner (get-in record [:production-helper-associations source-path :owner])))
        (is (= "SH-18" (get-in record [:production-helper-associations source-path :slice])))
        (is (production-helper-registration-valid? record contract))
        (is (not (production-helper-registration-valid?
                  (assoc-in record [:production-helper-associations source-path :slice] "SH-00") contract)))
        (is (not (production-helper-registration-valid? changed-record changed-contract)))))))
