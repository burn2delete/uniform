(ns ci.run-test
  (:require [clojure.java.io :as io]
            [clojure.edn :as edn]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :as test :refer [deftest is run-tests]]
            [ci.maven-dependencies :as maven]
            [ci.public-diagnostic-report :as diagnostic-report]
            [ci.public-release-subset :as public]))

(binding [*command-line-args* nil] (load-file "tools/ci/run.clj"))
(require '[ci.run :as ci])
(binding [*command-line-args* nil] (load-file "tools/ci/lint.clj"))
(require '[ci.lint :as lint])
(require '[ci.lint-context :as context])
(binding [*command-line-args* nil] (load-file "tools/ci/lint_context_test.clj"))
(load-file "bootstrap/clojure/test/uniform/development_test_runner.clj")

(def ^:private exact-selector "--exact")

(defn- fully-qualified-test-name?
  [value]
  (and (string? value)
       (= 2 (count (str/split value #"/" -1)))
       (let [[namespace-name var-name] (str/split value #"/" -1)]
         (and (re-matches #"[A-Za-z_][A-Za-z0-9_.-]*" namespace-name)
              (re-matches #"[A-Za-z_*!?+<>=.$%-][A-Za-z0-9_*!?+<>=.$%-]*" var-name)))))

(defn- exact-selection-error
  [message data]
  (throw (ex-info message (assoc data :selector exact-selector))))

(defn- parse-exact-selection
  "Validate the complete command line before resolving or running a test."
  [args]
  (let [args (vec args)]
    (when-not (= exact-selector (first args))
      (exact-selection-error "Exact CI selection must start with --exact" {:args args}))
    (let [names (subvec args 1)]
      (when (empty? names)
        (exact-selection-error "--exact needs one or more fully qualified test Vars"
                               {:args args}))
      (when-not (every? fully-qualified-test-name? names)
        (exact-selection-error "--exact accepts only fully qualified test Vars"
                               {:args args :invalid (remove fully-qualified-test-name? names)}))
      (when-not (= (count names) (count (distinct names)))
        (exact-selection-error "--exact does not accept duplicate test Vars" {:args args}))
      names)))

(defn- resolve-loaded-test-vars
  "Resolve only Vars in namespaces already loaded by this script."
  [names]
  (mapv (fn [qualified-name]
          (let [[namespace-name var-name] (str/split qualified-name #"/" -1)
                namespace-symbol (symbol namespace-name)
                var-symbol (symbol var-name)
                namespace-object (find-ns namespace-symbol)
                value (when namespace-object (get (ns-interns namespace-object) var-symbol))]
            (when-not namespace-object
              (exact-selection-error "--exact names an unloaded namespace"
                                     {:name qualified-name :namespace namespace-name}))
            (when-not (and (var? value) (fn? (:test (meta value))))
              (exact-selection-error "--exact names a missing or non-test Var"
                                     {:name qualified-name :namespace namespace-name}))
            value))
        names))

(defn- run-selected-tests!
  "Run selected Vars with the same namespace fixture and report boundaries as run-tests."
  [vars]
  (binding [test/*report-counters* (ref test/*initial-report-counters*)]
    (doseq [[namespace-object namespace-vars]
            (sort-by (comp str key)
                     (reduce (fn [groups value]
                               (update groups (-> value meta :ns) (fnil conj []) value))
                             {}
                             vars))]
      (test/do-report {:type :begin-test-ns :ns namespace-object})
      (test/test-vars namespace-vars)
      (test/do-report {:type :end-test-ns :ns namespace-object}))
    (let [summary @test/*report-counters*]
      (test/do-report (assoc summary :type :summary))
      summary)))

(defn- run-exact-selection!
  [args]
  (let [vars (try
               (resolve-loaded-test-vars (parse-exact-selection args))
               (catch clojure.lang.ExceptionInfo error
                 (binding [*out* *err*]
                   (println (str "Exact CI selection rejected: " (.getMessage error))))
                 nil))]
    (if vars
      (run-selected-tests! vars)
      {:test 0 :pass 0 :fail 1 :error 0})))

(defn- run-command!
  [args]
  (if (seq args)
    (run-exact-selection! args)
    (run-tests 'ci.run-test 'ci.lint-context-test)))

(defn fixture-tool!
  ([directory argv input allowed-exits]
   (fixture-tool! directory argv input allowed-exits directory))
  ([directory argv input allowed-exits log-directory]
   (let [log (if log-directory
               (java.io.File/createTempFile "tool-" ".log" log-directory)
               (java.io.File/createTempFile "tool-" ".log"))
         process (.start (doto (ProcessBuilder. ^java.util.List argv)
                           (.directory directory) (.redirectErrorStream true) (.redirectOutput log)))]
     (try
       (with-open [stdin (.getOutputStream process)]
         (.write stdin (.getBytes input java.nio.charset.StandardCharsets/UTF_8)))
       (when-not (.waitFor process 10 java.util.concurrent.TimeUnit/SECONDS)
         (throw (ex-info "Fixture tool timed out" {:argv argv})))
       (when-not (contains? allowed-exits (.exitValue process))
         (throw (ex-info "Fixture tool failed" {:argv argv :log (slurp log)})))
       (slurp log)
       (finally
         (when (.isAlive process) (.destroyForcibly process))
         (.waitFor process 5 java.util.concurrent.TimeUnit/SECONDS))))))

(defn git-fixture! [directory args]
  (fixture-tool! directory (into ["git"] args) "" #{0} nil))

(defn initialize-git-fixture! [directory]
  (git-fixture! directory ["init" "-q"])
  (git-fixture! directory ["config" "user.email" "ci-fixture@example.invalid"])
  (git-fixture! directory ["config" "user.name" "CI fixture"]))

(defn write-fixture-file! [directory path content]
  (let [file (io/file directory path)]
    (when-let [parent (.getParentFile file)] (.mkdirs parent))
    (spit file content)))

(defn commit-fixture! [directory message]
  (git-fixture! directory ["add" "-A"])
  (git-fixture! directory ["commit" "-q" "-m" message])
  (str/trim (git-fixture! directory ["rev-parse" "HEAD"])))

(defn delete-fixture-tree! [directory]
  (doseq [file (reverse (file-seq directory))]
    (io/delete-file file true)))

(defn assert-git-selection! [initial-files change expected?]
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-selection-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (initialize-git-fixture! directory)
      (doseq [[path content] initial-files]
        (write-fixture-file! directory path content))
      (let [base (commit-fixture! directory "base")]
        (change directory)
        (let [head (commit-fixture! directory "change")
              raw (git-fixture! directory ["diff" "--raw" "--no-renames" "-z" base head])
              changes (ci/parse-raw-diff raw)]
          (is (= expected? (ci/docs-only-change? "pull_request" base changes))
              (pr-str changes))
          changes))
      (finally (delete-fixture-tree! directory)))))

(defn lint-fixture! [directory before after]
  (spit (io/file directory "before.clj") before)
  (spit (io/file directory "after.clj") after)
  (let [findings (fn [source]
                   (:findings (edn/read-string
                               (fixture-tool! directory
                                              ["clj-kondo" "--repro" "--cache" "false" "--config"
                                               "{:output {:format :edn}}" "--lint" "-" "--filename" "sample.clj"]
                                              source #{0 2 3}))))
        changes (lint/hunks (fixture-tool! directory
                                           ["git" "diff" "--no-index" "--no-ext-diff" "--no-textconv"
                                            "--text" "--unified=0" "--" "before.clj" "after.clj"] "" #{0 1}))]
    (lint/classify (findings before) (findings after)
                   {"sample.clj" {:before (str/split-lines before) :after (str/split-lines after)
                                  :changes changes}})))

(deftest actual-linter-and-git-diff-preserve-introduced-diagnostics
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-lint-" (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (doseq [[before after baseline blocking]
              [["(ns sample)\n(let [unused 1] :ok)\n" "(ns sample)\n\n(let [unused 1] :ok)\n" 1 0]
               ["(ns sample)\n(identity 1)\n" "(ns sample)\n(let [unused 1] :ok)\n" 0 1]
               ["(ns sample)\n(let [unused 1] :old)\n" "(ns sample)\n(let [unused 1] :new)\n" 0 1]
               ["(ns sample)\n(let [unused 1] :ok)\n" "(ns sample)\n(let [unused 1] :ok)\n(let [unused 1] :ok)\n" 1 1]
               ["(ns sample)\n(defn- helper [] 1)\n(helper)\n" "(ns sample)\n(defn- helper [] 1)\n" 0 1]
               ["(ns sample)\n" "(ns sample)\n(missing)\n" 0 1]
               ["(ns sample)\n(missing)\n" "(ns sample)\n\n(missing)\n" 0 1]]]
        (let [result (lint-fixture! directory before after)]
          (is (= baseline (count (:baseline-warnings result))) (pr-str result))
          (is (= blocking (count (:blocking result))) (pr-str result))))
      (finally (doseq [file (reverse (file-seq directory))] (io/delete-file file))))))

(deftest moved-definitions-inherit-only-unique-unchanged-warnings
  (let [base-text (str "(ns sample)\n"
                       "(defn- stable [] :ok)\n"
                       "(defn- moved []\n"
                       "  (let [unused 1]\n"
                       "    :ok))\n")
        current-text (str "(ns sample)\n"
                          "(defn- moved []\n"
                          "  (let [unused 1]\n"
                          "    :ok))\n"
                          "(defn- stable [] :ok)\n")
        baseline-warning {:filename "sample.clj" :row 4 :end-row 4
                          :col 9 :end-col 15 :level :warning
                          :type :unused-binding :message "unused binding unused"}
        current-warning (assoc baseline-warning :row 3 :end-row 3)
        sources (fn [before after]
                  {"sample.clj"
                   {:changes [{:old-start 2 :old-count 4
                               :new-start 2 :new-count 3}]
                    :before (str/split-lines before)
                    :after (str/split-lines after)}})
        classify (fn [before after current]
                   (lint/classify [baseline-warning] [current]
                                  (sources before after)))]
    (let [result (classify base-text current-text current-warning)]
      (is (= [current-warning] (:baseline-warnings result)))
      (is (empty? (:blocking result))))
    (let [renamed-base (str/replace base-text "(ns sample)" "(ns sample.old)")
          renamed-current (str/replace current-text "(ns sample)" "(ns sample.new)")
          result (classify renamed-base renamed-current current-warning)]
      (is (empty? (:baseline-warnings result)))
      (is (= [current-warning] (:blocking result))))
    (let [control-base (str "(ns sample)\n"
                            "(set! *warn-on-reflection* true)\n"
                            (subs base-text (count "(ns sample)\n")))
          control-current (str "(ns sample)\n"
                               "(set! *warn-on-reflection* false)\n"
                               (subs current-text (count "(ns sample)\n")))
          control-baseline-warning (assoc baseline-warning :row 5 :end-row 5)
          control-current-warning (assoc current-warning :row 4 :end-row 4)
          result (lint/classify [control-baseline-warning] [control-current-warning]
                                {"sample.clj"
                                 {:changes [{:old-start 2 :old-count 5
                                             :new-start 2 :new-count 4}]
                                  :before (str/split-lines control-base)
                                  :after (str/split-lines control-current)}})]
      (is (empty? (:baseline-warnings result)))
      (is (= [control-current-warning] (:blocking result))))
    (let [crossing-base (str "(ns sample)\n"
                             "(set! *warn-on-reflection* true)\n"
                             "(in-ns 'sample)\n"
                             "(defn- stable [] :ok)\n"
                             "(defn- moved []\n"
                             "  (let [unused 1]\n"
                             "    :ok))\n")
          crossing-current (str "(ns sample)\n"
                                "(defn- moved []\n"
                                "  (let [unused 1]\n"
                                "    :ok))\n"
                                "(set! *warn-on-reflection* true)\n"
                                "(in-ns 'sample)\n"
                                "(defn- stable [] :ok)\n")
          crossing-baseline-warning (assoc baseline-warning :row 6 :end-row 6)
          crossing-current-warning (assoc current-warning :row 3 :end-row 3)
          result (lint/classify [crossing-baseline-warning] [crossing-current-warning]
                                {"sample.clj"
                                 {:changes [{:old-start 2 :old-count 6
                                             :new-start 2 :new-count 6}]
                                  :before (str/split-lines crossing-base)
                                  :after (str/split-lines crossing-current)}})]
      (is (empty? (:baseline-warnings result)))
      (is (= [crossing-current-warning] (:blocking result))))
    (let [changed-body (str/replace current-text "    :ok))" "    :changed))")
          result (classify base-text changed-body current-warning)]
      (is (empty? (:baseline-warnings result)))
      (is (= [current-warning] (:blocking result))))
    (let [duplicate-baseline (str base-text
                                  "(defn- moved []\n"
                                  "  (let [unused 1]\n"
                                  "    :ok))\n")
          result (classify duplicate-baseline current-text current-warning)]
      (is (empty? (:baseline-warnings result)))
      (is (= [current-warning] (:blocking result))))
    (let [duplicate-current (str current-text
                                 "(defn- moved []\n"
                                 "  (let [unused 1]\n"
                                 "    :ok))\n")
          result (classify base-text duplicate-current current-warning)]
      (is (empty? (:baseline-warnings result)))
      (is (= [current-warning] (:blocking result))))
    (let [error (assoc current-warning :level :error)
          result (classify base-text current-text error)]
      (is (empty? (:baseline-warnings result)))
      (is (= [error] (:blocking result))))
    (let [moved-to-new-file (assoc current-warning :filename "new.clj")
          result (lint/classify [baseline-warning] [moved-to-new-file]
                                {"new.clj" {:changes []
                                            :before nil
                                            :after (str/split-lines current-text)}})]
      (is (empty? (:baseline-warnings result)))
      (is (= [moved-to-new-file] (:blocking result))))
    (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                              "uniform-ci-moved-definition-"
                              (make-array java.nio.file.attribute.FileAttribute 0)))]
      (try
        (let [result (lint-fixture! directory base-text current-text)]
          (is (= 3 (count (:baseline-warnings result))) (pr-str result))
          (is (empty? (:blocking result)) (pr-str result)))
        (finally
          (doseq [file (reverse (file-seq directory))]
            (io/delete-file file true)))))))

(deftest definition-source-reader-is-non-evaluating
  (binding [*data-readers* {'ci/side-effect (fn [_]
                                              (throw (Exception. "reader executed")))}]
    (is (empty? (lint/source-definitions
                 (str/split-lines "(defn tagged [] #ci/side-effect 1)\n")))))
  (is (empty? (lint/source-definitions
               (str/split-lines "#=(do (def executed true) nil)\n")))))

(deftest source-mapping-loads-only-current-warnings
  (let [warning {:filename "small.clj" :row 1 :col 1 :end-row 1 :end-col 2
                 :level :warning :type :unused-binding :message "unused binding x"}
        error (assoc warning :filename "large.edn" :level :error)
        info (assoc warning :filename "large.edn" :level :info)
        sources {"small.clj" {:changes [] :before ["same"] :after ["same"]}
                 "large.edn" {:changes [] :before ["huge"] :after ["huge"]}}
        calls (atom 0)]
    ;; A large source with no warning is not selected for source loading; an
    ;; error is still a blocking finding and an info is still non-blocking.
    (is (= [] (lint/source-paths-for-warnings ["large.edn"] nil false [error info])))
    (is (= ["small.clj"]
           (lint/source-paths-for-warnings ["large.edn" "small.clj"] nil false
                                           [error warning info])))
    (with-redefs [lint/source-definitions (fn [_]
                                            (swap! calls inc)
                                            [])]
      (let [result (lint/classify [error] [error info] sources)]
        (is (= [error] (:blocking result)))
        (is (zero? @calls)))
      (let [result (lint/classify [warning] [warning] sources)]
        (is (= [warning] (:baseline-warnings result)))
        (is (empty? (:blocking result)))
        (is (= 2 @calls))))))

(deftest baseline-matching-and-output-validation-fail-closed
  (let [finding {:filename "sample.clj" :row 1 :col 2 :end-row 1 :end-col 3
                 :level :warning :type :unused-binding :message "unused binding x"}
        sources {"sample.clj" {:changes [] :before ["same"] :after ["same"]}}
        error (assoc finding :level :error)
        duplicate (lint/classify [finding] [finding finding] sources)
        directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-lint-output-" (make-array java.nio.file.attribute.FileAttribute 0)))
        log (io/file directory "observation.log")
        receipt (io/file directory "observation.edn")
        result {:findings [finding] :summary {:error 0 :warning 1}}]
    (try
      (is (= 1 (count (:baseline-warnings duplicate))))
      (is (= 1 (count (:blocking duplicate))))
      (is (= [finding] (:blocking (lint/classify [finding] [finding] {}))))
      (is (= [error] (:blocking (lint/classify [error] [error] sources))))
      (doseq [unknown [(dissoc finding :col) (dissoc finding :end-col) (dissoc finding :end-row)
                       (assoc finding :row 0) (assoc finding :end-row 0)
                       (assoc finding :end-row 2) (assoc finding :end-col 1)
                       (assoc finding :col 100 :end-col 101)]]
        (is (= [unknown] (:blocking (lint/classify [unknown] [unknown] sources)))))
      (spit log (pr-str result))
      (spit receipt (pr-str {:exit-code 2}))
      (is (= [finding] (lint/findings! log #{"sample.clj"} identity)))
      (doseq [[bad-result bad-exit]
              [[result 0]
               [(assoc-in result [:summary :error] 1) 2]
               [(assoc-in result [:findings 0 :filename] "unexpected.clj") 2]
               [(assoc-in result [:findings 0 :level] :unknown) 0]
               [{:findings []} 0]]]
        (spit log (pr-str bad-result))
        (spit receipt (pr-str {:exit-code bad-exit}))
        (is (thrown? clojure.lang.ExceptionInfo (lint/findings! log #{"sample.clj"} identity))))
      (spit log (str (pr-str result) "\n{:unexpected :trailing}"))
      (spit receipt (pr-str {:exit-code 2}))
      (is (thrown? clojure.lang.ExceptionInfo (lint/findings! log #{"sample.clj"} identity)))
      (spit log (pr-str result))
      (spit receipt "{:exit-code 2}\n:trailing")
      (is (thrown? clojure.lang.ExceptionInfo (lint/findings! log #{"sample.clj"} identity)))
      (finally (doseq [file (reverse (file-seq directory))] (io/delete-file file))))))

(defn alive? [pid]
  (let [handle (java.lang.ProcessHandle/of pid)]
    (and (.isPresent handle) (.isAlive (.get handle)))))

(deftest ci-sources-pass-the-actual-clojure-reader
  (binding [*read-eval* false]
    (is (thrown? RuntimeException (read-string "#=(+ 1 1)")))
    (is (thrown? IllegalArgumentException (read-string "^String \".\"")))
    (doseq [file (file-seq (io/file "tools/ci"))
            :when (and (.isFile file)
                       (.endsWith (.getName file) ".clj"))]
      (with-open [reader (java.io.PushbackReader. (io/reader file))]
        (let [eof (Object.)]
          (is (pos? (loop [forms 0]
                      (if (identical? eof (read {:eof eof} reader))
                        forms
                        (recur (inc forms)))))
              (str file)))))))

(deftest changed-path-base-is-consistent
  (doseq [base [nil "" "main;echo bad" (apply str (repeat 40 "0"))]]
    (is (= "HEAD^" (ci/base-ref base))))
  (let [sha (apply str (repeat 40 "a"))]
    (is (= sha (ci/base-ref sha)))))

(deftest documentation-only-selection-is-conservative
  (let [base (apply str (repeat 40 "a"))]
    (let [regular-doc (fn [path]
                        {:old-mode "100644" :new-mode "100644" :status "M" :path path})]
      (is (ci/docs-only-change? "pull_request" base
                                (mapv regular-doc ["README.md" "docs/ci.md"])))
      (doseq [paths [["language/runtime/src/uniform/runtime.uform"]
                     [".github/workflows/ci.yml"]
                     [".github/README.md"]
                     ["tools/ci/README.md"]
                     ["bin/README.md"]
                     ["contracts/policy.md"]
                     ["specs/compiler.md"]
                     ["docs/phase-00-foundation-and-thesis/001-d0-uniform-vision-and-design-thesis.md"]
                     ["docs/acceptance-dependencies.md"]
                     ["docs/artifacts/phase-06/reports/current-reader-decode-source-identity.md"]
                     ["README.md" "docs/guide.md"]
                     ["notes.txt"]
                     ["README.md; echo unexpected"]
                     []]]
        (is (not (ci/docs-only-change? "pull_request" base (mapv regular-doc paths)))
            (pr-str paths))))
    (is (not (ci/docs-only-change? "pull_request" nil
                                   [{:old-mode "100644" :new-mode "100644"
                                     :status "M" :path "README.md"}])))
    (is (not (ci/docs-only-change? "push" base
                                   [{:old-mode "100644" :new-mode "100644"
                                     :status "M" :path "README.md"}])))
    (doseq [mode ["bootstrap" "macro" "resolution"
                  "resolution-pipeline" "resolution-unmetered"
                  "resolution-invocation-selection" "checked-core-runtime"]]
      (is (ci/skip-for-docs-only? mode {:kind :docs-only}) mode))
    (is (not (ci/skip-for-docs-only? "static" {:kind :docs-only})))
    (is (not (ci/skip-for-docs-only? "contracts" {:kind :docs-only})))
    (is (not (ci/skip-for-docs-only? "leaves-portable" {:kind :docs-only})))
    (is (not (ci/skip-for-docs-only? "macro" {:kind :full})))
    (is (= [["whitespace" 30 ["git" "diff" "--check" base "HEAD"]]]
           (ci/docs-only-static-commands {:base base :kind :docs-only})))))

(deftest shared-selection-preserves-full-and-docs-contract-modes
  (let [full {:kind :full :reason :non-pull-request :paths []}
        docs-only {:kind :docs-only :reason :known-documentation-only
                   :paths ["README.md"]}
        selected {:kind :selected :reason :affected-stage
                  :modes #{"static" "contracts" "resolution"}}]
    (is (= ["static=true"
            "contracts=true"
            "bootstrap=true"
            "macro=true"
            "resolution=true"
            "checked-core-runtime=true"
            "leaves-portable=true"
            "leaves-darwin=true"
            "darwin-unsupported=true"
            "static-tools-required=true"
            "checked-js-owner-required=true"
            "stage2-module-tests-required=false"
            "selection-valid=true"]
           (ci/selection-output-lines full)))
    (is (= ["static=true"
            "contracts=true"
            "bootstrap=false"
            "macro=false"
            "resolution=false"
            "checked-core-runtime=false"
            "leaves-portable=false"
            "leaves-darwin=false"
            "darwin-unsupported=false"
            "static-tools-required=false"
            "checked-js-owner-required=false"
            "stage2-module-tests-required=false"
            "selection-valid=true"]
           (ci/selection-output-lines docs-only)))
    (is (= "true" (last (str/split (nth (ci/selection-output-lines selected) 4) #"="))))
    (is (= "true" (last (str/split (last (ci/selection-output-lines selected)) #"="))))))

(def ^:private isolated-workflow-tool-manifests
  {"read-workflow" "tools/ci/workflow_yaml_tool_deps.edn"
   "evaluate-workflow-fields" "tools/ci/workflow_expression_tool_deps.edn"})

(defn- isolated-workflow-tool-command [id form]
  (let [manifest (get isolated-workflow-tool-manifests id)]
    (when-not manifest
      (throw (ex-info "Unknown isolated workflow tool" {:id id})))
    (let [dependencies (maven/isolated-tool-basis manifest)]
      ["clojure" "-J-Xmx128m" "-Srepro" "-Sdeps" (pr-str dependencies)
       "-M" "-e" (pr-str form)])))

(defn- isolated-workflow-tool! [id operation input]
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-workflow-test-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        input-path (str (io/file directory "input.edn"))
        result-path (str (io/file directory "result.edn"))
        form `(do (require 'clojure.edn 'clojure.walk 'clojure.string)
                  (spit ~result-path
                        (pr-str (~operation (clojure.edn/read-string (slurp ~input-path))))))]
    (try
      (let [argv (isolated-workflow-tool-command id form)]
        (spit input-path (pr-str input))
        (let [receipt (with-redefs [ci/output (.getPath directory)]
                        (ci/execute! id 20 argv))]
          (when-not (= :passed (:status receipt))
            (throw (ex-info "Workflow test subprocess failed" receipt)))
          (edn/read-string (slurp result-path))))
      (finally (delete-fixture-tree! directory)))))

(def ^:private read-workflow-yaml
  '(fn [path]
     (let [loader (org.snakeyaml.engine.v2.api.Load.
                   (.build (org.snakeyaml.engine.v2.api.LoadSettings/builder)))]
       (clojure.walk/prewalk
        #(cond (instance? java.util.Map %) (into {} %)
               (instance? java.util.List %) (vec %)
               :else %)
        (.loadFromString loader (slurp path))))))

(def ^:private ci-workflow
  (delay
    (isolated-workflow-tool!
     "read-workflow" read-workflow-yaml ".github/workflows/ci.yml")))

(def ^:private clojure-toolchain-action
  (delay
    (isolated-workflow-tool!
     "read-workflow" read-workflow-yaml ".github/actions/clojure/action.yml")))

(defn- evaluate-workflow-fields! [fields]
  ;; JEXL parses and evaluates the scalar expressions used by this workflow.
  ;; Supply Actions' status context, string semantics and hyphenated map keys.
  (isolated-workflow-tool!
   "evaluate-workflow-fields"
   '(fn [fields]
      (let [arithmetic (proxy [org.apache.commons.jexl3.JexlArithmetic] [false]
                         (equals [left right]
                           (cond (and (string? left) (string? right))
                                 (.equalsIgnoreCase ^String left ^String right)
                                 (or (and (nil? left) (= "" right))
                                     (and (= "" left) (nil? right))) true
                                 :else (proxy-super equals left right)))
                         (toBoolean
                           ([value]
                            (if (string? value) (not (empty? value)) (proxy-super toBoolean value)))
                           ([strict value]
                            (if (string? value) (not (empty? value)) (proxy-super toBoolean strict value)))))
            engine (.. (org.apache.commons.jexl3.JexlBuilder.)
                       (features (.arrayReferenceExpr (org.apache.commons.jexl3.JexlFeatures/createNone) true))
                       (arithmetic arithmetic) (booleanLogical false) (strict false) create)
            interpolation #"(?s)\$\{\{\s*(.*?)\s*\}\}"
            tokens #"('(?:[^']|'')*')|(?i:\b(always|success|failure|cancelled)\s*\(\s*\))|\.([A-Za-z_][\w-]*-[\w-]+)"]
        (mapv (fn [[value conditional? status context]]
                (let [statuses {"status_always" true
                                "status_success" (= :success status)
                                "status_failure" (= :failure status)
                                "status_cancelled" (= :cancelled status)}
                      context (org.apache.commons.jexl3.MapContext.
                               (clojure.walk/postwalk
                                #(if (map? %) (java.util.HashMap. ^java.util.Map %) %)
                                (merge statuses context)))
                      evaluate (fn [expression]
                                 (let [translated (clojure.string/replace
                                                   expression tokens
                                                   (fn [[_ literal status-name property]]
                                                     (cond literal literal
                                                           status-name (str "status_" (clojure.string/lower-case status-name))
                                                           :else (str "['" property "']"))))]
                                   (.. engine (createExpression translated) (evaluate context))))
                      full-expression (when (string? value) (second (re-matches interpolation value)))]
                  (cond
                    conditional?
                    (let [expression (str (or full-expression (if (nil? value) true value)))
                          explicit-status? (some #(nth % 2) (re-seq tokens expression))]
                      (.toBoolean arithmetic
                                  (evaluate (if explicit-status? expression
                                                (str "status_success && (" expression ")")))))
                    full-expression (evaluate full-expression)
                    (string? value) (clojure.string/replace value interpolation
                                                            (fn [[_ expression]] (str (evaluate expression))))
                    :else value)))
              fields)))
   fields))

(defn- workflow-step [job field value]
  (let [matches (filter #(= value (get % field)) (get job "steps"))]
    (when-not (= 1 (count matches))
      (throw (ex-info "Expected one workflow step" {:field field :value value :count (count matches)})))
    (first matches)))

(defn- workflow-action [job action]
  (let [matches (filter #(str/starts-with? (get % "uses" "") (str action "@")) (get job "steps"))]
    (when-not (= 1 (count matches))
      (throw (ex-info "Expected one workflow action" {:action action :count (count matches)})))
    (first matches)))

(defn- workflow-rows [job]
  (mapv #(hash-map "mode" %) (get-in job ["strategy" "matrix" "mode"])))

(defn- workflow-selection-fields [job-id job context status]
  (let [step (partial workflow-step job "id")
        checkout (workflow-action job "actions/checkout")
        setup (workflow-step job "uses" "./.github/actions/clojure")
        upload (workflow-action job "actions/upload-artifact")
        strategy (get-in job ["strategy" "matrix"])
        field (fn [value] [value false :success context])
        before-matrix (fn [value] [value false :success (dissoc context "matrix")])
        condition (fn [step] [(get step "if") true :success context])
        after-failure (fn [step] [(get step "if") true :failure context])]
    (merge {:job [(get job "if") true status (dissoc context "matrix")]
            :selected-pr (before-matrix (first (get strategy "selected-pr")))
            :checkout (condition checkout)
            :checkout-depth (field (get-in checkout ["with" "fetch-depth"]))
            :name (field (get job "name"))
            :runner (field (get job "runs-on"))
            :clojure (condition setup)
            :run [(get (step "run-checks") "if") true :success
                  (assoc-in context ["steps" "toolchain" "outcome"] "success")]
            :force-full (field (get-in (step "run-checks") ["env" "CI_FORCE_FULL"]))
            :provenance (after-failure (step "retain-provenance"))
            :upload (after-failure upload)
            :upload-name (field (get-in upload ["with" "name"]))}
           (into {} (for [[index exclusion] (map-indexed vector (get strategy "exclude"))
                          [key expression] exclusion]
                      [[:exclude index key] (before-matrix expression)]))
           (case job-id
             "checks" {:node (condition (workflow-action job "actions/setup-node"))
                       :static-tools (field (get-in setup ["with" "install-static-tools"]))
                       :workflow-checker (condition (step "setup-workflow-checker"))}
             "leaves" {:darwin-probe (condition (step "darwin-probe"))
                       :unsupported-probe (condition (step "run-unsupported-check"))
                       :java (field (get-in setup ["with" "java-version"]))
                       :private-temp (field (get-in setup ["with" "private-temp"]))}
             {}))))

(defn- evaluate-workflow-requests! [requests]
  (zipmap (keys requests) (evaluate-workflow-fields! (vec (vals requests)))))

(defn- selector-output-map [selection]
  (into {} (map #(str/split % #"=" 2)) (ci/selection-output-lines selection)))

(defn- regular-modification [path]
  {:path path :status "M" :old-mode "100644" :new-mode "100644"})

(defn- stage2-test-edit [name]
  (regular-modification
   (str "bootstrap/clojure/test/uniform/self_hosting/stage2_module_"
        (str/replace name "-" "_") "_test.clj")))

(defn- stage2-test-selection [changes]
  (assoc (ci/stage-selection changes) :changes changes))

(deftest shared-selector-schedules-only-platforms-with-leaf-work
  (let [catalog (ci/load-leaf-catalog)
        entry (fn [id] (some #(when (= id (:id %)) %) catalog))
        portable (:test-path (entry "c2-reader-scalar-spans"))
        darwin (:test-path (entry "darwin-publication"))
        select (fn [paths]
                 (let [changes (mapv (fn [path] {:path path :status "M" :old-mode "100644" :new-mode "100644"}) paths)]
                   (selector-output-map (assoc (ci/stage-selection changes) :changes changes))))
        platforms (fn [outputs] (mapv outputs ["leaves-portable" "leaves-darwin" "darwin-unsupported"]))]
    (doseq [[paths expected] [[[portable] ["true" "false" "true"]]
                              [[darwin] ["false" "true" "true"]]
                              [[portable darwin] ["true" "true" "true"]]
                              [[ci/c7-source-path] ["false" "false" "true"]]
                              [[ci/b6-source-path portable] ["true" "false" "true"]]
                              [["unknown/new-file.clj"] ["true" "true" "true"]]]]
      (is (= expected (platforms (select paths))) paths))
    (with-redefs [ci/leaf-require-closure (fn [_] (throw (ex-info "closure unavailable" {})))]
      (is (= ["true" "true" "true"] (platforms (select [portable])))))
    (doseq [invalid [nil {:kind :other} {:kind :selected} {:kind :selected :modes #{}}]]
      (is (= (selector-output-map {:kind :full}) (selector-output-map invalid)) invalid))))

(deftest failed-shared-selection-executes-full-checks-with-authenticated-lint-inputs
  (let [path "bootstrap/clojure/src/uniform/backend/jvm.clj"
        changes [{:path path :status "M" :old-mode "100644" :new-mode "100644"}]
        selection (assoc (ci/stage-selection changes)
                         :base (apply str (repeat 40 "a")) :clojure-paths [path] :changes changes)
        broad (ci/execution-selection selection true)
        failed (ci/execution-selection (assoc selection :selection-error "invalid diff") true)
        ids (fn [mode] (mapv first (ci/commands-for-selection mode broad)))]
    (is (= selection (ci/execution-selection selection false)))
    (is (= {:kind :full :reason :shared-selection-unavailable :base (:base selection) :clojure-paths [path]}
           broad))
    (is (every? (set (ids "static")) ["workflow-lint" "changed-clojure-lint"]))
    (is (some #{"jvm-backend-regression"} (ids "contracts")))
    (is (some #{"checked-js-b6-owner-regression"} (ids "checked-core-runtime")))
    (doseq [mode ["leaves-portable" "leaves-darwin"]]
      (is (= :full (:kind (ci/leaf-selection-for-mode mode broad)))))
    (is (= :failed (:status (ci/selection-error-result "static" failed))))))

(deftest workflow-selector-fails-closed-for-missing-or-malformed-outputs
  (let [jobs (get @ci-workflow "jobs")
        sha (apply str (repeat 40 "a"))
        full (selector-output-map {:kind :full})
        docs (selector-output-map {:kind :docs-only})
        stage2 (selector-output-map (stage2-test-selection [(stage2-test-edit "map-order")]))
        mixed-stage2 (selector-output-map
                      (stage2-test-selection [(stage2-test-edit "map-order")
                                              (regular-modification "unknown/new-file.clj")]))
        required #{"static" "contracts"}
        leaf-hosts {"leaves-portable" ["fresh-leaf-regressions / portable" "ubuntu-24.04" "21.0.8+9.0.LTS"]
                    "leaves-darwin" ["fresh-leaf-regressions / darwin" "macos-26" "26.0.1+8"]
                    "darwin-unsupported" ["darwin-unsupported-host" "macos-15" "26.0.1+8"]}
        all-modes (into #{"static" "contracts" "bootstrap" "macro" "checked-core-runtime"
                          "resolution-pipeline" "resolution-unmetered" "resolution-invocation-selection"}
                        (keys leaf-hosts))
        scenarios [{:id :full :outputs full :modes all-modes :trusted? true :tools? true :node? true}
                   {:id :docs :outputs docs :modes required :trusted? true}
                   {:id :stage2-only :outputs stage2 :modes (conj required "bootstrap") :trusted? true :tools? true}
                   {:id :stage2-mixed :outputs mixed-stage2 :modes all-modes :trusted? true :tools? true :node? true}
                   {:id :stage2-output-invalid
                    :outputs (assoc stage2 "stage2-module-tests-required" "unknown" "selection-valid" "false")}
                   {:id :case-insensitive :outputs (update-vals docs str/upper-case) :modes required :trusted? true}
                   {:id :portable-only :outputs (assoc docs "leaves-portable" "true")
                    :modes (conj required "leaves-portable") :trusted? true}
                   {:id :darwin-only :outputs (assoc docs "leaves-darwin" "true")
                    :modes (conj required "leaves-darwin") :trusted? true}
                   {:id :node-only :outputs (assoc docs "checked-core-runtime" "true"
                                                   "checked-js-owner-required" "true")
                    :modes (conj required "checked-core-runtime") :trusted? true :node? true}
                   {:id :lint :outputs (assoc docs "static-tools-required" "true" "darwin-unsupported" "true")
                    :modes (conj required "darwin-unsupported") :trusted? true :tools? true}
                   {:id :resolution :outputs (assoc docs "resolution" "true") :trusted? true
                    :modes (into required ["resolution-pipeline" "resolution-unmetered" "resolution-invocation-selection"])}
                   {:id :missing-outputs}
                   {:id :missing-marker :outputs (dissoc docs "selection-valid")}
                   {:id :malformed-marker :outputs (assoc docs "selection-valid" "unknown")}
                   {:id :selector-failed :status :failure :outputs docs}
                   {:id :selector-skipped :status :skipped :outputs docs}
                   {:id :selector-status-malformed :status :unknown :outputs docs}
                   {:id :push :event "push" :status :skipped}
                   {:id :manual :event "workflow_dispatch" :status :skipped}
                   {:id :weekly :event "schedule" :status :skipped}
                   {:id :cancelled :status :cancelled :outputs docs :modes #{}}]
        rows (for [job-id ["checks" "resolution" "leaves"]
                   :let [job (get jobs job-id)]
                   matrix (workflow-rows job)]
               [job-id job (get matrix "mode")])
        cases (for [[job-id job mode] rows
                    {:keys [outputs trusted? status event] :or {status :success event "pull_request"}
                     :as scenario} scenarios
                    :let [matrix (cond-> {"mode" mode}
                                   (not= "resolution" job-id) (assoc "selected-pr" (boolean trusted?)))
                          context {"matrix" matrix "needs" {"select" {"result" (name status) "outputs" outputs}}
                                   "github" {"sha" sha "run_attempt" "7" "event_name" event}}]]
                (assoc scenario :job job :job-id job-id :mode mode :matrix matrix
                       :fields (workflow-selection-fields job-id job context status)))
        observed (evaluate-workflow-requests!
                  (into {} (mapcat (fn [{:keys [id mode fields]}]
                                     (map (fn [[key field]] [[mode id key] field]) fields)))
                        cases))]
    (is (= all-modes (set (map last rows))))
    (doseq [job-id ["checks" "resolution" "leaves"]
            :let [job (get jobs job-id)
                  matrix (get-in job ["strategy" "matrix"])]]
      (is (= "select" (get job "needs")))
      (is (not-any? #(= "record-skip" (get % "id")) (get job "steps")))
      ;; GitHub applies include after exclusions. No include may recreate a row.
      (is (= (if (= job-id "resolution") #{"mode"} #{"mode" "selected-pr" "exclude"})
             (set (keys matrix))) job-id))
    (doseq [{:keys [id job-id job mode matrix modes trusted? node? tools?] :or {modes all-modes}} cases
            :let [value #(get observed [mode id %])
                  exclusions (get-in job ["strategy" "matrix" "exclude"])
                  excluded? (some (fn [[index clause]]
                                    (every? #(= (get matrix %) (value [:exclude index %])) (keys clause)))
                                  (map-indexed vector exclusions))
                  scheduled? (and (value :job) (not excluded?))
                  [check runner java] (get leaf-hosts mode [mode "ubuntu-24.04"])
                  fallback? (not trusted?)]]
      (test/testing (str mode " " id)
        (when (contains? matrix "selected-pr")
          (is (= (get matrix "selected-pr") (value :selected-pr))))
        (is (= (contains? modes mode) scheduled?) "whether a runner is allocated")
        (when (= job-id "leaves")
          (is (= (boolean (some modes (keys leaf-hosts))) (value :job)) "skip an empty matrix before expansion"))
        (when scheduled?
          (is (= check (value :name)))
          (is (= runner (value :runner)))
          (is (true? (value :checkout)))
          (is (= 0 (value :checkout-depth)))
          (is (true? (value :clojure)))
          (is (= fallback? (value :force-full)))
          (is (= (not= "darwin-unsupported" mode) (value :run)))
          (is (true? (value :provenance)))
          (is (true? (value :upload)))
          (is (= (str "ci-" (if (= "darwin-unsupported" mode) "leaves-unsupported" mode) "-" sha "-7")
                 (value :upload-name)))
          (case job-id
            "checks" (do
                       (is (= (and (= "checked-core-runtime" mode) (boolean (or fallback? node?))) (value :node)))
                       (is (= (and (= "static" mode) (boolean (or fallback? tools?))) (value :static-tools)))
                       (is (= (value :static-tools) (value :workflow-checker))))
            "leaves" (do
                       (is (= java (value :java)))
                       (is (= (= "leaves-portable" mode) (value :private-temp)))
                       (is (= (= "leaves-darwin" mode) (value :darwin-probe)))
                       (is (= (= "darwin-unsupported" mode) (value :unsupported-probe))))
            nil))))))

(deftest workflow-hands-selector-outputs-and-event-identities-to-consumers
  (let [jobs (get @ci-workflow "jobs")
        select (get jobs "select")
        events (keys (get @ci-workflow "on"))
        outputs (get select "outputs")
        full (selector-output-map {:kind :full})
        docs (selector-output-map {:kind :docs-only})
        ;; Distinct values expose miswired output names even when their booleans agree.
        named (update-vals (zipmap (keys full) (keys full)) #(str "from-selector-" %))
        context {"steps" {"selection" {"outputs" named}}
                 "github" {"event" {"before" "push-base" "pull_request" {"head" {"sha" "pr-head"}}}}}
        selectors (cons (workflow-step select "id" "selection")
                        (map #(workflow-step (get jobs %) "id" "run-checks") ["checks" "resolution" "leaves"]))
        validity (get outputs "selection-valid")
        invalid (concat (for [key (keys docs)] (dissoc docs key))
                        (for [key (keys docs)] (assoc docs key "unknown"))
                        [(assoc docs "static" "false") (assoc docs "contracts" "false")])
        requests (merge
                  (into {} (for [event events]
                             [[:event event] [(get select "if") true :success {"github" {"event_name" event}}]]))
                  (into {} (for [[key expression] (dissoc outputs "selection-valid")]
                             [[:output key] [expression false :success context]]))
                  (into {} (for [[index step] (map-indexed vector selectors) key ["CI_BASE_SHA" "CI_PR_HEAD_SHA"]]
                             [[:env index key] [(get-in step ["env" key]) false :success context]]))
                  (into {} (for [data (concat [full docs] invalid)]
                             [[:valid data] [validity false :success (assoc-in context ["steps" "selection" "outputs"] data)]])))
        observed (evaluate-workflow-requests! requests)]
    (doseq [event events]
      (is (= (= event "pull_request") (get observed [:event event])) event))
    (is (= (set (keys full)) (set (keys outputs))))
    (doseq [[key value] (dissoc named "selection-valid")]
      (is (= value (get observed [:output key])) key))
    (doseq [data (concat [full docs] invalid)]
      (is (= (or (= data full) (= data docs)) (get observed [:valid data])) data))
    (doseq [index (range (count selectors))]
      (is (= "push-base" (get observed [:env index "CI_BASE_SHA"])))
      (is (= "pr-head" (get observed [:env index "CI_PR_HEAD_SHA"]))))))

(deftest workflow-checkout-and-node-setup-use-explicit-inputs
  (let [jobs (get @ci-workflow "jobs")
        node (workflow-action (get jobs "checks") "actions/setup-node")]
    (doseq [[job-id job] jobs
            step (get job "steps")
            :when (str/starts-with? (get step "uses" "") "actions/checkout@")]
      (is (contains? #{false "false"} (get-in step ["with" "persist-credentials"])) job-id))
    (is (= 2 (get-in (workflow-action (get jobs "select") "actions/checkout") ["with" "fetch-depth"])))
    (is (= 10 (get-in (workflow-action (get jobs "snapshot") "actions/checkout") ["with" "fetch-depth"])))
    (is (re-matches #"actions/setup-node@[0-9a-f]{40}" (get node "uses")))
    (is (re-matches #"20\.\d+\.\d+" (get-in node ["with" "node-version"] "")))
    (let [steps (get-in jobs ["checks" "steps"])]
      (is (< (.indexOf ^java.util.List steps node)
             (.indexOf ^java.util.List steps (workflow-step (get jobs "checks") "id" "run-checks")))))))

(deftest workflow-retains-selected-failure-receipts-in-upload
  (let [jobs (get @ci-workflow "jobs")
        cases (for [[job-id command-mode]
                    [["checks" "macro"]
                     ["resolution" "resolution-pipeline"]
                     ["leaves" "leaves-darwin"]
                     ["leaves" "darwin-unsupported"]]
                    :let [job (get jobs job-id)
                          matrix (some #(when (= command-mode (get % "mode")) %) (workflow-rows job))]]
                {:job job :matrix matrix :command-mode command-mode
                 :run-step (workflow-step job "id" (if (= command-mode "darwin-unsupported")
                                                     "run-unsupported-check" "run-checks"))})
        env-requests (into {} (for [{:keys [command-mode matrix run-step]} cases
                                    [k v] (get run-step "env")]
                                [[command-mode k] [v false :success {"matrix" matrix}]]))
        env-results (evaluate-workflow-requests! env-requests)]
    (doseq [{:keys [job command-mode run-step]} cases]
      (test/testing command-mode
        (let [provenance (workflow-step job "id" "retain-provenance")
              upload (get (workflow-action job "actions/upload-artifact") "with")
              root (.toFile (java.nio.file.Files/createTempDirectory
                             "uniform-workflow-receipt-"
                             (make-array java.nio.file.attribute.FileAttribute 0)))
              log-dir (io/file root "fixture-logs")
              run-step! (fn [script environment allowed-exits]
                          (let [env-args (map (fn [[k v]] (str k "=" v)) environment)
                                argv (into ["env"] (concat env-args ["bash" "-e" "-o" "pipefail" "-c" script]))]
                            (fixture-tool! root argv "" allowed-exits log-dir)))
              step-env (into {} (map (fn [k] [k (get env-results [command-mode k])]))
                             (keys (get run-step "env")))]
          (try
            (.mkdirs log-dir)
            (initialize-git-fixture! root)
            (write-fixture-file! root "tracked.txt" "checked source\n")
            (write-fixture-file! root ".gitignore" "/fixture-logs/\n/target/\n")
            (let [commit (commit-fixture! root "workflow receipt fixture")
                  tree (str/trim (git-fixture! root ["rev-parse" "HEAD^{tree}"]))]
              (is (= "target/ci/" (get upload "path")))
              (is (= "error" (get upload "if-no-files-found")))
              (let [artifact-dir (io/file root (get upload "path"))]
                (let [stub "clojure() { printf '%s\\n' \"$@\"; return 7; }\n"]
                  (is (= ["-Srepro" "-M" "tools/ci/run.clj" command-mode]
                         (str/split-lines (run-step! (str stub (get run-step "run")) step-env #{7})))))
                (write-fixture-file! root "target/ci/command.edn" "{:status :failed :exit-code 7}\n")
                (run-step! (get provenance "run") {"RUNNER_TEMP" (.getPath root)
                                                   "GITHUB_SERVER_URL" "https://example.invalid"
                                                   "GITHUB_REPOSITORY" "fixture/uniform"
                                                   "GITHUB_RUN_ID" "123"} #{0})
                (is (= [commit tree] (str/split-lines (slurp (io/file artifact-dir "checkout.txt")))))
                (is (= "https://example.invalid/fixture/uniform/actions/runs/123\n"
                       (slurp (io/file artifact-dir "run-url.txt"))))
                (is (= {:status :failed :exit-code 7}
                       (edn/read-string (slurp (io/file artifact-dir "command.edn")))))
                (let [verified (fixture-tool! artifact-dir ["shasum" "-a" "256" "-c" "SHA256SUMS"] "" #{0} log-dir)]
                  (doseq [file ["checkout.txt" "run-url.txt" "command.edn"]]
                    (is (some #{(str "./" file ": OK")} (str/split-lines verified)) file)))))
            (finally (delete-fixture-tree! root))))))))

(deftest maven-cache-hit-prefetches-pinned-basis-without-running-tests
  (let [command (maven/prefetch-command "test")
        runs (atom [])
        delays (atom [])
        result (maven/retry-prefetch-with!
                command "tools/seedless"
                (fn [argv directory]
                  (swap! runs conj [argv directory])
                  {:exit 0 :out "dependencies already present" :err ""})
                #(swap! delays conj %)
                (fn [_]))]
    (is (= ["clojure" "-Srepro" "-P" "-M:test"] command))
    (is (= {:attempts 1 :retried? false} result))
    (is (= [[command "tools/seedless"]] @runs))
    (is (empty? @delays))))

(deftest maven-cache-miss-retries-transient-429-before-tests
  (let [command (maven/prefetch-command "test")
        runs (atom 0)
        delays (atom [])
        events (atom [])
        result (maven/retry-prefetch-with!
                command "tools/seedless"
                (fn [_ _]
                  (if (= 1 (swap! runs inc))
                    {:exit 1
                     :out "Could not transfer artifact org.clojure:data.json:pom:2.5.2"
                     :err "status code: 429, reason phrase: Too Many Requests"}
                    {:exit 0 :out "dependencies prepared" :err ""}))
                #(swap! delays conj %)
                #(swap! events conj %))]
    (is (= {:attempts 2 :retried? true} result))
    (is (= 2 @runs))
    (is (= [2000] @delays))
    (is (= [:process-result :retry :process-result] (mapv :type @events)))
    (is (some #(= "-P" %) command))
    (is (not-any? #(str/includes? % "test-runner") command))))

(deftest maven-retry-classifier-requires-a-transient-dependency-transfer
  (doseq [failure ["Could not transfer artifact a:b:pom:1: status code: 408"
                   "Could not transfer artifact a:b:pom:1: status code: 503"
                   "Could not transfer artifact a:b:pom:1: java.net.SocketTimeoutException: Read timed out"]]
    (is (maven/transient-dependency-fetch-failure? failure) failure))
  (doseq [failure ["Could not find artifact a:b:jar:1"
                   "Could not transfer artifact a:b:pom:1: status code: 404"
                   "Could not transfer artifact a:b:pom:1: status code: 429; status code: 404"
                   "HTTP 429 without a dependency transfer"]]
    (is (not (maven/transient-dependency-fetch-failure? failure)) failure)))

(deftest maven-transient-retry-count-is-bounded
  (let [runs (atom 0)
        delays (atom [])
        error (try
                (maven/retry-prefetch-with!
                 (maven/prefetch-command "") "."
                 (fn [_ _]
                   (swap! runs inc)
                   {:exit 1
                    :out "Could not transfer artifact a:b:pom:1: status code: 429"
                    :err ""})
                 #(swap! delays conj %)
                 (fn [_]))
                nil
                (catch clojure.lang.ExceptionInfo error error))]
    (is (= 3 (:attempts (ex-data error))))
    (is (= 3 @runs))
    (is (= [2000 5000] @delays))))

(deftest maven-prefetch-does-not-retry-permanent-or-test-failures
  (doseq [failure ["Could not find artifact uniform:missing:jar:1.0"
                   "Could not transfer artifact uniform:missing:pom:1.0: status code: 404"
                   "Tests failed: expected 2, received 1"]]
    (let [runs (atom 0)
          delays (atom [])
          error (try
                  (maven/retry-prefetch-with!
                   (maven/prefetch-command "test") "tools/seedless"
                   (fn [_ _]
                     (swap! runs inc)
                     {:exit 1 :out failure :err ""})
                   #(swap! delays conj %)
                   (fn [_]))
                  nil
                  (catch clojure.lang.ExceptionInfo error error))]
      (is (instance? clojure.lang.ExceptionInfo error) failure)
      (is (= 1 @runs) failure)
      (is (empty? @delays) failure))))

(deftest isolated-workflow-tools-use-prefetched-reproducible-manifests
  (let [yaml-path (get isolated-workflow-tool-manifests "read-workflow")
        expression-path (get isolated-workflow-tool-manifests "evaluate-workflow-fields")
        yaml-deps (maven/isolated-tool-basis yaml-path)
        expression-deps (maven/isolated-tool-basis expression-path)
        yaml-command (isolated-workflow-tool-command "read-workflow" '(identity nil))
        expression-command (isolated-workflow-tool-command "evaluate-workflow-fields" '(identity nil))
        action @clojure-toolchain-action
        prefetch-step (some #(when (= "Prefetch pinned Maven dependencies" (get % "name")) %)
                            (get-in action ["runs" "steps"]))
        prefetch-script (get prefetch-step "run")
        cache-inputs (set (str/split-lines
                           (get-in action ["inputs" "dependency-cache-files" "default"])))
        cache-patterns (str/split-lines
                        (some #(when (str/starts-with? (get % "uses" "") "actions/setup-java@")
                                 (get-in % ["with" "cache-dependency-path"]))
                              (get-in action ["runs" "steps"])))
        workflow @ci-workflow
        toolchain-step (fn [job]
                         (some #(when (= "./.github/actions/clojure" (get % "uses")) %)
                               (get job "steps")))
        checks-toolchain (toolchain-step (get-in workflow ["jobs" "checks"]))
        resolution-toolchain (toolchain-step (get-in workflow ["jobs" "resolution"]))
        leaves-toolchain (toolchain-step (get-in workflow ["jobs" "leaves"]))
        static-tool-gate (get-in checks-toolchain ["with" "install-static-tools"])
        static-run-condition (get (workflow-step (get-in workflow ["jobs" "checks"]) "id" "run-checks") "if")
        static-tool-gate-results
        (evaluate-workflow-fields!
         (mapv (fn [mode]
                 [static-tool-gate false :success
                  {"matrix" {"mode" mode}
                   "needs" {"select" {"result" "success"
                                      "outputs" {"selection-valid" "true"
                                                 "static-tools-required" "true"}}}}])
               ["static" "macro"]))]
    (is (= {'org.clojure/clojure {:mvn/version "1.12.5"}
            'org.snakeyaml/snakeyaml-engine {:mvn/version "2.10"}}
           (:deps yaml-deps)))
    (is (= {'org.clojure/clojure {:mvn/version "1.12.5"}
            'org.apache.commons/commons-jexl3 {:mvn/version "3.7.1"}}
           (:deps expression-deps)))
    (is (= {"central" {:url "https://repo.maven.apache.org/maven2/"}}
           (:mvn/repos yaml-deps) (:mvn/repos expression-deps)))
    (doseq [[path dependencies] [[yaml-path yaml-deps]
                                 [expression-path expression-deps]]]
      (let [command (maven/prefetch-manifest-command path)]
        (is (= ["clojure" "-Srepro" "-P" "-Sdeps" (pr-str dependencies) "-M"] command))
        (is (not-any? #(str/includes? % "test-runner") command))))
    (doseq [[command dependencies] [[yaml-command yaml-deps]
                                    [expression-command expression-deps]]]
      (is (= "-Srepro" (nth command 2)))
      (is (= "-Sdeps" (nth command 3)))
      (is (= dependencies (edn/read-string (nth command 4))))
      (is (some #{"-M"} command)))
    (is (not (contains? (:deps yaml-deps) 'org.apache.commons/commons-jexl3)))
    (is (not (contains? (:deps expression-deps) 'org.snakeyaml/snakeyaml-engine)))
    (is (= "composite" (get-in action ["runs" "using"])))
    (is (not-any? cache-inputs [yaml-path expression-path]))
    (is (= ["${{ inputs.dependency-cache-files }}"
            "${{ inputs.install-static-tools == 'true' && 'tools/ci/workflow_*_tool_deps.edn' || '' }}"]
           cache-patterns))
    (is (some? prefetch-step))
    (is (str/includes? prefetch-script "--manifest tools/ci/workflow_yaml_tool_deps.edn"))
    (is (str/includes? prefetch-script "--manifest tools/ci/workflow_expression_tool_deps.edn"))
    (is (str/includes? prefetch-script "if [[ \"$INSTALL_STATIC_TOOLS\" == \"true\" ]]; then"))
    (is (some? checks-toolchain))
    (is (some? resolution-toolchain))
    (is (some? leaves-toolchain))
    (is (str/includes? static-tool-gate "matrix.mode == 'static'"))
    (is (= [true false] static-tool-gate-results))
    (is (= "toolchain" (get checks-toolchain "id")))
    (is (= [true false]
           (evaluate-workflow-fields!
            (mapv (fn [outcome]
                    [static-run-condition true :success
                     {"matrix" {"mode" "static"} "steps" {"toolchain" {"outcome" outcome}}}])
                  ["success" "failure"]))))
    (is (nil? (get-in resolution-toolchain ["with" "install-static-tools"])))
    (is (nil? (get-in leaves-toolchain ["with" "install-static-tools"])))
    (is (= 3 (get-in workflow ["jobs" "resolution" "strategy" "max-parallel"])))
    (is (= ["resolution-pipeline" "resolution-unmetered" "resolution-invocation-selection"]
           (get-in workflow ["jobs" "resolution" "strategy" "matrix" "mode"])))))

(deftest maven-cli-prefetches-both-isolated-static-tool-manifests
  (let [paths [(get isolated-workflow-tool-manifests "read-workflow")
               (get isolated-workflow-tool-manifests "evaluate-workflow-fields")]
        runs (atom [])]
    (with-redefs [maven/retry-prefetch!
                  (fn [command directory]
                    (swap! runs conj [command directory])
                    {:attempts 1 :retried? false})]
      (doseq [path paths]
        (maven/-main "--directory" "." "--manifest" path)))
    (is (= (mapv (fn [path]
                   [(maven/prefetch-manifest-command path) "."])
                 paths)
           @runs))))

(deftest maven-cache-covers-all-pinned-roots-and-prefetches-before-hosted-tests
  (let [toolchain (slurp ".github/actions/clojure/action.yml")
        ci (slurp ".github/workflows/ci.yml")
        seedless (slurp ".github/workflows/seedless-harness.yml")
        simplify (slurp ".github/workflows/simplify-harness.yml")]
    (doseq [workflow [ci seedless simplify]]
      (is (str/includes? workflow "permissions:\n  contents: read"))
      (is (not (str/includes? workflow "pull_request_target"))))
    (is (str/includes? toolchain "cache: maven"))
    (is (str/includes? toolchain "${{ inputs.dependency-cache-files }}"))
    (is (str/includes? toolchain
                       "deps.edn\n      tools/ci/run.clj\n      tools/ci/lint_facade_test.clj\n      .github/actions/clojure/action.yml"))
    (is (str/includes? toolchain "-m ci.maven-dependencies"))
    (is (str/includes? toolchain "java -cp"))
    (is (< (.indexOf ci "uses: ./.github/actions/clojure")
           (.indexOf ci "run: clojure -Srepro -M tools/ci/run.clj select")))
    (is (str/includes? seedless "dependency-directory: tools/seedless"))
    (is (str/includes? seedless "dependency-alias: test"))
    (is (= 2 (count (re-seq #"tools/ci/maven_dependencies\.clj" seedless))))
    (is (< (.indexOf seedless "uses: ./.github/actions/clojure")
           (.indexOf seedless "run: clojure -Srepro -M:test")))
    (is (str/includes? seedless "tools/seedless/deps.edn\n            tools/simplify/deps.edn"))
    (is (str/includes? simplify "dependency-directory: tools/advance"))
    (is (str/includes? simplify "dependency-alias: test"))
    (is (= 2 (count (re-seq #"tools/ci/maven_dependencies\.clj" simplify))))
    (is (< (.indexOf simplify "uses: ./.github/actions/clojure")
           (.indexOf simplify "run: clojure -Srepro -M:test")))
    (is (str/includes? simplify "tools/advance/deps.edn\n            tools/simplify/deps.edn"))))

(deftest public-release-workflow-is-manual-read-only-pinned-and-provenanced
  (let [workflow (slurp ".github/workflows/public-release.yml")
        toolchain (slurp ".github/actions/clojure/action.yml")]
    (is (str/includes? workflow "workflow_dispatch:"))
    (doseq [event ["pull_request:" "push:" "schedule:"]]
      (is (not (str/includes? workflow event)) event))
    (is (str/includes? workflow "permissions:\n  contents: read"))
    (is (not (re-find #"(?im)^\s*(contents|packages):\s*write\b" workflow)))
    (is (not (re-find #"(?im)^\s*continue-on-error:\s*true\b" workflow)))
    (is (not (re-find #"(?i)\bpublish(?:ing|ed)?\b" workflow)))
    (is (re-find #"actions/checkout@[0-9a-f]{40}" workflow))
    (is (re-find #"actions/upload-artifact@[0-9a-f]{40}" workflow))
    (is (str/includes? workflow "uses: ./.github/actions/clojure"))
    (is (re-find #"actions/setup-java@[0-9a-f]{40}" toolchain))
    (is (re-find #"DeLaGuardo/setup-clojure@[0-9a-f]{40}" toolchain))
    (is (str/includes? workflow "fetch-depth: 0"))
    (is (str/includes? workflow "persist-credentials: false"))
    (is (str/includes? workflow "timeout-minutes: 20"))
    (is (str/includes? workflow
                       "clojure -Srepro -M tools/ci/run.clj public-release"))
    (is (re-find #"(?s)Reject tracked source mutation\s+if: always\(\)\s+run: git diff --exit-code HEAD"
                 workflow))
    (is (str/includes? workflow "git rev-parse HEAD 'HEAD^{tree}'"))
    (is (str/includes? workflow "target/ci/SHA256SUMS"))
    (is (str/includes? workflow "actions/upload-artifact@"))
    (is (str/includes? workflow "if: always()"))
    (is (str/includes? workflow "path: target/ci/"))))

(defn source-deftest-names
  [path]
  (with-open [reader (java.io.PushbackReader. (io/reader path))]
    (loop [names #{}]
      (let [form (read {:eof ::eof} reader)]
        (if (= ::eof form)
          names
          (recur (if (and (seq? form)
                          (= 'deftest (first form))
                          (symbol? (second form)))
                   (conj names (str (second form)))
                   names)))))))

(defn option-value
  [argv option]
  (let [index (.indexOf ^java.util.List argv option)]
    (when (neg? index)
      (throw (ex-info "Expected command option is absent"
                      {:option option :argv argv})))
    (nth argv (inc index))))

(defn- dev-test-command-options [argv]
  (let [index (.indexOf ^java.util.List argv "-M:dev-test")
        options (when (pos? index)
                  ((ns-resolve 'uniform.development-test-runner 'parse-args)
                   (drop (inc index) argv)))]
    (when (or (nil? options) (some options [:help? :catalog? :list?]))
      (throw (ex-info "Expected a command that executes development tests" {:argv argv})))
    options))

(defn- dev-test-var-records [namespace names]
  (map (fn [name]
         {:name name :namespace namespace :qualified-name (str namespace "/" name)})
       names))

(defn- select-dev-test-vars [records options]
  ((ns-resolve 'uniform.development-test-runner 'select-test-vars) records options))

(defn- selected-names-in-namespace [argv source-vars namespace]
  (let [options (dev-test-command-options argv)]
    (if (some #{(symbol namespace)} (:namespaces options))
      (into #{} (map :name)
            (select-dev-test-vars (dev-test-var-records namespace source-vars) options))
      #{})))

(defn- dev-test-source-records [namespaces]
  (for [namespace namespaces
        :let [resource (-> (str namespace) (str/replace "." "/") (str/replace "-" "_"))]
        record (dev-test-var-records
                namespace
                (binding [*read-eval* false]
                  (source-deftest-names (str "bootstrap/clojure/test/" resource ".clj"))))]
    record))

(defn- dev-test-command-selection [argv]
  (let [options (dev-test-command-options argv)]
    (assoc options :selected
           (mapv :qualified-name
                 (select-dev-test-vars (dev-test-source-records (distinct (:namespaces options))) options)))))

(deftest stage2-module-test-edits-run-full-namespaces-and-their-consumers
  (let [names ["lexical-call" "loop-call" "transitive-call" "vector-call"
               "map-order" "map-call" "literal-map-key"]
        consumers {"map-order" ["map-call" "literal-map-key"]
                   "map-call" ["literal-map-key"]}
        catalog (edn/read-string (slurp "contracts/stage0-incremental-test-dependencies.edn"))
        by-path (into {} (map (juxt :path identity)) (:standalone-tests catalog))
        bootstrap-gates ["cold-bootstrap-load" "language-boundary" "catalog-controls" "ownership-inventory"]]
    (doseq [test-name names
            :let [change (stage2-test-edit test-name)
                  selection (stage2-test-selection [change])
                  commands (ci/commands-for-selection "bootstrap" selection)
                  required (mapv #(get by-path (:path (stage2-test-edit %)))
                                 (cons test-name (get consumers test-name)))]]
      (test/testing test-name
        (is (= :stage2-module-tests-only (:reason selection)))
        (is (= #{"static" "contracts" "bootstrap"} (:modes selection)))
        (is (= "true" (get (selector-output-map selection) "stage2-module-tests-required")))
        (is (= ["whitespace" "changed-clojure-lint"]
               (mapv first (ci/commands-for-selection "static" selection))))
        (is (= (:path change) (peek (nth (last (ci/commands-for-selection "static" selection)) 2))))
        (is (= (ci/contract-commands) (ci/commands-for-selection "contracts" selection)))
        (is (= (into bootstrap-gates (map :jvm-group) required) (mapv first commands)))
        (doseq [[{:keys [namespace path jvm-group]} [id timeout argv]] (map vector required (drop 4 commands))]
          (let [source-tests (binding [*read-eval* false] (source-deftest-names path))]
            (is (= jvm-group id))
            (is (= 2700 timeout))
            (is (= (ci/command "2g" "-M:dev-test" "--progress" "--namespace" (str namespace)) argv))
            (is (seq source-tests))
            (is (= source-tests (selected-names-in-namespace argv source-tests (str namespace))))))))
    (let [selection (stage2-test-selection
                     (mapv #(assoc (stage2-test-edit %) :status "A" :old-mode "000000") names))]
      (is (= :stage2-module-tests-only (:reason selection)))
      (is (= (mapv #(str "stage2-module-" %) names)
             (mapv first (drop 4 (ci/commands-for-selection "bootstrap" selection)))))
      (doseq [mode ["leaves-portable" "leaves-darwin"]]
        (let [leaf (ci/leaf-selection-for-mode mode selection)]
          (is (= :selected (:kind leaf)))
          (is (empty? (:entries leaf))))))))

(deftest stage2-module-test-selection-preserves-full-fallback
  (let [known (stage2-test-edit "map-order")
        git-deletion (assoc known :status "D" :new-mode "000000")
        git-type-change (assoc known :status "T" :new-mode "120000")
        git-mode-change (assoc known :new-mode "100755")
        ordinary-bootstrap (ci/commands-for-selection "bootstrap" {:kind :full})
        selected-bootstrap (fn [selection] (ci/commands-for-selection "bootstrap" selection))
        affected (mapv #(str "stage2-module-" %) ["map-order" "map-call" "literal-map-key"])
        full-with-tests (into (mapv first ordinary-bootstrap) affected)
        tests-required (fn [selection] (get (selector-output-map selection) "stage2-module-tests-required"))]
    (doseq [changes [[known (regular-modification "unknown/new-file.clj")]
                     [known (regular-modification "README.md")]
                     [known (regular-modification "bootstrap/clojure/src/uniform/reader.clj")]
                     [known (regular-modification "contracts/stage0-incremental-test-dependencies.edn")]
                     [known (assoc (stage2-test-edit "vector-call") :status "D" :new-mode "000000")]
                     [known known]]
            :let [selection (stage2-test-selection changes)]]
      (is (= :full (:kind selection)) changes)
      (is (= "true" (tests-required selection)) changes)
      (is (= full-with-tests (mapv first (selected-bootstrap selection))) changes)
      (doseq [mode ["leaves-portable" "leaves-darwin"]]
        (is (= :full (:kind (ci/leaf-selection-for-mode mode selection))) changes)))
    (doseq [changes [[git-deletion] [git-mode-change] [git-type-change] []]
            :let [selection (stage2-test-selection changes)]]
      (is (= :full (:kind selection)) changes)
      (is (= "false" (tests-required selection)) changes)
      (is (= ordinary-bootstrap (selected-bootstrap selection)) changes))
    (let [selection (ci/execution-selection (stage2-test-selection [known]) true)]
      (is (= :full (:kind selection)))
      (is (= full-with-tests (mapv first (selected-bootstrap selection))))
      (doseq [mode ["leaves-portable" "leaves-darwin"]]
        (is (= :full (:kind (ci/leaf-selection-for-mode mode selection))))))))

(deftest stage2-module-test-catalog-refuses-missing-and-malformed-identities
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "uniform-stage2-test-catalog-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        catalog-file (io/file root "catalog.edn")
        catalog-source (slurp "contracts/stage0-incremental-test-dependencies.edn")
        contract-var (ns-resolve 'ci.run 'stage2-module-test-contract)
        changes [(stage2-test-edit "map-order")]]
    (try
      (with-redefs-fn {contract-var (.getPath catalog-file)}
        (fn []
          (doseq [path ["tools/ci/lint.clj" "bootstrap/clojure/src/uniform/backend/jvm.clj"]
                  :let [selection (stage2-test-selection [(regular-modification path)])]]
            (is (= :full (:kind selection)) path)
            (is (= (selector-output-map {:kind :full}) (selector-output-map selection)) path)
            (doseq [mode ["leaves-portable" "leaves-darwin"]]
              (is (= :full (:kind (ci/leaf-selection-for-mode mode selection))) path)))
          (doseq [[case-name contents] [["missing" nil]
                                        ["malformed EDN" "{:standalone-tests ["]
                                        ["trailing EDN" (str catalog-source "\n{}")]
                                        ["missing test" (str/replace catalog-source ":test-id \"stage2-module-map-order\""
                                                                     ":test-id \"unreviewed-map-order\"")]
                                        ["foreign namespace" (str/replace catalog-source "uniform.self-hosting.stage2-module-map-order-test"
                                                                          "uniform.self-hosting.stage2-module-loop-call-test")]
                                        ["conflicting receipt id" (str/replace catalog-source ":jvm-group \"stage2-module-map-order\""
                                                                               ":jvm-group \"language-boundary\"")]]]
            (when contents (spit catalog-file contents))
            (let [selection (stage2-test-selection changes)]
              (is (= :full (:kind selection)) case-name)
              (is (= :stage2-module-test-catalog-invalid (:reason selection)) case-name)
              (is (= :missing-or-malformed-catalog
                     (:reason (ci/selection-error-result "bootstrap" (ci/execution-selection selection true))))
                  case-name)))))
      (finally (delete-fixture-tree! root)))))

(deftest stage2-module-child-timeout-fails-bootstrap-and-retains-later-results
  (let [selection (stage2-test-selection [(stage2-test-edit "map-order")
                                          (regular-modification "unknown/new-file.clj")])
        planned (ci/commands-for-selection "bootstrap" selection)
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "uniform-stage2-test-receipts-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        calls (atom [])]
    (try
      (with-redefs [ci/output (.getPath root)
                    ci/pull-request-selection (constantly selection)
                    ci/execute! (fn [id seconds argv]
                                  (swap! calls conj [id seconds argv])
                                  {:id id :timeout-seconds seconds
                                   :status (if (= id "stage2-module-map-order") :timeout :passed)})]
        (is (= 1 (ci/run-mode! "bootstrap"))))
      (is (= planned @calls))
      (let [results (edn/read-string (slurp (io/file root "bootstrap-summary.edn")))]
        (is (= [{:id "stage2-module-map-order" :timeout-seconds 2700 :status :timeout}
                {:id "stage2-module-map-call" :timeout-seconds 2700 :status :passed}
                {:id "stage2-module-literal-map-key" :timeout-seconds 2700 :status :passed}]
               (take-last 3 results))))
      (finally (delete-fixture-tree! root)))))

(def expected-contract-command-ids
  ["docs" "roadmap" "roadmap-negative-controls" "dependency-controls"
   "tooling-native-validation" "ownership-native-validation" "wasm-native-validation"
   "c-native-validation" "runtime-native-validation" "effects-native-validation"
   "types-native-validation" "c7-collection-call-inference-kernels"
   "c7-normal-return-inference-kernels" "c7-set-equality-routing"])

(def ^:private public-adapter-events (atom []))
(def ^:private public-adapter-throw? (atom false))
(def ^:private public-adapter-failure (atom nil))
(def ^:private public-adapter-artifact-dir "original-p18-artifact-dir")

(defn- public-adapter-current-artifact-dir []
  (let [value public-adapter-artifact-dir]
    (if (instance? clojure.lang.IDeref value) @value value)))

(defn- public-adapter-record! [phase args]
  (swap! public-adapter-events conj [phase (public-adapter-current-artifact-dir) (vec args)]))

(defn- public-adapter-shell-run [& args]
  (public-adapter-record! :shell-run args)
  {:exit 0})

(defn- public-adapter-t02-package [& args]
  (public-adapter-record! :t02-package args)
  :t02-return)

(defn- public-adapter-t04-sweep [& args]
  (public-adapter-record! :t04-sweep args)
  (if @public-adapter-throw?
    (throw @public-adapter-failure)
    :t04-return))

(defn- public-adapter-accepted-record [& args]
  (public-adapter-record! :accepted-fixture args)
  :accepted-return)

(defn- public-adapter-rejected-record [& args]
  (public-adapter-record! :rejected-fixture args)
  :rejected-return)

(defn- public-adapter-capture-runner [argv]
  (swap! public-adapter-events conj [:runner (public-adapter-current-artifact-dir) argv])
  :runner-return)

(defn- public-adapter-exercising-runner [argv]
  (swap! public-adapter-events conj [:runner (public-adapter-current-artifact-dir) argv])
  (let [shell (public-adapter-shell-run ["uniform" "test"])
        t02 (public-adapter-t02-package {:fixture :package})
        t04 (public-adapter-t04-sweep {:fixture :sweep})
        accepted (public-adapter-accepted-record {:fixture :accepted :command ["ok"]})
        rejected (public-adapter-rejected-record {:fixture :rejected :command ["bad"]})]
    (swap! public-adapter-events conj [:returns shell t02 t04 accepted rejected])
    0))

(defn- public-adapter-var [name]
  (or (ns-resolve 'ci.public-release-subset (symbol name))
      (throw (ex-info "Expected public adapter Var is not loaded" {:name name}))))

(defn- public-adapter-runtime [runner]
  {:runner runner
   :artifact-dir #'public-adapter-artifact-dir
   :shell-run #'public-adapter-shell-run
   :t02-package #'public-adapter-t02-package
   :t04-sweep #'public-adapter-t04-sweep
   :accepted-record #'public-adapter-accepted-record
   :rejected-record #'public-adapter-rejected-record})

(defn- public-adapter-error-writer [flushes]
  (proxy [java.io.StringWriter] []
    (flush []
      (swap! flushes inc)
      (proxy-super flush))))

(defn- public-adapter-artifact-snapshot []
  (let [root (io/file "target/ci/p18-public-test-artifacts")]
    (if (.isDirectory root)
      (into {}
            (map (fn [file] [(.getCanonicalPath ^java.io.File file) file]))
            (filter #(.isFile ^java.io.File %)
                    (file-seq root)))
      {})))

(defn- public-adapter-new-files [before]
  (let [after (public-adapter-artifact-snapshot)]
    (->> after
         (remove (fn [[path _]] (contains? before path)))
         (into {}))))

(defn- public-adapter-new-files-between [before after]
  (into {}
        (remove (fn [[path _]] (contains? before path)))
        after))

(defn- public-adapter-file-payload [^java.io.File file]
  (let [text (slurp file)]
    {:path (.getCanonicalPath file)
     :text text
     :value (try
              (edn/read-string text)
              (catch Throwable _ ::not-edn))}))

(defn- public-adapter-nested-contains? [value expected]
  (or (= value expected)
      (cond
        (map? value) (some #(public-adapter-nested-contains? % expected) value)
        (coll? value) (some #(public-adapter-nested-contains? % expected) value)
        :else false)))

(defn- public-adapter-payloads [files]
  (mapv (comp public-adapter-file-payload val) files))

(defn- public-adapter-manifest-payload? [{:keys [value]}]
  (and (map? value)
       (= "uniform/ci-public-release-diagnostic-v1" (:schema value))
       (= :diagnostic (:authority value))
       (false? (:authoritative? value))
       (sequential? (:records value))))

(defn- public-adapter-record-payload? [{:keys [value]}]
  (and (map? value)
       (= "uniform/ci-public-release-diagnostic-v1" (:schema value))
       (= :diagnostic (:authority value))
       (false? (:authoritative? value))
       (contains? value :record)))

(defn- public-adapter-sha256-file [^java.io.File file]
  (let [digest (doto (java.security.MessageDigest/getInstance "SHA-256")
                 (.update (java.nio.file.Files/readAllBytes (.toPath file))))]
    (apply str (map #(format "%02x" (bit-and (int %) 0xff))
                    (.digest digest)))))

(defn- public-adapter-file-for-path [files path]
  (let [canonical-path (.getCanonicalPath (io/file path))]
    (some (fn [[candidate file]]
            (when (= canonical-path candidate) file))
          files)))

(defn- public-adapter-payload-contains? [payloads expected]
  (some (fn [{:keys [text value]}]
          (or (str/includes? text (str expected))
              (public-adapter-nested-contains? value expected)))
        payloads))

(defn- public-adapter-diagnostic-payload? [{:keys [value]}]
  (and (map? value)
       (= "uniform/ci-public-release-diagnostic-v1" (:schema value))
       (= :diagnostic (:authority value))
       (false? (:authoritative? value))))

(defn- public-adapter-diagnostic-runner
  ([accepted rejected]
   (public-adapter-diagnostic-runner accepted rejected nil))
  ([accepted rejected snapshots]
   (fn [argv]
     (let [accepted-result (public-adapter-accepted-record accepted)
           _after-one (when snapshots
                        (swap! snapshots conj (public-adapter-artifact-snapshot)))
           rejected-result (public-adapter-rejected-record rejected)
           _after-two (when snapshots
                        (swap! snapshots conj (public-adapter-artifact-snapshot)))
           sweep-result (public-adapter-t04-sweep {:fixture "later-sweep"})]
       {:argv (vec argv)
        :accepted accepted-result
        :rejected rejected-result
        :sweep sweep-result}))))

(def ^:private report-diagnostic-schema
  "uniform/ci-public-release-diagnostic-v1")

(defn- report-fixture-root! []
  (let [parent (io/file "target/ci")]
    (.mkdirs parent)
    (.toFile
     (java.nio.file.Files/createTempDirectory
      (.toPath parent)
      "public-diagnostic-report-"
      (make-array java.nio.file.attribute.FileAttribute 0)))))

(defn- report-fixture-write! [root relative content]
  (let [file (io/file root relative)]
    (when-let [parent (.getParentFile file)]
      (.mkdirs parent))
    (java.nio.file.Files/write
     (.toPath file)
     (.getBytes (str content) java.nio.charset.StandardCharsets/UTF_8)
     (into-array java.nio.file.OpenOption
                 [java.nio.file.StandardOpenOption/CREATE
                  java.nio.file.StandardOpenOption/TRUNCATE_EXISTING
                  java.nio.file.StandardOpenOption/WRITE]))
    file))

(defn- report-fixture-write-edn! [root relative value]
  (report-fixture-write! root relative (str (pr-str value) "\n")))

(defn- report-fixture-sha256-text [text]
  (let [digest (doto (java.security.MessageDigest/getInstance "SHA-256")
                 (.update (.getBytes (str text) java.nio.charset.StandardCharsets/UTF_8)))]
    (apply str (map #(format "%02x" (bit-and (int %) 0xff))
                    (.digest digest)))))

(defn- report-fixture-output-identity [text]
  (let [bytes (.getBytes (str text) java.nio.charset.StandardCharsets/UTF_8)]
    {:utf8-bytes (alength bytes)
     :sha256 (report-fixture-sha256-text text)}))

(defn- report-fixture-checksum-path [root file]
  (str "./"
       (str/replace
        (str (.relativize (.toPath root) (.toPath file)))
        #"\\"
        "/")))

(defn- report-fixture-write-checksums! [root]
  (let [checksum-path (.getCanonicalPath (io/file root "SHA256SUMS"))
        lines (->> (file-seq root)
                   (filter #(.isFile ^java.io.File %))
                   (remove #(= checksum-path (.getCanonicalPath ^java.io.File %)))
                   (map (fn [file]
                          (str (public-adapter-sha256-file file)
                               "  "
                               (report-fixture-checksum-path root file))))
                   sort)]
    (report-fixture-write! root "SHA256SUMS" (str (str/join "\n" lines) "\n"))))

(defn- report-fixture-snapshot [root]
  (into {}
        (map (fn [file]
               [(.getCanonicalPath ^java.io.File file)
                (vec (java.nio.file.Files/readAllBytes (.toPath file)))]))
        (filter #(.isFile ^java.io.File %)
                (file-seq root))))

(defn- report-fixture-call-error [thunk]
  (try
    (thunk)
    nil
    (catch Throwable error
      error)))

(defn- report-fixture-logical-path [root file]
  (str "target/ci/"
       (str/replace
        (str (.relativize (.toPath root) (.toPath file)))
        #"\\"
        "/")))

(defn- report-fixture-record-metadata [root file phase ordinal]
  {:path (report-fixture-logical-path root file)
   :phase phase
   :ordinal ordinal
   :bytes (.length ^java.io.File file)
   :sha256 (public-adapter-sha256-file file)})

(defn- report-fixture-manifest [root directory status records]
  {:schema report-diagnostic-schema
   :authority :diagnostic
   :authoritative? false
   :status status
   :directory (report-fixture-logical-path root directory)
   :records records})

(defn- report-fixture-marker-text [marker]
  (let [tail (pr-str (dissoc marker :marker))]
    (str "{:marker \"ci-public-release-subset\" " (subs tail 1))))

(defn- report-fixture!
  ([] (report-fixture! {}))
  ([options]
   (let [root (report-fixture-root!)
         indexes? (get options :indexes? true)
         final-index? (and indexes? (get options :final-index? true))
         missing-result? (get options :missing-result? false)
         assessment-status (get options :assessment-status :failed)
         exit-code (get options :exit-code 1)
         commit (apply str (repeat 40 "1"))
         receipt-commit (get options :receipt-commit commit)
         tree (apply str (repeat 40 "2"))
         run-id (get options :run-id "424242")
         run-attempt "3"
         run-url (get options
                      :run-url
                      "https://github.com/burn2delete/uniform/actions/runs/424242")
         directory (io/file root "p18-public-test-artifacts/run-synthetic")
         accepted-relative "p18-public-test-artifacts/run-synthetic/accepted-fixture-0001-record.edn"
         rejected-relative "p18-public-test-artifacts/run-synthetic/rejected-fixture-0002-record.edn"
         partial-one-relative "p18-public-test-artifacts/run-synthetic/partial-manifest-0001.edn"
         partial-two-relative "p18-public-test-artifacts/run-synthetic/partial-manifest-0002.edn"
         final-relative "p18-public-test-artifacts/run-synthetic/manifest-0003.edn"
         accepted-out (apply str (repeat 96 "accepted stdout \u03a9\u2713\n"))
         accepted-err (apply str (repeat 96 "accepted stderr \u03bb\n"))
         run-out (str accepted-out "run-only \u00e9\n")
         run-err (str accepted-err "run stderr \u03b4\n")
         compile-out (str accepted-out "compile-only \u03bb\n")
         compile-err (str accepted-err "compile stderr \u03a9\n")
         executable-out (str accepted-out "executable-only \u03c0\n")
         executable-err (str accepted-err "executable stderr \u03b4\n")
         rejected-out (apply str (repeat 96 "rejected stdout \u2713\n"))
         rejected-err (apply str (repeat 96 "rejected stderr \u00e4\n"))
         accepted (cond-> {:fixture "examples/\u03c0.uform"
                           :expected-stdout "accepted \u2713\n"
                           :check-result {:exit 0 :out accepted-out :err accepted-err}
                           :run-result {:exit 0 :out run-out :err run-err}
                           :compile-result {:exit 0 :out compile-out :err compile-err}
                           :executable-result {:exit 0
                                               :out executable-out
                                               :err executable-err}}
                    missing-result? (dissoc :compile-result))
         rejected {:fixture "fixtures/rejected/\u03bb.qst"
                   :command :check
                   :expected-diagnostic "P18REPORT"
                   :result {:exit 1 :out rejected-out :err rejected-err}}
         accepted-file (report-fixture-write-edn!
                        root accepted-relative
                        {:schema report-diagnostic-schema
                         :authority :diagnostic
                         :authoritative? false
                         :phase :accepted-fixture
                         :ordinal 1
                         :record accepted})
         rejected-file (report-fixture-write-edn!
                        root rejected-relative
                        {:schema report-diagnostic-schema
                         :authority :diagnostic
                         :authoritative? false
                         :phase :rejected-fixture
                         :ordinal 2
                         :record rejected})
         accepted-metadata (report-fixture-record-metadata root accepted-file
                                                           :accepted-fixture
                                                           1)
         rejected-metadata (report-fixture-record-metadata root rejected-file
                                                           :rejected-fixture
                                                           2)
         partial-one (report-fixture-manifest root directory :partial [accepted-metadata])
         partial-two (report-fixture-manifest root directory :partial
                                              [accepted-metadata rejected-metadata])
         final (report-fixture-manifest root directory :final
                                        [accepted-metadata rejected-metadata])
         partial-one-file (when indexes?
                            (report-fixture-write-edn! root partial-one-relative partial-one))
         partial-two-file (when indexes?
                            (report-fixture-write-edn! root partial-two-relative partial-two))
         final-file (when final-index?
                      (report-fixture-write-edn! root final-relative final))
         receipt {:id "public-release-subset"
                  :argv ["clojure" "-X:dev-test" "ci.public-release-subset/run!"]
                  :timeout-seconds 900
                  :started-ms 1700000000000
                  :status assessment-status
                  :commit receipt-commit
                  :run-id run-id
                  :run-attempt run-attempt
                  :stdin-path nil
                  :finished-ms 1700000004321
                  :exit-code exit-code}
         marker (fn [phase edge monotonic-ns data]
                  (merge {:marker "ci-public-release-subset"
                          :phase phase
                          :edge edge
                          :monotonic-ns monotonic-ns}
                         data))
         markers (vec
                  (concat
                   [(marker :runtime-resolution :enter 1 {})
                    (marker :runtime-resolution :return 2 {})
                    (marker :accepted-fixture :enter 3
                            {:fixture (:fixture accepted)})
                    (marker :accepted-fixture :return 4
                            {:fixture (:fixture accepted)})
                    (marker :accepted-fixture :diagnostic-captured 5
                            accepted-metadata)
                    (marker :rejected-fixture :enter 6
                            {:fixture (:fixture rejected)})
                    (marker :rejected-fixture :return 7
                            {:fixture (:fixture rejected)})
                    (marker :rejected-fixture :diagnostic-captured 8
                            rejected-metadata)]
                   (when indexes?
                     (concat
                      [(marker :diagnostic-capture :manifest-written 9
                               {:path (report-fixture-logical-path root partial-one-file)
                                :status :partial
                                :bytes (.length ^java.io.File partial-one-file)
                                :sha256 (public-adapter-sha256-file partial-one-file)})
                       (marker :diagnostic-capture :manifest-written 10
                               {:path (report-fixture-logical-path root partial-two-file)
                                :status :partial
                                :bytes (.length ^java.io.File partial-two-file)
                                :sha256 (public-adapter-sha256-file partial-two-file)})]
                      (when final-index?
                        [(marker :diagnostic-capture :manifest-written 11
                                 {:path (report-fixture-logical-path root final-file)
                                  :status :final
                                  :bytes (.length ^java.io.File final-file)
                                  :sha256 (public-adapter-sha256-file final-file)})])))))]
     (report-fixture-write! root "checkout.txt" (str commit "\n" tree "\n"))
     (report-fixture-write! root "run-url.txt" (str run-url "\n"))
     (report-fixture-write-edn! root "public-release-subset.edn" receipt)
     (report-fixture-write!
      root
      "public-release-subset.log"
      (str "CI command public-release-subset started\n"
           (str/join "\n" (map report-fixture-marker-text markers))
           "\nCI command public-release-subset finished "
           (name assessment-status) " exit " exit-code "\n"))
     (report-fixture-write-checksums! root)
     {:root root
      :accepted accepted
      :rejected rejected
      :accepted-out accepted-out
      :accepted-err accepted-err
      :run-out run-out
      :run-err run-err
      :compile-out compile-out
      :compile-err compile-err
      :executable-out executable-out
      :executable-err executable-err
      :rejected-out rejected-out
      :rejected-err rejected-err
      :accepted-relative accepted-relative
      :rejected-relative rejected-relative
      :partial-one-relative partial-one-relative
      :partial-two-relative partial-two-relative
      :final-relative final-relative
      :accepted-file accepted-file
      :rejected-file rejected-file
      :partial-one-file partial-one-file
      :partial-two-file partial-two-file
      :final-file final-file
      :commit commit
      :tree tree
      :run-id run-id
      :run-attempt run-attempt
      :run-url run-url})))

(defn- macro-diagnostic-executed-row
  [id status exit-code commit run-id run-attempt]
  {:id id
   :status status
   :exit-code exit-code
   :timeout-seconds 900
   :started-ms 1700000000000
   :finished-ms (if (= :timeout status) 1700000900000 1700000004321)
   :argv ["clojure" "-M:dev-test" "--progress" "--namespace"
          "uniform.macro.pipeline-test"]
   :pid 4242
   :run-attempt run-attempt
   :commit commit
   :descendant-pids [4243]
   :run-id run-id
   :stdin-path nil})

(defn- macro-diagnostic-skipped-row
  [id reason selection]
  {:id id
   :status :skipped
   :reason reason
   :selection selection})

(defn- macro-diagnostic-progress-frame
  [phase edge namespace-name test-var]
  (array-map
   :schema :uniform/development-test-progress-v1
   :authority :non-authoritative
   :phase phase
   :edge edge
   :namespace namespace-name
   :test-var test-var))

(defn- macro-diagnostic-namespace-progress-frame
  [phase edge namespace-name]
  (array-map
   :schema :uniform/development-test-progress-v1
   :authority :non-authoritative
   :phase phase
   :edge edge
   :namespace namespace-name))

(defn- macro-diagnostic-progress-v2-frame
  [phase edge namespace-name test-var elapsed-ns]
  (assoc (macro-diagnostic-progress-frame phase edge namespace-name test-var)
         :schema :uniform/development-test-progress-v2
         :elapsed-ns elapsed-ns))

(defn- macro-diagnostic-namespace-progress-v2-frame
  [phase edge namespace-name elapsed-ns]
  (assoc (macro-diagnostic-namespace-progress-frame phase edge namespace-name)
         :schema :uniform/development-test-progress-v2
         :elapsed-ns elapsed-ns))

(defn- macro-diagnostic-progress-frames
  [namespace-name test-var]
  (let [phases [:macro-paired-context
                :macro-paired-expand
                :macro-paired-construct
                :macro-paired-bootstrap-expand
                :macro-paired-verify
                :macro-paired-lineage
                :macro-paired-context
                :macro-paired-expand
                :macro-paired-construct
                :macro-paired-bootstrap-expand
                :macro-paired-verify
                :macro-paired-lineage
                :macro-paired-compare]]
    (vec
     (concat
      [(macro-diagnostic-namespace-progress-frame :namespace-load :enter namespace-name)
       (macro-diagnostic-namespace-progress-frame :namespace-load :return namespace-name)]
      (mapcat (fn [phase]
                [(macro-diagnostic-progress-frame phase :enter namespace-name test-var)
                 (macro-diagnostic-progress-frame phase :return namespace-name test-var)])
              phases)))))

(defn- macro-diagnostic-log-text
  [frames]
  (str "unrelated JVM output\n"
       (str/join "\n" (map pr-str frames))
       (when (seq frames) "\n")
       "unrelated trailing output\n"))

(defn- macro-diagnostic-fixture!
  ([] (macro-diagnostic-fixture! {}))
  ([options]
   (let [root (report-fixture-root!)
         commit (or (:commit options) (apply str (repeat 40 "1")))
         tree (or (:tree options) (apply str (repeat 40 "2")))
         run-id (or (:run-id options) "43677018147")
         run-attempt (or (:run-attempt options) "1")
         run-url (or (:run-url options)
                     (str "https://github.com/burn2delete/uniform/actions/runs/"
                          run-id))
         namespace-name "uniform.macro.pipeline-test"
         test-var "uniform.macro.pipeline-test/real-paired-macro-expansion-retains-identities-provenance-and-output"
         rows (or (:rows options)
                  [(macro-diagnostic-executed-row "macro-pipeline-cohort"
                                                  :timeout 124 commit run-id run-attempt)
                   (macro-diagnostic-executed-row "macro-receipt-controls"
                                                  :passed 0 commit run-id run-attempt)
                   (macro-diagnostic-executed-row "macro-bootstrap-compatibility"
                                                  :passed 0 commit run-id run-attempt)])
         summary-shape (or (:summary-shape options) :vector)
         selection (or (:selection options)
                       {:kind :selected
                        :reason :unaffected-stage
                        :paths []})
         summary (if (= :map summary-shape)
                   {:mode "macro" :selection selection :results (vec rows)}
                   (vec rows))
         progress (or (:progress-by-id options) {})
         default-frames (macro-diagnostic-progress-frames namespace-name test-var)]
     (report-fixture-write! root "checkout.txt" (str commit "\n" tree "\n"))
     (report-fixture-write! root "run-url.txt" (str run-url "\n"))
     (report-fixture-write-edn! root "macro-summary.edn" summary)
     (doseq [row rows
             :when (not= :skipped (:status row))]
       (let [id (:id row)
             frames (if (contains? progress id)
                      (get progress id)
                      default-frames)]
         (report-fixture-write-edn! root (str id ".edn") row)
         (report-fixture-write! root (str id ".log")
                                (macro-diagnostic-log-text frames))))
     (report-fixture-write-checksums! root)
     {:root root
      :commit commit
      :tree tree
      :run-id run-id
      :run-attempt run-attempt
      :run-url run-url
      :rows (vec rows)
      :summary summary
      :namespace namespace-name
      :test-var test-var
      :full-progress default-frames})))

(defn- macro-diagnostic-report-rows
  [report]
  (:results report))

(defn- macro-diagnostic-report-progress-frames
  [report]
  (get-in report [:progress :progress-frames]))

(defn- macro-diagnostic-report-paired-frames
  [report]
  (get-in report [:progress :macro-paired-frames]))

(defn- macro-diagnostic-report-call-error
  [thunk]
  (report-fixture-call-error thunk))

(defn- macro-diagnostic-report-contains-key?
  [value key]
  (cond
    (map? value) (or (contains? value key)
                     (some #(macro-diagnostic-report-contains-key? (val %) key) value))
    (coll? value) (some #(macro-diagnostic-report-contains-key? % key) value)
    :else false))

(defn- report-record-for-phase [report phase]
  (some #(when (= phase (:phase %)) %) (:records report)))

(defn- report-read-one-form [text]
  (with-open [reader (java.io.PushbackReader.
                      (java.io.StringReader. (str text)))]
    (binding [*read-eval* false]
      [(read {:eof ::report-eof} reader)
       (read {:eof ::report-eof} reader)])))

(deftest contracts-include-the-complete-native-tooling-and-ownership-namespaces
  (let [commands (ci/commands-for-selection "contracts" {:kind :full})]
    (is (= (conj expected-contract-command-ids "jvm-backend-regression")
           (mapv first commands)))
    (doseq [[command [label namespace path]]
            (map vector (drop 4 commands)
                 [["tooling-native-validation" "uniform.tooling.pipeline-test"
                   "bootstrap/clojure/test/uniform/tooling/pipeline_test.clj"]
                  ["ownership-native-validation" "uniform.ownership.pipeline-test"
                   "bootstrap/clojure/test/uniform/ownership/pipeline_test.clj"]])]
      (let [[id timeout argv] command
            source-vars (binding [*read-eval* false] (source-deftest-names path))]
        (is (= label id))
        (is (= 180 timeout))
        (is (= (ci/command "2g" "-M:dev-test" "--progress" "--namespace" namespace) argv))
        (is (seq source-vars))
        (is (= source-vars (selected-names-in-namespace argv source-vars namespace)))
        (is (empty? (selected-names-in-namespace (vec (drop-last 2 argv)) source-vars namespace)))
        (is (empty? (selected-names-in-namespace
                     (assoc argv (dec (count argv)) "uniform.mir.pipeline-test") source-vars namespace)))))))

(deftest public-release-command-is-separate-from-ordinary-contracts
  (let [change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        selections [nil
                    {:kind :full :reason :non-pull-request :paths []}
                    {:kind :full :reason :unknown-or-cross-stage-path
                     :paths ["unknown/new-owner.clj"]}
                    {:kind :full :reason :path-discovery-failed
                     :paths [] :selection-error "discovery failed"}
                    (ci/stage-selection
                     (mapv change ["tools/advance/README.md"
                                   "tools/advance/src/advance/main.clj"
                                   "tools/advance/test/advance/main_test.clj"]))
                    (ci/stage-selection [(change "tools/ci/lint.clj")])]
        stage-paths ["bootstrap/clojure/src/uniform/reader.clj"
                     "language/compiler/src/uniform/macro.uform"
                     "bootstrap/clojure/src/uniform/resolution.clj"
                     "language/compiler/src/uniform/checked_core.uform"]
        public-command (fn [selection]
                         (let [commands (vec (ci/commands-for-selection "public-release" selection))]
                           (is (= ["public-release-subset"] (mapv first commands)))
                           (is (= [["public-release-subset" 900
                                    (ci/command "2g" "-X:dev-test"
                                                "ci.public-release-subset/run!")]]
                                  commands))))]
    (is (not (contains? ci/semantic-modes "public-release")))
    (is (not-any? #(str/starts-with? % "public-release=")
                  (ci/selection-output-lines nil)))
    (is (not (str/includes? (slurp ".github/workflows/ci.yml") "public-release")))
    (public-command {:kind :docs-only :reason :known-documentation-only
                     :paths ["README.md"]})
    (doseq [selection selections]
      (is (= (cond-> expected-contract-command-ids
               (not= :selected (:kind selection)) (conj "jvm-backend-regression"))
             (mapv first (ci/commands-for-selection "contracts" selection))))
      (public-command selection))
    (doseq [path stage-paths]
      (let [selection (ci/stage-selection [(change path)])]
        (is (= :selected (:kind selection)) path)
        (is (= :affected-stage (:reason selection)) path)
        (is (= expected-contract-command-ids
               (mapv first (ci/commands-for-selection "contracts" selection))) path)
        (public-command selection)))))

(deftest contracts-omit-public-subset-for-narrow-exclusions
  (let [change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        docs-only {:kind :docs-only :reason :known-documentation-only
                   :paths ["README.md"]}
        advance (ci/stage-selection
                 (mapv change ["tools/advance/README.md"
                               "tools/advance/src/advance/main.clj"
                               "tools/advance/test/advance/main_test.clj"]))
        lint-tooling (ci/stage-selection [(change "tools/ci/lint.clj")])]
    (doseq [[label expected-kind selection expected-ids]
            [["docs-only" :docs-only docs-only
              ["docs" "roadmap" "roadmap-negative-controls"]]
             ["advance-status-only" :selected advance expected-contract-command-ids]
             ["lint-tooling-only" :selected lint-tooling expected-contract-command-ids]]]
      (is (= expected-kind (:kind selection)) label)
      (is (contains? #{:known-documentation-only :advance-status-only :lint-tooling-only}
                     (:reason selection)) label)
      (is (= expected-ids
             (mapv first (ci/commands-for-selection "contracts" selection))) label)
      (is (not-any? #(= "public-release-subset" (first %))
                    (ci/commands-for-selection "contracts" selection)) label))))

(deftest public-adapter-defers-runtime-resolution-and-delegates-exact-argv-once
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        resolver (public-adapter-var "resolve-runtime-vars")
        exit-var (public-adapter-var "exit!")
        resolver-calls (atom 0)
        exits (atom [])
        runner-results (with-redefs-fn
                         {#'public-adapter-artifact-dir "original-p18-artifact-dir"
                          resolver (fn [] (swap! resolver-calls inc) {})
                          (public-adapter-var "run-with-runtime!") (fn [_] 0)
                          exit-var (fn [code] (swap! exits conj code))}
                         (fn [] [(public/run! nil) (public/run! {}) (public/run!)]))]
    (is (= [0 0 0] runner-results))
    (is (= [0 0 0] @exits))
    (is (= 3 @resolver-calls))
    (reset! public-adapter-events [])
    (let [result (run-with-runtime (public-adapter-runtime
                                    #'public-adapter-capture-runner))]
      (is (= :runner-return result))
      (is (= [[:runner "target/ci/p18-public-test-artifacts"
               ["--progress"
                "--namespace" "uniform.bootstrap-test"
                "--exact" "p18-public-test-command-runs-current-public-subset"]]]
             @public-adapter-events)))))

(deftest public-adapter-isolates-artifacts-and-restores-on-return-or-throw
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        original-vars [#'public-adapter-artifact-dir
                       #'public-adapter-shell-run
                       #'public-adapter-t02-package
                       #'public-adapter-t04-sweep
                       #'public-adapter-accepted-record
                       #'public-adapter-rejected-record]
        originals (mapv var-get original-vars)
        flushes (atom 0)
        writer (public-adapter-error-writer flushes)
        assert-monotonic-markers!
        (fn [output]
          (let [markers (->> (str/split-lines (str output))
                             (remove str/blank?)
                             (mapv edn/read-string))]
            (is (seq markers))
            (is (every? #(integer? (:monotonic-ns %)) markers))
            (when (seq markers)
              (is (apply <= (mapv :monotonic-ns markers))))))]
    (reset! public-adapter-events [])
    (reset! public-adapter-throw? false)
    (let [result (binding [*err* writer]
                   (run-with-runtime (public-adapter-runtime
                                      #'public-adapter-exercising-runner)))]
      (is (= 0 result))
      (is (some #(and (= :runner (first %))
                      (= "target/ci/p18-public-test-artifacts" (second %)))
                @public-adapter-events))
      (is (some #(= [:returns {:exit 0} :t02-return :t04-return
                     :accepted-return :rejected-return]
                    %)
                @public-adapter-events))
      (is (= "original-p18-artifact-dir" (public-adapter-current-artifact-dir)))
      (is (= originals (mapv var-get original-vars)))
      (is (pos? @flushes))
      (doseq [phase [:p18-shell-run :t02-package :t04-sweep
                     :accepted-fixture :rejected-fixture]]
        (is (str/includes? (str writer) (str ":phase " phase)) phase))
      (is (str/includes? (str writer) ":edge :return"))
      (assert-monotonic-markers! writer))
    (let [failure (ex-info "fixture wrapper failure" {:phase :t04})
          throw-flushes (atom 0)
          throw-writer (public-adapter-error-writer throw-flushes)]
      (reset! public-adapter-events [])
      (reset! public-adapter-failure failure)
      (reset! public-adapter-throw? true)
      (let [caught (try
                     (binding [*err* throw-writer]
                       (run-with-runtime (public-adapter-runtime
                                          #'public-adapter-exercising-runner)))
                     nil
                     (catch Throwable error error))]
        (is (identical? failure caught))
        (is (= "original-p18-artifact-dir" (public-adapter-current-artifact-dir)))
        (is (= originals (mapv var-get original-vars)))
        (is (pos? @throw-flushes))
        (is (str/includes? (str throw-writer) ":phase :t04-sweep"))
        (is (str/includes? (str throw-writer) ":edge :throw"))
        (assert-monotonic-markers! throw-writer)))
    (reset! public-adapter-throw? false)))

(deftest public-adapter-rejects-unknown-options-before-heavy-load-and-propagates-nonzero-exit
  (let [resolver (public-adapter-var "resolve-runtime-vars")
        run-with-runtime (public-adapter-var "run-with-runtime!")
        exit-var (public-adapter-var "exit!")
        resolver-calls (atom 0)
        exits (atom [])
        unknown-error (try
                        (with-redefs-fn
                          {resolver (fn [] (swap! resolver-calls inc) {})}
                          (fn [] (public/run! {:unexpected-option true})))
                        nil
                        (catch Throwable error error))
        nonmap-error (try
                       (with-redefs-fn
                         {resolver (fn [] (swap! resolver-calls inc) {})}
                         (fn [] (public/run! [:unexpected-option])))
                       nil
                       (catch Throwable error error))]
    (is (instance? clojure.lang.ExceptionInfo unknown-error))
    (is (instance? clojure.lang.ExceptionInfo nonmap-error))
    (is (zero? @resolver-calls))
    (let [result (with-redefs-fn
                   {resolver (fn [] (swap! resolver-calls inc) {:runtime :fake})
                    run-with-runtime (fn [_] 9)
                    exit-var (fn [code] (swap! exits conj code))}
                   (fn [] (public/run! {})))]
      (is (= 9 result))
      (is (= [9] @exits))
      (is (= 1 @resolver-calls)))
    (let [invalid-error (with-redefs-fn
                          {resolver (fn [] {:runtime :fake})
                           run-with-runtime (fn [_] :not-an-exit)
                           exit-var (fn [code] (swap! exits conj code))}
                          (fn []
                            (try
                              (public/run! {})
                              nil
                              (catch Throwable error error))))]
      (is (instance? clojure.lang.ExceptionInfo invalid-error))
      (is (= [9] @exits)))))

(deftest public-adapter-retains-fixture-results-before-later-sweep-throw
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        accepted-out (str "h\u00e9llo \u2713\ncheck \u03a9\ncompile \u03bb\n"
                          (apply str (repeat 64 "accepted stdout \u03a9\n")))
        accepted-err (str "stdout \u03a9\nstderr \u03bb\n"
                          (apply str (repeat 64 "accepted stderr \u03bb\n")))
        rejected-out (apply str (repeat 64 "rejected stdout \u2713\n"))
        rejected-err (apply str (repeat 64 "rejected stderr \u00e9\n"))
        accepted {:fixture "examples/\u03c0.uform"
                  :expected-stdout "h\u00e9llo \u2713\n"
                  :check-result {:exit 0 :out accepted-out :err accepted-err}
                  :run-result {:exit 0 :out accepted-out :err accepted-err}
                  :compile-result {:exit 0 :out accepted-out :err accepted-err}
                  :executable-result {:exit 0 :out accepted-out :err accepted-err}}
        rejected {:fixture "bootstrap/clojure/fixtures/rejected/\u03bb.qst"
                  :command :check
                  :expected-diagnostic "P18\u0394"
                  :result {:exit 1 :out rejected-out :err rejected-err}}
        failure (ex-info "later public sweep failed" {:phase :t04-sweep})
        originals (mapv var-get [#'public-adapter-shell-run
                                 #'public-adapter-t02-package
                                 #'public-adapter-t04-sweep
                                 #'public-adapter-accepted-record
                                 #'public-adapter-rejected-record])
        before (public-adapter-artifact-snapshot)
        snapshots (atom [])
        caught (with-redefs-fn
                 {#'public-adapter-shell-run (fn [& _] {:exit 0})
                  #'public-adapter-t02-package (fn [& _] :t02-return)
                  #'public-adapter-t04-sweep (fn [& _] (throw failure))
                  #'public-adapter-accepted-record identity
                  #'public-adapter-rejected-record identity}
                 (fn []
                   (binding [*print-length* 1
                             *print-level* 1]
                     (try
                       (run-with-runtime
                        (public-adapter-runtime
                         (public-adapter-diagnostic-runner accepted rejected snapshots)))
                       nil
                       (catch Throwable error error)))))
        files (public-adapter-new-files before)
        payloads (public-adapter-payloads files)
        [after-one after-two] @snapshots
        first-files (public-adapter-new-files-between before after-one)
        second-files (public-adapter-new-files-between after-one after-two)
        first-manifests (filter public-adapter-manifest-payload?
                                (public-adapter-payloads first-files))
        second-manifests (filter public-adapter-manifest-payload?
                                 (public-adapter-payloads second-files))]
    (is (identical? failure caught))
    (is (= originals (mapv var-get [#'public-adapter-shell-run
                                    #'public-adapter-t02-package
                                    #'public-adapter-t04-sweep
                                    #'public-adapter-accepted-record
                                    #'public-adapter-rejected-record])))
    (is (= public/public-test-argv
           ["--progress" "--namespace" "uniform.bootstrap-test"
            "--exact" "p18-public-test-command-runs-current-public-subset"]))
    (is (= 2 (count @snapshots)))
    (is (= 1 (count first-manifests)))
    (is (= 1 (count second-manifests)))
    (is (= :partial (:status (:value (first first-manifests)))))
    (is (= :partial (:status (:value (first second-manifests)))))
    (is (= [:accepted-fixture]
           (mapv :phase (get-in (first first-manifests) [:value :records]))))
    (is (= [:accepted-fixture :rejected-fixture]
           (mapv :phase (get-in (first second-manifests) [:value :records]))))
    (is (seq files))
    (is (some public-adapter-diagnostic-payload? payloads))
    (is (public-adapter-payload-contains? payloads accepted))
    (is (public-adapter-payload-contains? payloads rejected))
    (is (public-adapter-payload-contains? payloads :accepted-fixture))
    (is (public-adapter-payload-contains? payloads :rejected-fixture))
    (doseq [value ["h\u00e9llo \u2713\n" accepted-out accepted-err
                   rejected-out rejected-err 0 1]]
      (is (public-adapter-payload-contains? payloads value) (pr-str value)))
    (let [record-payloads (filter public-adapter-record-payload? payloads)
          manifest-payloads (filter public-adapter-manifest-payload? payloads)]
      (is (= 2 (count record-payloads)))
      (is (some #(= accepted (get-in % [:value :record])) record-payloads))
      (is (some #(= rejected (get-in % [:value :record])) record-payloads))
      (is (seq manifest-payloads))
      (doseq [{:keys [value]} manifest-payloads
              {:keys [path bytes sha256]} (:records value)]
        (let [file (public-adapter-file-for-path files path)]
          (is (some? file) (str "manifest record path missing: " path))
          (when file
            (is (= bytes (.length ^java.io.File file)))
            (is (= sha256 (public-adapter-sha256-file file)))))))))

(deftest public-adapter-uses-fresh-diagnostic-files-for-each-invocation
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        accepted {:fixture "examples/repeat.uform"
                  :expected-stdout "repeat \u2713\n"
                  :check-result {:exit 0 :out "check-1\n" :err ""}}
        rejected {:fixture "fixtures/rejected/repeat.qst"
                  :command :check
                  :expected-diagnostic "P18R"
                  :result {:exit 1 :out "reject-1\n" :err "reject-err \u03a9\n"}}
        invoke! (fn []
                  (with-redefs-fn
                    {#'public-adapter-shell-run (fn [& _] {:exit 0})
                     #'public-adapter-t02-package (fn [& _] :t02-return)
                     #'public-adapter-t04-sweep (fn [& _] :t04-return)
                     #'public-adapter-accepted-record identity
                     #'public-adapter-rejected-record identity}
                    (fn []
                      (run-with-runtime
                       (public-adapter-runtime
                        (public-adapter-diagnostic-runner accepted rejected))))))
        before (public-adapter-artifact-snapshot)
        first-result (invoke!)
        after-first (public-adapter-artifact-snapshot)
        first-files (public-adapter-new-files before)
        first-text (into {} (map (fn [[path file]] [path (slurp file)])) first-files)
        second-result (invoke!)
        after-second (public-adapter-artifact-snapshot)
        second-files (public-adapter-new-files after-first)
        first-payloads (public-adapter-payloads first-files)
        second-payloads (public-adapter-payloads second-files)
        first-paths (set (keys first-files))
        second-paths (set (keys second-files))]
    (is (= first-result second-result))
    (is (seq first-files))
    (is (seq second-files))
    (is (some public-adapter-diagnostic-payload? first-payloads))
    (is (some public-adapter-diagnostic-payload? second-payloads))
    (is (empty? (set/intersection first-paths second-paths)))
    (is (= first-text
           (into {} (map (fn [[path file]] [path (slurp file)]))
                 (select-keys after-second first-paths))))
    (is (public-adapter-payload-contains? first-payloads accepted))
    (is (public-adapter-payload-contains? second-payloads accepted))
    (is (public-adapter-payload-contains? first-payloads rejected))
    (is (public-adapter-payload-contains? second-payloads rejected))
    (doseq [payloads [first-payloads second-payloads]]
      (is (some #(and (str/includes? (:text %) ":sha256")
                      (re-find #"(?i)[0-9a-f]{64}" (:text %)))
                payloads)))
    (is (= (set (keys after-second))
           (set (keys (public-adapter-artifact-snapshot)))))))

(deftest public-adapter-writes-fresh-prefix-manifests-before-runner-progresses
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        accepted {:fixture "examples/prefix.uform"
                  :expected-stdout "prefix \u2713\n"
                  :check-result {:exit 0 :out "check\n" :err ""}}
        rejected {:fixture "fixtures/rejected/prefix.qst"
                  :command :check
                  :expected-diagnostic "P18PREFIX"
                  :result {:exit 1 :out "reject\n" :err "reject-err\n"}}
        before (public-adapter-artifact-snapshot)
        snapshots (atom [])
        prefix-texts (atom [])
        runner (fn [argv]
                 (let [accepted-result (public-adapter-accepted-record accepted)
                       after-one (public-adapter-artifact-snapshot)]
                   (swap! snapshots conj after-one)
                   (swap! prefix-texts conj
                          (into {} (map (fn [[path file]] [path (slurp file)]))
                                (public-adapter-new-files-between before after-one)))
                   (let [rejected-result (public-adapter-rejected-record rejected)
                         after-two (public-adapter-artifact-snapshot)
                         sweep-result (public-adapter-t04-sweep {:fixture "after-prefix"})]
                     (swap! snapshots conj after-two)
                     (swap! prefix-texts conj
                            (into {} (map (fn [[path file]] [path (slurp file)]))
                                  (public-adapter-new-files-between before after-two)))
                     {:argv (vec argv)
                      :accepted accepted-result
                      :rejected rejected-result
                      :sweep sweep-result})))
        result (with-redefs-fn
                 {#'public-adapter-shell-run (fn [& _] {:exit 0})
                  #'public-adapter-t02-package (fn [& _] :t02-return)
                  #'public-adapter-t04-sweep (fn [& _] :t04-return)
                  #'public-adapter-accepted-record identity
                  #'public-adapter-rejected-record identity}
                 (fn []
                   (run-with-runtime (public-adapter-runtime runner))))
        [after-one after-two] @snapshots
        after-run (public-adapter-artifact-snapshot)
        first-files (public-adapter-new-files-between before after-one)
        second-files (public-adapter-new-files-between after-one after-two)
        final-files (public-adapter-new-files-between after-two after-run)
        first-payloads (public-adapter-payloads first-files)
        second-payloads (public-adapter-payloads second-files)
        final-payloads (public-adapter-payloads final-files)
        first-manifests (filter public-adapter-manifest-payload? first-payloads)
        second-manifests (filter public-adapter-manifest-payload? second-payloads)
        final-manifests (filter public-adapter-manifest-payload? final-payloads)
        first-paths (set (keys first-files))
        second-paths (set (keys second-files))
        final-paths (set (keys final-files))]
    (is (= {:argv public/public-test-argv
            :accepted accepted
            :rejected rejected
            :sweep :t04-return}
           result))
    (is (= 2 (count @snapshots)))
    (is (= 1 (count first-manifests)))
    (is (= 1 (count second-manifests)))
    (is (seq final-manifests))
    (is (= :partial (:status (:value (first first-manifests)))))
    (is (= :partial (:status (:value (first second-manifests)))))
    (is (some #(= :final (:status (:value %))) final-manifests))
    (is (= [:accepted-fixture]
           (mapv :phase (get-in (first first-manifests) [:value :records]))))
    (is (= [:accepted-fixture :rejected-fixture]
           (mapv :phase (get-in (first second-manifests) [:value :records]))))
    (is (some #(= 2 (count (:records (:value %)))) final-manifests))
    (is (empty? (set/intersection first-paths second-paths)))
    (is (empty? (set/intersection first-paths final-paths)))
    (is (empty? (set/intersection second-paths final-paths)))
    (doseq [prefix @prefix-texts]
      (is (= prefix
             (into {} (map (fn [[path file]] [path (slurp file)]))
                   (select-keys after-run (keys prefix))))))))

(deftest public-adapter-capture-io-failure-is-visible-and-preserves-semantics
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        write-bytes-var (public-adapter-var "write-bytes!")
        accepted {:fixture "examples/io-failure.uform"
                  :expected-stdout "done \u03bb\n"
                  :check-result {:exit 0 :out "ok\n" :err ""}}
        rejected {:fixture "fixtures/rejected/io-failure.qst"
                  :command :check
                  :expected-diagnostic "P18IO"
                  :result {:exit 1 :out "out \u03a9\n" :err "err \u2713\n"}}
        calls (atom [])
        attempts (atom 0)
        original-argv public/public-test-argv
        original-values (mapv var-get [#'public-adapter-shell-run
                                       #'public-adapter-t02-package
                                       #'public-adapter-t04-sweep
                                       #'public-adapter-accepted-record
                                       #'public-adapter-rejected-record])
        writer (java.io.StringWriter.)
        successful-result
        (with-redefs-fn
          {#'public-adapter-shell-run (fn [& _] {:exit 0})
           #'public-adapter-t02-package (fn [& _] :t02-return)
           #'public-adapter-t04-sweep (fn [& _] (swap! calls conj :t04) :t04-return)
           #'public-adapter-accepted-record (fn [record] (swap! calls conj :accepted) record)
           #'public-adapter-rejected-record (fn [record] (swap! calls conj :rejected) record)
           write-bytes-var (fn [& _]
                             (swap! attempts inc)
                             (throw (ex-info "simulated diagnostic capture I/O failure"
                                             {:attempt @attempts})))}
          (fn []
            (binding [*err* writer]
              (run-with-runtime
               (public-adapter-runtime
                (public-adapter-diagnostic-runner accepted rejected))))))
        thrown (ex-info "original sweep exception" {:phase :t04-sweep})
        throw-writer (java.io.StringWriter.)
        throw-attempts (atom 0)
        caught
        (with-redefs-fn
          {#'public-adapter-shell-run (fn [& _] {:exit 0})
           #'public-adapter-t02-package (fn [& _] :t02-return)
           #'public-adapter-t04-sweep (fn [& _] (throw thrown))
           #'public-adapter-accepted-record identity
           #'public-adapter-rejected-record identity
           write-bytes-var (fn [& _]
                             (swap! throw-attempts inc)
                             (throw (ex-info "simulated diagnostic capture I/O failure"
                                             {:attempt @throw-attempts})))}
          (fn []
            (binding [*err* throw-writer]
              (try
                (run-with-runtime
                 (public-adapter-runtime
                  (public-adapter-diagnostic-runner accepted rejected)))
                nil
                (catch Throwable error error)))))]
    (is (= {:argv public/public-test-argv
            :accepted accepted
            :rejected rejected
            :sweep :t04-return}
           successful-result))
    (is (= [:accepted :rejected :t04] @calls))
    (is (= 1 @attempts))
    (is (re-find #"(?is)(capture|diagnostic).*(throw|fail|error)"
                 (str writer)))
    (is (identical? thrown caught))
    (is (= 1 @throw-attempts))
    (is (re-find #"(?is)(capture|diagnostic).*(throw|fail|error)"
                 (str throw-writer)))
    (is (= original-argv public/public-test-argv))
    (is (= original-values
           (mapv var-get [#'public-adapter-shell-run
                          #'public-adapter-t02-package
                          #'public-adapter-t04-sweep
                          #'public-adapter-accepted-record
                          #'public-adapter-rejected-record])))))

(deftest public-adapter-manifest-io-failure-stops-later-capture-without-altering-results
  (let [run-with-runtime (public-adapter-var "run-with-runtime!")
        write-bytes-var (public-adapter-var "write-bytes!")
        original-write (var-get write-bytes-var)
        accepted {:fixture "examples/manifest-io.uform"
                  :expected-stdout "manifest \u03bb\n"
                  :check-result {:exit 0 :out "ok\n" :err ""}}
        rejected {:fixture "fixtures/rejected/manifest-io.qst"
                  :command :check
                  :expected-diagnostic "P18MANIFEST"
                  :result {:exit 1 :out "out \u03a9\n" :err "err \u2713\n"}}
        calls (atom [])
        attempts (atom 0)
        originals (mapv var-get [#'public-adapter-shell-run
                                 #'public-adapter-t02-package
                                 #'public-adapter-t04-sweep
                                 #'public-adapter-accepted-record
                                 #'public-adapter-rejected-record])
        writer (java.io.StringWriter.)
        successful-result
        (with-redefs-fn
          {#'public-adapter-shell-run (fn [& _] {:exit 0})
           #'public-adapter-t02-package (fn [& _] :t02-return)
           #'public-adapter-t04-sweep (fn [& _] (swap! calls conj :t04) :t04-return)
           #'public-adapter-accepted-record (fn [record] (swap! calls conj :accepted) record)
           #'public-adapter-rejected-record (fn [record] (swap! calls conj :rejected) record)
           write-bytes-var (fn [path bytes]
                             (if (= 2 (swap! attempts inc))
                               (throw (ex-info "simulated diagnostic manifest I/O failure"
                                               {:path (str path)}))
                               (original-write path bytes)))}
          (fn []
            (binding [*err* writer]
              (run-with-runtime
               (public-adapter-runtime
                (public-adapter-diagnostic-runner accepted rejected))))))
        thrown (ex-info "original manifest sweep exception" {:phase :t04-sweep})
        throw-attempts (atom 0)
        throw-writer (java.io.StringWriter.)
        caught
        (with-redefs-fn
          {#'public-adapter-shell-run (fn [& _] {:exit 0})
           #'public-adapter-t02-package (fn [& _] :t02-return)
           #'public-adapter-t04-sweep (fn [& _] (throw thrown))
           #'public-adapter-accepted-record identity
           #'public-adapter-rejected-record identity
           write-bytes-var (fn [path bytes]
                             (if (= 2 (swap! throw-attempts inc))
                               (throw (ex-info "simulated diagnostic manifest I/O failure"
                                               {:path (str path)}))
                               (original-write path bytes)))}
          (fn []
            (binding [*err* throw-writer]
              (try
                (run-with-runtime
                 (public-adapter-runtime
                  (public-adapter-diagnostic-runner accepted rejected)))
                nil
                (catch Throwable error error)))))]
    (is (= {:argv public/public-test-argv
            :accepted accepted
            :rejected rejected
            :sweep :t04-return}
           successful-result))
    (is (= [:accepted :rejected :t04] @calls))
    (is (= 2 @attempts))
    (is (str/includes? (str writer) ":diagnostic-capture-failed"))
    (is (str/includes? (str writer) ":diagnostic-capture-skipped"))
    (is (str/includes? (str writer) "simulated diagnostic manifest I/O failure"))
    (is (identical? thrown caught))
    (is (= 2 @throw-attempts))
    (is (str/includes? (str throw-writer) ":diagnostic-capture-failed"))
    (is (str/includes? (str throw-writer) ":diagnostic-capture-skipped"))
    (is (str/includes? (str throw-writer) "simulated diagnostic manifest I/O failure"))
    (is (= public/public-test-argv
           ["--progress" "--namespace" "uniform.bootstrap-test"
            "--exact" "p18-public-test-command-runs-current-public-subset"]))
    (is (= originals
           (mapv var-get [#'public-adapter-shell-run
                          #'public-adapter-t02-package
                          #'public-adapter-t04-sweep
                          #'public-adapter-accepted-record
                          #'public-adapter-rejected-record])))))

(deftest public-diagnostic-report-joins-valid-prefix-and-final-indexes
  (let [{:keys [root accepted rejected accepted-out accepted-err run-out run-err
                compile-out compile-err executable-out executable-err
                rejected-out rejected-err accepted-relative rejected-relative
                partial-one-relative partial-two-relative final-relative
                accepted-file rejected-file partial-one-file partial-two-file final-file
                commit tree run-id run-attempt run-url]}
        (report-fixture!)
        before (report-fixture-snapshot root)
        report (diagnostic-report/report (str root))
        after (report-fixture-snapshot root)
        accepted-report (report-record-for-phase report :accepted-fixture)
        rejected-report (report-record-for-phase report :rejected-fixture)
        manifests (:manifests report)
        observed (:observed report)]
    (is (= before after) "report must not mutate the extracted artifact")
    (is (= "uniform/ci-public-diagnostic-report-v1" (:schema report)))
    (is (= :diagnostic (:authority report)))
    (is (false? (:authoritative? report)))
    (is (= {:commit commit
            :tree tree
            :run-id run-id
            :run-url run-url
            :attempt run-attempt}
           (:recorded report)))
    (is (= {:status :failed
            :exit-code 1
            :timeout-seconds 900
            :elapsed-ms 4321}
           (:assessment report)))
    (is (= :final (:index-status report)))
    (is (= {:entered 2
            :return-markers 2
            :captured 2
            :indexed 2
            :partial-manifests 2
            :final-manifests 1}
           observed))
    (is (= 2 (count (:records report))))
    (is (= #{:accepted-fixture :rejected-fixture}
           (set (map :phase (:records report)))))
    (is (= (:fixture accepted) (:fixture accepted-report)))
    (is (= 1 (:ordinal accepted-report)))
    (is (set/subset? #{:check-result :run-result :compile-result :executable-result}
                     (set (:record-keys accepted-report))))
    (is (not (contains? accepted-report :record)))
    (is (= (:fixture rejected) (:fixture rejected-report)))
    (is (= 2 (:ordinal rejected-report)))
    (is (contains? (set (:record-keys rejected-report)) :result))
    (is (= {:path accepted-relative
            :bytes (.length ^java.io.File accepted-file)
            :sha256 (public-adapter-sha256-file accepted-file)}
           (:file accepted-report)))
    (is (= {:path rejected-relative
            :bytes (.length ^java.io.File rejected-file)
            :sha256 (public-adapter-sha256-file rejected-file)}
           (:file rejected-report)))
    (doseq [[result-key out-text err-text]
            [[:check-result accepted-out accepted-err]
             [:run-result run-out run-err]
             [:compile-result compile-out compile-err]
             [:executable-result executable-out executable-err]]]
      (let [result (get-in accepted-report [:results result-key])]
        (is (= #{:exit :out :err} (set (keys result))) result-key)
        (is (= 0 (:exit result)) result-key)
        (doseq [[stream text] [[:out out-text] [:err err-text]]]
          (let [identity (get result stream)]
            (is (= #{:record-path :field-path :utf8-bytes :sha256}
                   (set (keys identity)))
                [result-key stream])
            (is (= accepted-relative (:record-path identity))
                [result-key stream])
            (is (= [:record result-key stream] (:field-path identity))
                [result-key stream])
            (is (= (report-fixture-output-identity text)
                   (select-keys identity [:utf8-bytes :sha256]))
                [result-key stream])))))
    (let [result (get-in rejected-report [:results :result])]
      (is (= #{:exit :out :err} (set (keys result))))
      (is (= 1 (:exit result)))
      (doseq [[stream text] [[:out rejected-out] [:err rejected-err]]]
        (let [identity (get result stream)]
          (is (= #{:record-path :field-path :utf8-bytes :sha256}
                 (set (keys identity))) stream)
          (is (= rejected-relative (:record-path identity)) stream)
          (is (= [:record :result stream] (:field-path identity)) stream)
          (is (= (report-fixture-output-identity text)
                 (select-keys identity [:utf8-bytes :sha256])) stream))))
    (let [record-file-id (:file accepted-report)
          stdout-id (get-in accepted-report [:results :check-result :out])]
      (is (not= (:bytes record-file-id) (:utf8-bytes stdout-id)))
      (is (not= (:sha256 record-file-id) (:sha256 stdout-id))))
    (is (= #{:partial :final} (set (map :status manifests))))
    (is (= [1 2 2] (sort (map :record-count manifests))))
    (is (= #{partial-one-relative partial-two-relative final-relative}
           (set (map :path manifests))))
    (is (every? #(= #{:path :bytes :sha256} (set (keys (:file %)))) manifests))
    (is (= {:path partial-one-relative
            :bytes (.length ^java.io.File partial-one-file)
            :sha256 (public-adapter-sha256-file partial-one-file)}
           (:file (some #(when (= partial-one-relative (:path %)) %) manifests))))
    (is (= {:path partial-two-relative
            :bytes (.length ^java.io.File partial-two-file)
            :sha256 (public-adapter-sha256-file partial-two-file)}
           (:file (some #(when (= partial-two-relative (:path %)) %) manifests))))
    (is (= {:path final-relative
            :bytes (.length ^java.io.File final-file)
            :sha256 (public-adapter-sha256-file final-file)}
           (:file (some #(when (= final-relative (:path %)) %) manifests))))
    (is (map? (:inputs report)))
    (is (seq (get-in report [:inputs :files])))
    (is (re-matches #"[0-9a-f]{64}"
                    (get-in report [:inputs :checksums :file :sha256])))
    (is (every? #(re-matches #"[0-9a-f]{64}" (:sha256 %))
                (vals (get-in report [:inputs :files]))))
    (is (contains? (set (:nonclaims report))
                   :final-index-is-not-assessment-completion))
    (is (contains? (set (:nonclaims report))
                   :diagnostic-not-release-or-admission-authority))
    (is (= before (report-fixture-snapshot root)))))

(deftest public-diagnostic-report-retains-timeout-and-absent-index-state
  (let [{:keys [root]} (report-fixture! {:indexes? false
                                         :assessment-status :timeout
                                         :exit-code 124})
        report (diagnostic-report/report (str root))
        observed (:observed report)]
    (is (= :timeout (:status (:assessment report))))
    (is (= 124 (:exit-code (:assessment report))))
    (is (= 900 (:timeout-seconds (:assessment report))))
    (is (= :not-observed (:index-status report)))
    (is (empty? (:manifests report)))
    (is (= 2 (:entered observed)))
    (is (= 2 (:return-markers observed)))
    (is (= 2 (:captured observed)))
    (is (= :not-observed (:indexed observed)))
    (is (= 0 (:partial-manifests observed)))
    (is (= 0 (:final-manifests observed)))
    (is (= 2 (count (:records report))))
    (is (false? (:authoritative? report))))
  (let [{:keys [root]} (report-fixture! {:final-index? false})
        report (diagnostic-report/report (str root))
        observed (:observed report)]
    (is (= :partial (:index-status report)))
    (is (= 2 (:indexed observed)))
    (is (= 2 (:partial-manifests observed)))
    (is (= 0 (:final-manifests observed)))
    (is (= [:partial :partial] (mapv :status (:manifests report))))))

(deftest public-diagnostic-report-run-validates-exact-options-and-emits-one-edn
  (let [{:keys [root]} (report-fixture!)
        invalid-options [nil
                         {}
                         {:artifact-dir ""}
                         {:artifact-dir 42}
                         {:artifact-dir (str root) :unexpected true}]]
    (let [report-calls (atom 0)]
      (with-redefs [diagnostic-report/report
                    (fn [& _] (swap! report-calls inc) {})]
        (doseq [options invalid-options]
          (let [error (report-fixture-call-error
                       #(diagnostic-report/run! options))]
            (is (instance? Throwable error) (pr-str options)))))
      (is (zero? @report-calls) "invalid options must be rejected before artifact I/O"))
    (let [before (report-fixture-snapshot root)
          output (with-out-str
                   (diagnostic-report/run! {:artifact-dir (str root)}))
          [value trailing] (report-read-one-form output)]
      (is (map? value))
      (is (= ::report-eof trailing))
      (is (= (diagnostic-report/report (str root)) value))
      (is (= before (report-fixture-snapshot root))))))

(deftest public-diagnostic-report-rejects-tampered-confined-and-unsupported-inputs
  (let [{:keys [root accepted-relative]} (report-fixture!)]
    (report-fixture-write! root accepted-relative "tampered\n")
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"SHA256SUMS digest"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root]} (report-fixture!)
        checksums (slurp (io/file root "SHA256SUMS"))]
    (report-fixture-write! root "SHA256SUMS" (str checksums checksums))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"duplicate paths"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root final-relative]} (report-fixture!)
        manifest (edn/read-string (slurp (io/file root final-relative)))]
    (report-fixture-write-edn!
     root
     final-relative
     (assoc-in manifest [:records 0 :path] "../outside.edn"))
    (report-fixture-write-checksums! root)
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"traversal"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root accepted-file]} (report-fixture!)
        link (io/file root "p18-public-test-artifacts/run-synthetic/link.edn")]
    (java.nio.file.Files/createSymbolicLink
     (.toPath link)
     (.toPath accepted-file)
     (make-array java.nio.file.attribute.FileAttribute 0))
    (report-fixture-write-checksums! root)
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"symbolic link"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root accepted-relative]} (report-fixture!)]
    (report-fixture-write! root accepted-relative "{:malformed\n")
    (report-fixture-write-checksums! root)
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Malformed EDN"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root accepted-relative]} (report-fixture!)
        envelope (edn/read-string (slurp (io/file root accepted-relative)))]
    (report-fixture-write-edn!
     root
     accepted-relative
     (assoc envelope :schema "uniform/unsupported-diagnostic-v99"))
    (report-fixture-write-checksums! root)
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unsupported diagnostic record schema"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root]} (report-fixture! {:missing-result? true})]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"missing a required result"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root final-relative]} (report-fixture!)
        manifest (edn/read-string (slurp (io/file root final-relative)))
        old-hash (get-in manifest [:records 0 :sha256])
        wrong-hash (str (if (str/starts-with? old-hash "0") "1" "0")
                        (subs old-hash 1))]
    (report-fixture-write-edn!
     root
     final-relative
     (assoc-in manifest [:records 0 :sha256] wrong-hash))
    (report-fixture-write-checksums! root)
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"manifest record digest"
                          (diagnostic-report/report (str root)))))
  (let [{:keys [root partial-two-relative]} (report-fixture!)
        manifest (edn/read-string (slurp (io/file root partial-two-relative)))]
    (report-fixture-write-edn!
     root
     partial-two-relative
     (assoc-in manifest [:records 1 :ordinal] 3))
    (report-fixture-write-checksums! root)
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"contiguous returned prefix|ordinal"
                          (diagnostic-report/report (str root))))))

(deftest public-diagnostic-report-rejects-recorded-source-and-run-inconsistency
  (let [wrong-commit (apply str (repeat 40 "f"))
        {:keys [root]} (report-fixture! {:receipt-commit wrong-commit})
        error (report-fixture-call-error
               #(diagnostic-report/report (str root)))]
    (is (instance? Throwable error))
    (is (re-find #"commit disagrees" (.getMessage error))))
  (let [{:keys [root]} (report-fixture!
                        {:run-url "https://github.com/burn2delete/uniform/actions/runs/999999"})
        error (report-fixture-call-error
               #(diagnostic-report/report (str root)))]
    (is (instance? Throwable error))
    (is (re-find #"run-url.txt" (.getMessage error)))))

(deftest contracts-include-the-complete-native-wasm-namespace
  (let [[label timeout argv] (nth (ci/commands-for-selection "contracts" {:kind :full}) 6)
        namespace "uniform.backend.wasm.pipeline-test"
        source-vars (binding [*read-eval* false]
                      (source-deftest-names "bootstrap/clojure/test/uniform/backend/wasm/pipeline_test.clj"))]
    (is (= "wasm-native-validation" label))
    (is (= 180 timeout))
    (is (= (ci/command "2g" "-M:dev-test" "--progress" "--namespace" namespace) argv))
    (is (seq source-vars))
    (is (= source-vars (selected-names-in-namespace argv source-vars namespace)))
    (is (empty? (selected-names-in-namespace (vec (drop-last 2 argv)) source-vars namespace)))
    (is (empty? (selected-names-in-namespace
                 (assoc argv (dec (count argv)) "uniform.mir.pipeline-test") source-vars namespace)))))

(deftest contracts-include-the-complete-native-c-namespace
  (let [[label timeout argv] (nth (ci/commands-for-selection "contracts" {:kind :full}) 7)
        namespace "uniform.backend.c.pipeline-test"
        source-vars (binding [*read-eval* false]
                      (source-deftest-names "bootstrap/clojure/test/uniform/backend/c/pipeline_test.clj"))]
    (is (= "c-native-validation" label))
    (is (= 180 timeout))
    (is (= (ci/command "2g" "-M:dev-test" "--progress" "--namespace" namespace) argv))
    (is (seq source-vars))
    (is (= source-vars (selected-names-in-namespace argv source-vars namespace)))
    (is (empty? (selected-names-in-namespace (vec (drop-last 2 argv)) source-vars namespace)))
    (is (empty? (selected-names-in-namespace
                 (assoc argv (dec (count argv)) "uniform.mir.pipeline-test") source-vars namespace)))))

(deftest contracts-include-the-complete-native-runtime-effects-and-types-namespaces
  (doseq [[index expected-label namespace path]
          [[8 "runtime-native-validation" "uniform.runtime.pipeline-test"
            "bootstrap/clojure/test/uniform/runtime/pipeline_test.clj"]
           [9 "effects-native-validation" "uniform.effects.pipeline-test"
            "bootstrap/clojure/test/uniform/effects/pipeline_test.clj"]
           [10 "types-native-validation" "uniform.types.pipeline-test"
            "bootstrap/clojure/test/uniform/types/pipeline_test.clj"]]]
    (let [[label timeout argv] (nth (ci/commands-for-selection "contracts" {:kind :full}) index)
          source-vars (binding [*read-eval* false]
                        (source-deftest-names path))]
      (is (= expected-label label))
      (is (= 180 timeout))
      (is (= (ci/command "2g" "-M:dev-test" "--progress" "--namespace" namespace) argv))
      (is (seq source-vars))
      (is (= source-vars (selected-names-in-namespace argv source-vars namespace)))
      (is (empty? (selected-names-in-namespace (vec (drop-last 2 argv)) source-vars namespace)))
      (is (empty? (selected-names-in-namespace
                   (assoc argv (dec (count argv)) "uniform.mir.pipeline-test") source-vars namespace))))))

(deftest contracts-include-the-complete-c7-set-equality-routing-namespace
  (let [[label timeout argv] (some #(when (= "c7-set-equality-routing" (first %)) %)
                                   (ci/commands-for-selection "contracts" {:kind :full}))
        namespace "uniform.self-hosting.sh08-set-equality-routing-test"
        source-vars (binding [*read-eval* false]
                      (source-deftest-names "bootstrap/clojure/test/uniform/self_hosting/sh08_set_equality_routing_test.clj"))]
    (is (= "c7-set-equality-routing" label))
    (is (= 180 timeout))
    (is (= (ci/command "2g" "-M:dev-test" "--progress" "--namespace" namespace) argv))
    (is (seq source-vars))
    (is (= source-vars (selected-names-in-namespace argv source-vars namespace)))
    (is (empty? (selected-names-in-namespace (vec (drop-last 2 argv)) source-vars namespace)))
    (is (empty? (selected-names-in-namespace
                 (assoc argv (dec (count argv)) "uniform.types.pipeline-test") source-vars namespace)))))

(deftest checked-core-cohort-includes-the-complete-native-mir-namespace
  (let [change {:old-mode "100644" :new-mode "100644"
                :status "M" :path "language/compiler/src/uniform/checked_core.uform"}
        ordinary-selection (ci/stage-selection [change])
        ordinary-commands (ci/commands-for-selection "checked-core-runtime" ordinary-selection)
        mir-command (some #(when (= "mir-native-validation" (first %)) %) ordinary-commands)
        source-vars (into #{} (map :qualified-name)
                          (dev-test-source-records ['uniform.mir.pipeline-test]))
        selection (dev-test-command-selection (nth mir-command 2))]
    (is (seq source-vars))
    (is (:progress? selection))
    (is (= source-vars (set (:selected selection))))))

(deftest macro-children-preserve-complete-disjoint-source-selection
  (let [commands (ci/commands-for-selection "macro" {:kind :full})
        selections (mapv (fn [[id _ argv]] (assoc (dev-test-command-selection argv) :id id)) commands)
        compatibility 'uniform.bootstrap-compatibility.c4-test
        namespaces ['uniform.macro.pipeline-test 'uniform.macro.native-reports-test
                    'uniform.macro.owner-calls-test compatibility]
        expected (map :qualified-name (dev-test-source-records namespaces))
        compatibility-tests (into #{} (map :qualified-name) (dev-test-source-records [compatibility]))
        receipt-tests (set (:selected (some #(when (= "macro-receipt-controls" (:id %)) %) selections)))]
    (is (not-any? :fail-fast? selections))
    (is (every? (comp seq :selected) selections))
    (is (= (zipmap expected (repeat 1))
           (frequencies (mapcat :selected selections))))
    (is (= (into #{} (map #(str "uniform.macro.pipeline-test/" %)) ci/macro-receipt-test-vars)
           receipt-tests))
    (is (contains? receipt-tests
                   "uniform.macro.pipeline-test/artifact-forgeries-and-physical-provenance-drift-fail-verification"))
    (is (seq compatibility-tests))
    (is (= compatibility-tests
           (into #{} (mapcat :selected) (filter #(= [compatibility] (:namespaces %)) selections))))))

(deftest macro-child-failure-does-not-hide-later-evidence-or-become-success
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-macro-cohort-failure-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        expected-ids ["macro-pipeline-cohort" "macro-receipt-controls" "macro-bootstrap-compatibility"]]
    (try
      (doseq [[status exit-code] [[:failed 17] [:timeout 124] [:launch-error 125]]]
        (let [calls (atom [])]
          (with-redefs [ci/output (.getPath directory)
                        ci/pull-request-selection (constantly {:kind :full})
                        ci/execute!
                        (fn [id _timeout _argv]
                          (swap! calls conj id)
                          (if (= id (first expected-ids))
                            {:id id :status status :exit-code exit-code}
                            {:id id :status :passed :exit-code 0}))]
            (is (= 1 (ci/run-mode! "macro")) (str status)))
          (let [rows (edn/read-string (slurp (io/file directory "macro-summary.edn")))]
            (is (= expected-ids (mapv :id rows) @calls))
            (is (= [status :passed :passed] (mapv :status rows)))
            (is (= [exit-code 0 0] (mapv :exit-code rows))))))
      (finally (delete-fixture-tree! directory)))))

(deftest macro-diagnostic-report-preserves-full-order-later-child-and-safe-projection
  (let [fixture (macro-diagnostic-fixture!
                 {:progress-by-id {"macro-receipt-controls" []
                                   "macro-bootstrap-compatibility" []}})
        root (:root fixture)
        before (report-fixture-snapshot root)]
    (try
      (let [report (diagnostic-report/macro-report (str root))
            rows (macro-diagnostic-report-rows report)
            frames (macro-diagnostic-report-progress-frames report)]
        (is (= "uniform/ci-macro-diagnostic-report-v1" (:schema report)))
        (is (= :diagnostic (:authority report)))
        (is (false? (:authoritative? report)))
        (is (= {:commit (:commit fixture)
                :tree (:tree fixture)
                :run-id (:run-id fixture)
                :run-url (:run-url fixture)
                :attempt (:run-attempt fixture)}
               (:recorded report)))
        (is (= ["macro-pipeline-cohort"
                "macro-receipt-controls"
                "macro-bootstrap-compatibility"]
               (mapv :id rows)))
        (is (= [:timeout :passed :passed] (mapv :status rows)))
        (is (= [124 0 0] (mapv :exit-code rows)))
        (is (= 28 (count frames)))
        (is (= 26 (count (macro-diagnostic-report-paired-frames report))))
        (is (= :namespace-load (:phase (first frames))))
        (is (= :enter (:edge (first frames))))
        (is (= :namespace-load (:phase (second frames))))
        (is (= :return (:edge (second frames))))
        (is (not (contains? (first frames) :elapsed-ns)))
        (is (not (contains? (first frames) :test-var)))
        (is (not (contains? (first frames) :error-class)))
        (is (= :macro-paired-context
               (:phase (first (macro-diagnostic-report-paired-frames report)))))
        (is (= :macro-paired-compare
               (:phase (last (macro-diagnostic-report-paired-frames report)))))
        (is (= :return
               (:edge (last (macro-diagnostic-report-paired-frames report)))))
        (is (= (:namespace fixture)
               (:namespace (first (macro-diagnostic-report-paired-frames report)))))
        (is (= (:test-var fixture)
               (:test-var (first (macro-diagnostic-report-paired-frames report)))))
        (is (not (macro-diagnostic-report-contains-key? report :argv)))
        (is (not (macro-diagnostic-report-contains-key? report :pid)))
        (is (not (macro-diagnostic-report-contains-key? report :descendant-pids)))
        (is (not (macro-diagnostic-report-contains-key? report :stdin-path)))
        (is (= before (report-fixture-snapshot root))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-preserves-v2-progress-elapsed-values
  (let [namespace-name "uniform.macro.pipeline-test"
        test-var "uniform.macro.pipeline-test/real-paired-macro-expansion-retains-identities-provenance-and-output"
        frames [(macro-diagnostic-namespace-progress-v2-frame
                 :namespace-load :enter namespace-name 0)
                (macro-diagnostic-namespace-progress-v2-frame
                 :namespace-load :return namespace-name 4)
                (macro-diagnostic-progress-v2-frame
                 :macro-paired-context :enter namespace-name test-var 9)
                (macro-diagnostic-progress-v2-frame
                 :macro-paired-context :return namespace-name test-var 17)]
        fixture (macro-diagnostic-fixture!
                 {:progress-by-id {"macro-pipeline-cohort" frames
                                   "macro-receipt-controls" []
                                   "macro-bootstrap-compatibility" []}})
        root (:root fixture)]
    (try
      (let [report (diagnostic-report/macro-report (str root))
            observed (macro-diagnostic-report-progress-frames report)]
        (is (= [:uniform/development-test-progress-v2
                :uniform/development-test-progress-v2
                :uniform/development-test-progress-v2
                :uniform/development-test-progress-v2]
               (mapv :schema observed)))
        (is (= [0 4 9 17] (mapv :elapsed-ns observed)))
        (is (= [9 17]
               (mapv :elapsed-ns
                     (macro-diagnostic-report-paired-frames report))))
        (is (= 4 (get-in report [:progress :total-frames])))
        (is (= 2 (get-in report [:progress :macro-paired-count])))
        (is (= (last observed) (get-in report [:progress :last-observed])))
        (is (not (macro-diagnostic-report-contains-key? report :duration-ns))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-does-not-invent-v2-missing-return-duration-or-cause
  (let [namespace-name "uniform.macro.pipeline-test"
        test-var "uniform.macro.pipeline-test/real-paired-macro-expansion-retains-identities-provenance-and-output"
        frames [(macro-diagnostic-namespace-progress-v2-frame
                 :namespace-load :enter namespace-name 0)
                (macro-diagnostic-progress-v2-frame
                 :macro-paired-context :enter namespace-name test-var 13)]
        fixture (macro-diagnostic-fixture!
                 {:progress-by-id {"macro-pipeline-cohort" frames
                                   "macro-receipt-controls" []
                                   "macro-bootstrap-compatibility" []}})
        root (:root fixture)]
    (try
      (let [report (diagnostic-report/macro-report (str root))
            paired (macro-diagnostic-report-paired-frames report)]
        (is (= 1 (count paired)))
        (is (= :enter (:edge (last paired))))
        (is (= 13 (:elapsed-ns (last paired))))
        (is (= (last paired) (get-in report [:progress :last-observed])))
        (is (not (macro-diagnostic-report-contains-key? report :duration-ns)))
        (is (not (macro-diagnostic-report-contains-key? report :cause)))
        (is (some #{:missing-return-is-not-timing-or-cause}
                  (:nonclaims report))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-preserves-partial-selection-skips-without-fabricated-children
  (let [selection {:kind :docs-only :reason :docs-only-pr :paths ["README.md"]}
        skipped (macro-diagnostic-skipped-row "macro-docs-only-skip"
                                              :docs-only-pr
                                              :docs-only)
        fixture (macro-diagnostic-fixture! {:summary-shape :map
                                            :selection selection
                                            :rows [skipped]})
        root (:root fixture)
        before (report-fixture-snapshot root)]
    (try
      (let [report (diagnostic-report/macro-report (str root))
            rows (macro-diagnostic-report-rows report)
            recorded (:recorded report)
            frames (macro-diagnostic-report-progress-frames report)]
        (is (= {:mode "macro" :selection selection :results rows}
               (:summary report)))
        (is (= ["macro-docs-only-skip"] (mapv :id rows)))
        (is (= [:skipped] (mapv :status rows)))
        (is (= :docs-only-pr (:reason (first rows))))
        (is (= :not-observed (:attempt recorded)))
        (is (or (nil? frames) (empty? frames)))
        (is (not= :passed (:status report)))
        (is (not= true (:passed? report)))
        (is (not (macro-diagnostic-report-contains-key? report :argv)))
        (is (= before (report-fixture-snapshot root))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-retains-timeout-and-later-pass-without-completion-claim
  (let [namespace-name "uniform.macro.pipeline-test"
        test-var "uniform.macro.pipeline-test/real-paired-macro-expansion-retains-identities-provenance-and-output"
        full-frames (macro-diagnostic-progress-frames namespace-name test-var)
        partial-frames (vec (concat (take 2 full-frames)
                                    (take 17 (drop 2 full-frames))))
        fixture (macro-diagnostic-fixture!
                 {:progress-by-id {"macro-pipeline-cohort" partial-frames
                                   "macro-bootstrap-compatibility" []}})
        root (:root fixture)]
    (try
      (let [report (diagnostic-report/macro-report (str root))
            rows (macro-diagnostic-report-rows report)
            frames (macro-diagnostic-report-progress-frames report)]
        (is (= ["macro-pipeline-cohort"
                "macro-receipt-controls"
                "macro-bootstrap-compatibility"]
               (mapv :id rows)))
        (is (= [:timeout :passed :passed] (mapv :status rows)))
        (is (= [124 0 0] (mapv :exit-code rows)))
        (is (= 47 (count frames)))
        (is (= 43 (count (macro-diagnostic-report-paired-frames report))))
        (is (= :enter
               (:edge (first (macro-diagnostic-report-paired-frames report)))))
        (is (= :return
               (:edge (last (macro-diagnostic-report-paired-frames report)))))
        (let [partial-paired (filter #(= "macro-pipeline-cohort.log" (:path %))
                                     (macro-diagnostic-report-paired-frames report))]
          (is (= 17 (count partial-paired)))
          (is (= :macro-paired-construct (:phase (last partial-paired))))
          (is (= :enter (:edge (last partial-paired)))))
        (is (not= :passed (:status report)))
        (is (not= true (:completed? report)))
        (is (not= true (:passed? report)))
        (is (not= :passed (:status (:assessment report))))
        (is (some #{:progress-frames-are-non-authoritative}
                  (:nonclaims report)))
        (is (some #{:no-timeout-cause-or-performance-claim}
                  (:nonclaims report)))
        (is (some #{:diagnostic-not-main-or-ci-acceptance}
                  (:nonclaims report))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-run-macro-validates-exact-options-and-emits-one-edn
  (let [fixture (macro-diagnostic-fixture!)
        root (:root fixture)
        invalid-options [nil
                         {}
                         {:artifact-dir ""}
                         {:artifact-dir 42}
                         {:artifact-dir (str root) :unexpected true}]]
    (try
      (let [report-calls (atom 0)]
        (with-redefs [diagnostic-report/macro-report
                      (fn [& args]
                        (swap! report-calls inc)
                        {:args (vec args) :diagnostic-only true})]
          (doseq [options invalid-options]
            (is (instance? Throwable
                           (report-fixture-call-error
                            #(diagnostic-report/run-macro! options)))
                (pr-str options)))
          (is (zero? @report-calls))
          (let [result (atom nil)
                output (with-out-str
                         (reset! result
                                 (diagnostic-report/run-macro!
                                  {:artifact-dir (str root)})))
                [value trailing] (report-read-one-form output)]
            (is (= 0 @result))
            (is (= {:args [(str root)] :diagnostic-only true} value))
            (is (= ::report-eof trailing))
            (is (= 1 @report-calls)))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-rejects-integrity-confinement-and-malformed-inputs
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (report-fixture-write! root "macro-receipt-controls.log" "tampered\n")
      (is (instance? Throwable
                     (macro-diagnostic-report-call-error
                      #(diagnostic-report/macro-report (str root)))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (java.nio.file.Files/deleteIfExists
       (.toPath (io/file root "macro-receipt-controls.log")))
      (report-fixture-write-checksums! root)
      (is (instance? Throwable
                     (macro-diagnostic-report-call-error
                      #(diagnostic-report/macro-report (str root)))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [checksums (slurp (io/file root "SHA256SUMS"))]
        (report-fixture-write! root "SHA256SUMS" (str checksums checksums))
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [summary (edn/read-string (slurp (io/file root "macro-summary.edn")))]
        (report-fixture-write-edn!
         root
         "macro-summary.edn"
         (assoc-in summary [0 :id] "../outside"))
        (report-fixture-write-checksums! root)
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [receipt (edn/read-string
                     (slurp (io/file root "macro-pipeline-cohort.edn")))]
        (report-fixture-write-edn!
         root
         "macro-pipeline-cohort.edn"
         (update receipt :finished-ms inc))
        (report-fixture-write-checksums! root)
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [link (io/file root "escape.edn")]
        (java.nio.file.Files/createSymbolicLink
         (.toPath link)
         (.toPath (io/file root "macro-pipeline-cohort.edn"))
         (make-array java.nio.file.attribute.FileAttribute 0))
        (report-fixture-write-checksums! root)
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (report-fixture-write! root "macro-summary.edn" "[{:id\n")
      (report-fixture-write-checksums! root)
      (is (instance? Throwable
                     (macro-diagnostic-report-call-error
                      #(diagnostic-report/macro-report (str root)))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (java.nio.file.Files/write
       (.toPath (io/file root "checkout.txt"))
       (byte-array [(unchecked-byte 0xc3) (byte 0x28)])
       (into-array java.nio.file.OpenOption
                   [java.nio.file.StandardOpenOption/CREATE
                    java.nio.file.StandardOpenOption/TRUNCATE_EXISTING
                    java.nio.file.StandardOpenOption/WRITE]))
      (report-fixture-write-checksums! root)
      (is (instance? Throwable
                     (macro-diagnostic-report-call-error
                      #(diagnostic-report/macro-report (str root)))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [log (io/file root "macro-pipeline-cohort.log")]
        (report-fixture-write!
         root
         "macro-pipeline-cohort.log"
         (str (slurp log)
              "{:schema :uniform/development-test-progress-v1, "
              ":authority :non-authoritative, :phase :test-var, "
              ":edge :bogus, :namespace \"uniform.macro.pipeline-test\", "
              ":test-var \"uniform.macro.pipeline-test/x\"}\n"))
        (report-fixture-write-checksums! root)
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-rejects-recorded-source-run-attempt-and-progress-inconsistency
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (report-fixture-write!
       root
       "checkout.txt"
       (str (apply str (repeat 40 "f")) "\n"
            (apply str (repeat 40 "2")) "\n"))
      (report-fixture-write-checksums! root)
      (is (instance? Throwable
                     (macro-diagnostic-report-call-error
                      #(diagnostic-report/macro-report (str root)))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (report-fixture-write! root "run-url.txt"
                             "https://github.com/burn2delete/uniform/actions/runs/999999\n")
      (report-fixture-write-checksums! root)
      (is (instance? Throwable
                     (macro-diagnostic-report-call-error
                      #(diagnostic-report/macro-report (str root)))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [row (edn/read-string
                 (slurp (io/file root "macro-pipeline-cohort.edn")))]
        (report-fixture-write-edn!
         root
         "macro-pipeline-cohort.edn"
         (assoc row :run-attempt "2"))
        (report-fixture-write-checksums! root)
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root))))
  (let [{:keys [root]} (macro-diagnostic-fixture!)]
    (try
      (let [rows (edn/read-string (slurp (io/file root "macro-summary.edn")))]
        (report-fixture-write-edn!
         root
         "macro-summary.edn"
         (assoc-in rows [0 :commit] (apply str (repeat 40 "f"))))
        (report-fixture-write-checksums! root)
        (is (instance? Throwable
                       (macro-diagnostic-report-call-error
                        #(diagnostic-report/macro-report (str root))))))
      (finally
        (delete-fixture-tree! root)))))

(deftest macro-diagnostic-report-rejects-invalid-v2-progress-timing-and-authority
  (let [namespace-name "uniform.macro.pipeline-test"
        valid (macro-diagnostic-namespace-progress-v2-frame
               :namespace-load :enter namespace-name 5)
        legacy (macro-diagnostic-namespace-progress-frame
                :namespace-load :enter namespace-name)
        cases [["missing elapsed-ns" (dissoc valid :elapsed-ns)]
               ["negative elapsed-ns" (assoc valid :elapsed-ns -1)]
               ["non-integer elapsed-ns" (assoc valid :elapsed-ns "5")]
               ["unknown v2 key" (assoc valid :unexpected true)]
               ["unsupported v2 authority" (assoc valid :authority :diagnostic)]
               ["v1 elapsed-ns is not historical schema" (assoc legacy :elapsed-ns 5)]
               ["bare v1 schema is rejected" (assoc legacy :schema :development-test-progress-v1)]
               ["foreign v1 schema is rejected" (assoc legacy :schema :other/development-test-progress-v1)]
               ["unsupported progress schema" (assoc valid
                                                     :schema :uniform/development-test-progress-v3)]
               ["missing schema is not accepted" (-> valid
                                                     (dissoc :schema)
                                                     (assoc :other :uniform/development-test-progress-v1))]]]
    (doseq [[label frame] cases]
      (let [{:keys [root]} (macro-diagnostic-fixture!
                            {:progress-by-id {"macro-pipeline-cohort" [frame]
                                              "macro-receipt-controls" []
                                              "macro-bootstrap-compatibility" []}})]
        (try
          (is (instance? Throwable
                         (macro-diagnostic-report-call-error
                          #(diagnostic-report/macro-report (str root))))
              label)
          (finally
            (delete-fixture-tree! root)))))))

(deftest hosted-envelope-leaves-setup-and-cleanup-time-after-child-watchdogs
  (let [checks (get-in @ci-workflow ["jobs" "checks"])
        timeout (get checks "timeout-minutes")
        rows (workflow-rows checks)
        minutes-by-mode (zipmap (map #(get % "mode") rows)
                                (evaluate-workflow-fields! (mapv #(vector timeout false :success {"matrix" %}) rows)))
        change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        all-checked-consumers
        (ci/stage-selection
         [(change "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")
          (change "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform")
          (change "bootstrap/clojure/test/uniform/reader/checked_build_test.clj")
          (change "bootstrap/clojure/test/uniform/compiler/public_js_smoke_test.clj")])
        overhead-seconds (* 5 60)]
    (is (= (zipmap ["static" "contracts" "bootstrap" "macro" "checked-core-runtime"] (repeat 1))
           (frequencies (map #(get % "mode") rows))))
    (is (every? #(and (integer? %) (pos? %)) (vals minutes-by-mode)))
    (doseq [[mode selection] [["macro" {:kind :full}]
                              ["checked-core-runtime" {:kind :full :paths []}]
                              ["checked-core-runtime" all-checked-consumers]
                              ["checked-core-runtime" (assoc all-checked-consumers :kind :full)]]
            :let [watchdogs (mapv second (ci/commands-for-selection mode selection))
                  minutes (get minutes-by-mode mode)]]
      (is (and (seq watchdogs) (every? pos-int? watchdogs)) mode)
      (is (and (integer? minutes)
               (<= (+ (reduce + watchdogs) overhead-seconds) (* 60 minutes)))
          (str mode " must leave five minutes for setup, cleanup and upload")))))

(deftest stage2-bootstrap-hosted-envelope-fits-all-child-watchdogs
  (let [timeout (get-in @ci-workflow ["jobs" "checks" "timeout-minutes"])
        changes (mapv stage2-test-edit ["lexical-call" "loop-call" "transitive-call" "vector-call"
                                        "map-order" "map-call" "literal-map-key"])
        selected (stage2-test-selection changes)
        mixed (stage2-test-selection (conj changes (regular-modification "unknown/new-file.clj")))
        full (selector-output-map {:kind :full})
        selected-outputs (selector-output-map selected)
        requests (for [[outputs result] [[full "success"]
                                         [selected-outputs "success"]
                                         [(selector-output-map mixed) "success"]
                                         [(dissoc full "stage2-module-tests-required") "success"]
                                         [(assoc full "stage2-module-tests-required" "unknown") "success"]
                                         [(assoc full "selection-valid" "false") "success"]
                                         [full "failure"]
                                         [nil "failure"]]]
                   [timeout false :success
                    {"github" {"event_name" "pull_request"} "matrix" {"mode" "bootstrap"}
                     "needs" {"select" {"result" result "outputs" outputs}}}])
        [ordinary focused fallback & failures] (evaluate-workflow-fields! requests)]
    (is (= 20 ordinary))
    (is (= [20 20 20]
           (evaluate-workflow-fields!
            (for [event ["push" "schedule" "workflow_dispatch"]]
              [timeout false :success {"github" {"event_name" event} "matrix" {"mode" "bootstrap"}
                                       "needs" {"select" {"result" "skipped"}}}]))))
    (is (= 355 focused fallback))
    (is (every? #(= 355 %) failures))
    (doseq [[selection minutes] [[selected focused] [mixed fallback] [(ci/execution-selection selected true) fallback]]]
      (let [watchdogs (mapv second (ci/commands-for-selection "bootstrap" selection))]
        (is (= 7 (count (filter #{2700} watchdogs))))
        (is (<= (+ (reduce + watchdogs) (* 5 60)) (* 60 minutes) (* 60 360)))))))

(deftest resolution-commands-are-complete-and-disjoint
  (let [modes ["resolution-pipeline" "resolution-unmetered"
               "resolution-invocation-selection"]
        commands (mapv (fn [mode]
                         (first (ci/commands-for-selection mode {:kind :full})))
                       modes)
        namespace (fn [[_ _ argv]]
                    (let [index (.indexOf ^java.util.List argv "--namespace")]
                      (nth argv (inc index))))]
    (is (= modes (mapv first commands)))
    (is (= [600 600 600] (mapv second commands)))
    (is (= ["uniform.resolution.pipeline-test"
            "uniform.self-hosting.sh06-unmetered-resolution-test"
            "uniform.self-hosting.sh06-invocation-selection-test"]
           (mapv namespace commands)))
    (is (= 3 (count (set (map #(nth % 2) commands)))))
    (is (every? #(= 1 (count (filter #{"--namespace"} (nth % 2)))) commands))))

(deftest resolution-pipeline-selector-partition-covers-the-source-namespace
  (let [pipeline-commands (ci/commands-for-selection
                           "resolution-pipeline" {:kind :full})
        [cohort final] pipeline-commands
        cohort-argv (nth cohort 2)
        final-argv (nth final 2)
        source-vars (source-deftest-names
                     "bootstrap/clojure/test/uniform/resolution/pipeline_test.clj")
        namespace "uniform.resolution.pipeline-test"
        qualified (fn [name] (str namespace "/" name))
        cohort-pattern (re-pattern (option-value cohort-argv "--regex"))
        final-name (option-value final-argv "--exact")
        cohort-vars (set (filter #(or (re-find cohort-pattern %)
                                      (re-find cohort-pattern (qualified %)))
                                 source-vars))
        final-vars (set (filter #(or (= final-name %)
                                     (= final-name (qualified %)))
                                source-vars))]
    (is (= ["resolution-pipeline" "resolution-pipeline-fresh-replay"]
           (mapv first pipeline-commands)))
    (is (= [600 600] (mapv second pipeline-commands)))
    (is (= 2 (count pipeline-commands)))
    (is (= #{ci/resolution-pipeline-final-test} final-vars))
    (is (seq cohort-vars))
    (is (empty? (set/intersection cohort-vars final-vars)))
    (is (= source-vars (set/union cohort-vars final-vars)))
    (is (not (re-find cohort-pattern ci/resolution-pipeline-final-test)))
    (is (re-find (re-pattern (option-value final-argv "--exact"))
                 ci/resolution-pipeline-final-test))))

(deftest resolution-workflow-allows-three-independent-jobs-to-overlap
  (let [triggers (get @ci-workflow "on")
        jobs (get @ci-workflow "jobs")
        resolution (get jobs "resolution")
        publish (get jobs "publish")
        provenance-step (workflow-step resolution "id" "retain-provenance")
        upload (workflow-action resolution "actions/upload-artifact")
        prerequisites #{"checks" "resolution" "leaves" "snapshot"}
        manual {"github" {"event_name" "workflow_dispatch" "ref" "refs/heads/main"}
                "needs" (zipmap prerequisites (repeat {"result" "success"}))}
        publish-cases
        (concat [[:skipped manual true] ; The selector ancestor was skipped.
                 [:cancelled manual false]
                 [:skipped (assoc-in manual ["github" "ref"] "refs/heads/feature") false]]
                (for [event ["push" "schedule" "pull_request"]]
                  [:success (assoc-in manual ["github" "event_name"] event) false])
                (for [job prerequisites
                      result ["failure" "skipped" "cancelled" nil]]
                  [(if (= "failure" result) :failure :skipped)
                   (assoc-in manual ["needs" job "result"] result) false]))]
    (is (= #{"pull_request" "push" "workflow_dispatch" "schedule"} (set (keys triggers))))
    (is (= ["main"] (get-in triggers ["push" "branches"])))
    (is (= [{"cron" "23 5 * * 1"}] (get triggers "schedule")))
    (is (= ["resolution-pipeline" "resolution-unmetered" "resolution-invocation-selection"]
           (mapv #(get % "mode") (workflow-rows resolution))))
    (is (= 3 (get-in resolution ["strategy" "max-parallel"])))
    (is (str/includes? (get provenance-step "run") "git rev-parse HEAD 'HEAD^{tree}'"))
    (is (str/includes? (get provenance-step "run") "git status --porcelain"))
    (is (str/includes? (get provenance-step "run") "target/ci/SHA256SUMS"))
    (is (= "target/ci/" (get-in upload ["with" "path"])))
    (is (= "error" (get-in upload ["with" "if-no-files-found"])))
    (doseq [job ["checks" "leaves"]]
      (is (< 1 (get-in jobs [job "strategy" "max-parallel"] 0)) job))
    (is (= prerequisites (set (get publish "needs"))))
    (let [results (evaluate-workflow-fields!
                   (mapv (fn [[status context]] [(get publish "if") true status context]) publish-cases))]
      (doseq [[[status context expected] actual] (map vector publish-cases results)]
        (is (= expected actual) [status context])))))

(deftest advance-status-selection-covers-every-eligible-subset-and-retains-controls
  (let [paths ["tools/advance/README.md"
               "tools/advance/src/advance/main.clj"
               "tools/advance/test/advance/main_test.clj"]
        change (fn [path]
                 {:old-mode "100644" :new-mode "100644" :status "M" :path path})
        subsets (mapv (fn [mask]
                        (vec (keep-indexed (fn [index path]
                                             (when (bit-test mask index) path)) paths)))
                      (range 1 8))
        leaf-catalog (ci/load-leaf-catalog)
        output-map (fn [selection]
                     (into {}
                           (map (fn [line]
                                  (let [[mode value] (str/split line #"=" 2)]
                                    [mode (= "true" value)]))
                                (ci/selection-output-lines selection))))]
    (is (= 7 (count subsets)))
    (doseq [subset subsets]
      (let [changes (mapv change subset)
            selection (ci/stage-selection changes)
            output (output-map selection)
            bootstrap-commands (set (map first (ci/commands-for-selection "bootstrap" selection)))]
        (is (ci/advance-status-only? changes) (pr-str subset))
        (is (= :selected (:kind selection)) (pr-str subset))
        (is (= :advance-status-only (:reason selection)) (pr-str subset))
        (is (= subset (:paths selection)) (pr-str subset))
        (is (= [] (:stages selection)) (pr-str subset))
        (is (= #{"static" "contracts" "bootstrap"} (:modes selection)) (pr-str subset))
        (doseq [mode ["static" "contracts" "bootstrap" "leaves-portable"
                      "leaves-darwin" "darwin-unsupported"]]
          (is (true? (get output mode)) (str mode " retained for " subset)))
        (doseq [mode ["macro" "resolution" "checked-core-runtime"]]
          (is (false? (get output mode)) (str mode " skipped for " subset))
          (is (ci/skip-for-stage-selection? mode selection) (str mode " skipped for " subset)))
        (doseq [mode ["resolution-pipeline" "resolution-unmetered"
                      "resolution-invocation-selection"]]
          (is (ci/skip-for-stage-selection? mode selection) (str mode " skipped for " subset)))
        (doseq [mode ["static" "contracts" "bootstrap"]]
          (is (not (ci/skip-for-stage-selection? mode selection))
              (str mode " retained for " subset)))
        (is (true? (get output "static-tools-required")))
        (is (true? (get output "selection-valid")))
        (doseq [command ["language-boundary" "catalog-controls" "ownership-inventory"
                         "bootstrap-input-controls"]]
          (is (contains? bootstrap-commands command)
              (str command " retained for " subset)))
        (doseq [platform ["portable" "darwin"]
                :let [leaf (ci/leaf-selection-for-changes platform leaf-catalog changes)
                      full-entries (ci/platform-leaf-catalog platform leaf-catalog)]]
          (is (= :full (:kind leaf)) (str platform " leaf selection for " subset))
          (is (= (mapv :id full-entries) (mapv :id (:entries leaf)))
              (str platform " keeps the full platform catalog for " subset)))))))

(deftest advance-status-selection-falls-back-for-all-other-records-and-inputs
  (let [status-path "tools/advance/src/advance/main.clj"
        regular {:old-mode "100644" :new-mode "100644" :status "M" :path status-path}
        full-selection (fn [changes] (ci/stage-selection changes))]
    (doseq [change [{:old-mode "000000" :new-mode "100644" :status "A" :path status-path}
                    {:old-mode "100644" :new-mode "000000" :status "D" :path status-path}
                    {:old-mode "100644" :new-mode "100644" :status "R" :path status-path}
                    {:old-mode "100644" :new-mode "100644" :status "C" :path status-path}
                    {:old-mode "100755" :new-mode "100644" :status "M" :path status-path}
                    {:old-mode "100644" :new-mode "100755" :status "M" :path status-path}
                    {:old-mode "100644" :new-mode "120000" :status "M" :path status-path}
                    {:old-mode "100644" :new-mode "100644" :status "T" :path status-path}]]
      (is (= :full (:kind (full-selection [change]))) (pr-str change)))
    (doseq [outside ["README.md" "docs/status.md" "language/compiler/src/uniform/new.uform"
                     "tools/ci/run.clj" ".github/workflows/ci.yml" "contracts/ci-policy.edn"
                     "specs/compiler.md" "unknown/new-owner.clj"]]
      (is (= :full (:kind (full-selection [regular (assoc regular :path outside)])))
          (str "mixed input must remain full: " outside)))
    (doseq [changes [[]
                     [nil]
                     [(dissoc regular :status)]
                     [(assoc regular :path nil)]
                     [regular regular]]]
      (is (= :full (:kind (full-selection changes))) (pr-str changes)))
    (is (= :no-changes (:reason (full-selection []))))
    (let [selection {:kind :full :reason :non-pull-request :paths []}]
      (is (= #{"static=true" "contracts=true" "bootstrap=true" "macro=true"
               "resolution=true" "checked-core-runtime=true" "leaves-portable=true"
               "leaves-darwin=true" "darwin-unsupported=true" "static-tools-required=true"
               "checked-js-owner-required=true"
               "stage2-module-tests-required=false"
               "selection-valid=true"}
             (set (ci/selection-output-lines selection)))))
    (let [discovery-fallback {:kind :full :reason :path-discovery-failed
                              :paths [] :selection-error "stale or malformed discovery"}]
      (is (= :failed (:status (ci/selection-error-result "static" discovery-fallback))))
      (is (nil? (ci/selection-error-result "bootstrap" discovery-fallback))))))

(deftest seedless-test-only-selection-runs-harness-and-required-checks-without-leaves
  (let [base (apply str (repeat 40 "a"))
        change (fn [path]
                 {:old-mode "100644" :new-mode "100644" :status "M" :path path})
        output-map (fn [selection]
                     (into {}
                           (map (fn [line]
                                  (let [[mode value] (str/split line #"=" 2)]
                                    [mode (= "true" value)]))
                                (ci/selection-output-lines selection))))
        workflow (slurp ".github/workflows/seedless-harness.yml")]
    (is (= 12 (count ci/seedless-test-paths)))
    (is (str/includes? workflow "tools/seedless/**"))
    (is (str/includes? workflow "working-directory: tools/seedless"))
    (is (str/includes? workflow "run: clojure -Srepro -M:test"))
    (doseq [path ci/seedless-test-paths]
      (let [selection (assoc (ci/stage-selection [(change path)]) :base base)
            output (output-map selection)
            static-ids (set (map first (ci/commands-for-selection "static" selection)))]
        (is (= :selected (:kind selection)) path)
        (is (= :seedless-tests-only (:reason selection)) path)
        (is (= [] (:stages selection)) path)
        (doseq [mode ["static" "contracts"]]
          (is (true? (get output mode)) (str mode " retained for " path))
          (is (not (ci/skip-for-stage-selection? mode selection)) mode))
        (doseq [mode ["bootstrap" "macro" "resolution" "checked-core-runtime"
                      "leaves-portable" "leaves-darwin"]]
          (is (false? (get output mode)) (str mode " skipped for " path)))
        (is (ci/skip-for-stage-selection? "bootstrap" selection) path)
        (is (true? (get output "darwin-unsupported")) path)
        (is (true? (get output "static-tools-required")) path)
        (is (true? (get output "selection-valid")) path)
        (is (false? (get output "checked-js-owner-required")) path)
        (is (every? static-ids ["workflow-lint" "clojure-lint" "clojure-format"
                                "changed-clojure-lint"])
            (str "static lint retained for " path))))))

(deftest seedless-test-only-selection-falls-back-for-shared-or-unknown-inputs
  (let [change (fn [path]
                 {:old-mode "100644" :new-mode "100644" :status "M" :path path})
        test-path "tools/seedless/test/seedless/workflow_test.clj"
        regular (change test-path)]
    (doseq [path ["tools/seedless/README.md"
                  "tools/seedless/config.edn"
                  "tools/seedless/deps.edn"
                  "tools/seedless/src/seedless/workflow.clj"
                  "tools/seedless/test/seedless/new_test.clj"
                  "tools/uniform/compiler_probe.clj"
                  "tools/simplify/test/simplify/workflow_test.clj"
                  ".github/workflows/seedless-harness.yml"
                  "unknown/seedless-test-owner.clj"]]
      (is (= :full (:kind (ci/stage-selection [(change path)]))) path)
      (is (= :full (:kind (ci/stage-selection [regular (change path)])))
          (str "mixed input remains full: " path)))
    (let [shared-compiler-path "language/compiler/src/uniform/checked_core.uform"]
      (is (= :selected (:kind (ci/stage-selection [(change shared-compiler-path)])))
          "ordinary shared-compiler changes retain their existing stage selection")
      (is (= :full (:kind (ci/stage-selection [regular (change shared-compiler-path)])))
          "Seedless tests mixed with shared compiler changes remain full"))
    (let [added {:old-mode "000000" :new-mode "100644" :status "A" :path test-path}
          selection (ci/stage-selection [added])]
      (is (= :selected (:kind selection)))
      (is (= :seedless-tests-only (:reason selection))))
    (doseq [record [{:old-mode "100644" :new-mode "000000" :status "D" :path test-path}
                    {:old-mode "100644" :new-mode "100755" :status "M" :path test-path}
                    {:old-mode "100755" :new-mode "100644" :status "M" :path test-path}
                    {:old-mode "100644" :new-mode "120000" :status "M" :path test-path}
                    {:old-mode "100644" :new-mode "100644" :status "R" :path test-path}]]
      (is (= :full (:kind (ci/stage-selection [record]))) (pr-str record)))
    (doseq [records [[] [regular regular] [nil] [(dissoc regular :status)]]]
      (is (= :full (:kind (ci/stage-selection records))) (pr-str records)))))

(deftest jvm-backend-only-selection-runs-the-owner-regression
  (let [base (apply str (repeat 40 "a"))
        source "bootstrap/clojure/src/uniform/backend/jvm.clj"
        pipeline "bootstrap/clojure/test/uniform/backend/jvm/pipeline_test.clj"
        value-adapter "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00773-jvm-backend-value-source.clj"
        jar-adapter "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00774-jvm-backend-stored-jar-entry.clj"
        change (fn [path] {:path path :status "M"
                           :old-mode "100644" :new-mode "100644"})
        regression (some #(when (= "jvm-backend-regression" (first %)) %)
                         (ci/commands "contracts"))
        argv (last regression)
        namespace "uniform.backend.jvm.pipeline-test"
        source-tests (binding [*read-eval* false] (source-deftest-names pipeline))]
    (doseq [paths [[source] [pipeline] [value-adapter] [jar-adapter] [source pipeline]]
            :let [changes (mapv change paths)
                  selection (assoc (ci/stage-selection changes) :base base)
                  outputs (selector-output-map selection)
                  static (ci/commands-for-selection "static" selection)
                  contracts (ci/commands-for-selection "contracts" selection)]]
      (is (= [:selected :jvm-backend-only] ((juxt :kind :reason) selection)) paths)
      (is (= #{"static" "contracts" "static-tools-required" "selection-valid"}
             (into #{} (keep (fn [[key value]] (when (= "true" value) key))) outputs))
          paths)
      (is (= ["whitespace" "changed-clojure-lint"] (mapv first static)) paths)
      (is (= ["git" "diff" "--check" base "HEAD"] (last (first static))) paths)
      (is (= (into ["tools/ci/lint.clj" base] paths)
             (vec (drop-while #(not= "tools/ci/lint.clj" %) (last (second static)))))
          paths)
      (is (= ["language-boundary" "jvm-backend-regression"] (mapv first contracts)) paths)
      (is (= regression (last contracts)) paths)
      (doseq [platform ["portable" "darwin"]]
        (is (= {:kind :selected :reason :jvm-backend-only :paths paths :entries []}
               (ci/leaf-selection-for-changes platform [] changes))
            platform)))
    (is (= [(symbol namespace)] (:namespaces (dev-test-command-options argv))))
    (is (contains? source-tests "real-source-java21-jar-and-refusals"))
    (is (= source-tests (selected-names-in-namespace argv source-tests namespace)))))

(deftest jvm-backend-selection-fails-closed-for-mixed-and-structural-diffs
  (let [change (fn [path] {:path path :status "M"
                           :old-mode "100644" :new-mode "100644"})
        jvm (change "bootstrap/clojure/src/uniform/backend/jvm.clj")
        unrelated ["README.md" "docs/ci.md"
                   "bootstrap/clojure/src/uniform/reader.clj"
                   "bootstrap/clojure/src/uniform/backend/jvm/unknown.clj"
                   "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00772-js-ts-backend-file-artifact.clj"
                   "bootstrap/clojure/fixtures/jvm-toolchain/rejected.uform"
                   ".github/workflows/ci.yml" "deps.edn"]]
    (doseq [changes (concat (map #(vector jvm (change %)) unrelated)
                            [[] [jvm jvm] [(dissoc jvm :status)]
                             [(assoc jvm :status "D" :new-mode "000000")]
                             [(assoc jvm :status "R")]
                             [(assoc jvm :new-mode "100755")]
                             [(assoc jvm :status "T" :new-mode "120000")]])
            :let [selection (ci/stage-selection changes)]]
      (is (= :full (:kind selection)) changes)
      (is (= (selector-output-map {:kind :full}) (selector-output-map selection)) changes)
      (is (= (ci/commands "contracts") (ci/commands-for-selection "contracts" selection))
          changes)
      (is (= :full (:kind (ci/leaf-selection-for-changes "portable" [] changes))) changes))))

(deftest stage-selection-follows-owned-downstream-closure
  (let [change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        expected-all #{"static" "contracts" "bootstrap" "macro"
                       "resolution" "checked-core-runtime"}
        expected-macro #{"static" "contracts" "macro"
                         "resolution" "checked-core-runtime"}
        expected-resolution #{"static" "contracts" "resolution"
                              "checked-core-runtime"}
        expected-checked #{"static" "contracts" "checked-core-runtime"}]
    (is (= expected-all
           (:modes (ci/stage-selection [(change "bootstrap/clojure/src/uniform/reader.clj")]))))
    (is (= expected-macro
           (:modes (ci/stage-selection [(change "language/compiler/src/uniform/compiler/c4_macro_expansion_engine.uform")]))))
    (is (= expected-resolution
           (:modes (ci/stage-selection [(change "bootstrap/clojure/test/uniform/resolution/pipeline_test.clj")]))))
    (is (= expected-checked
           (:modes (ci/stage-selection [(change "language/compiler/src/uniform/checked_core.uform")]))))
    (is (= expected-checked
           (:modes (ci/stage-selection
                    [(change "language/compiler/src/uniform/compiler/c6_c10_checked_core_pipeline.uform")]))))
    (is (= expected-checked
           (:modes (ci/stage-selection
                    [(change "language/compiler/src/uniform/compiler/c6_core_lowering_engine.uform")]))))
    (is (= expected-checked
           (:modes (ci/stage-selection
                    [(change "bootstrap/clojure/test/uniform/self_hosting/sh07_var_reference_test.clj")]))))
    (doseq [path ["language/compiler/src/uniform/compiler/c7_type_checker_engine.uform"
                  "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"]]
      (is (= expected-checked
             (:modes (ci/stage-selection [(change path)])))
          path))
    (is (= expected-all
           (:modes (ci/stage-selection
                    [(change "bootstrap/clojure/src/uniform/macro.clj")
                     (change "bootstrap/uniform/src/uniform/reader.uform")]))))
    (let [resolution-selection
          (ci/stage-selection [(change "bootstrap/clojure/src/uniform/resolution.clj")])]
      (is (ci/skip-for-stage-selection? "macro" resolution-selection))
      (is (not (ci/skip-for-stage-selection? "resolution" resolution-selection)))
      (doseq [mode ["resolution-pipeline" "resolution-unmetered"
                    "resolution-invocation-selection"]]
        (is (not (ci/skip-for-stage-selection? mode resolution-selection)) mode))
      (let [checked-selection
            (ci/stage-selection [(change "language/compiler/src/uniform/checked_core.uform")])]
        (doseq [mode ["resolution-pipeline" "resolution-unmetered"
                      "resolution-invocation-selection"]]
          (is (ci/skip-for-stage-selection? mode checked-selection) mode)))
      (is (not (ci/skip-for-stage-selection? "contracts" resolution-selection))))))

(deftest bootstrap-selection-runs-exact-reader-plan-hash-regression
  (let [select (fn [path]
                 (ci/stage-selection [{:old-mode "100644" :new-mode "100644"
                                       :status "M" :path path}]))
        regression (fn [selection]
                     (filterv #(= "reader-plan-hash-regression" (first %))
                              (ci/commands-for-selection "bootstrap" selection)))
        full (regression {:kind :full :reason :non-pull-request})
        expected ["uniform.self-hosting.sh03-reader-adapter-test/sh03-current-reader-plan-checks-keep-historical-priority"]]
    (is (= 1 (count full)))
    (let [{:keys [exact selected]} (dev-test-command-selection (peek (first full)))]
      (is (= expected exact selected)))
    (is (= full (regression nil)))
    (is (= full (regression {:kind :full :reason :path-discovery-failed})))
    (doseq [path ["bootstrap/uniform/src/uniform/bootstrap/reader.uform"
                  "bootstrap/clojure/src/uniform/reader_primitives.clj"
                  "bootstrap/clojure/src/uniform/reader_cursor.clj"
                  "bootstrap/clojure/src/uniform/reader_host_oracle.clj"
                  "bootstrap/clojure/src/uniform/reader_namespace.clj"
                  "bootstrap/clojure/src/uniform/c2_reader_diagnostics.clj"
                  "bootstrap/clojure/src/uniform/c2_reader_diagnostics/payload.clj"
                  "bootstrap/clojure/test/uniform/self_hosting/sh03_reader_adapter_test.clj"]
            :let [selection (select path)]]
      (is (= :selected (:kind selection)) path)
      (is (= "true" (get (selector-output-map selection) "bootstrap")) path)
      (is (= full (regression selection)) path))
    (doseq [path ["bootstrap/clojure/src/uniform/bootstrap_impl/components/self-hosting-sh03-sh07/00809-sh03-reader-plan-instruction-summary.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/components/self-hosting-sh03-sh07/00811-sh03-reader-plan-validate.clj"
                  "bootstrap/clojure/src/uniform/c2_artifact_identity.clj"]
            :let [selection (select path)]]
      (is (= :full (:kind selection)) path)
      (is (= "true" (get (selector-output-map selection) "bootstrap")) path)
      (is (= full (regression selection)) path))
    (doseq [path ["bootstrap/uniform/src/uniform/reader.uform"
                  "bootstrap/uniform/src/uniform/compiler/l1_c2_surface_syntax_reader.uform"
                  "bootstrap/clojure/src/uniform/reader.clj"
                  "bootstrap/clojure/src/uniform/syntax.clj"
                  "tools/advance/README.md"]]
      (is (empty? (regression (select path))) path))
    (is (empty? (regression {:kind :docs-only :paths ["README.md"]})))))

(deftest checked-owner-selection-runs-existing-behavioral-consumers
  (let [change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        b6-selection
        (ci/stage-selection
         [(change "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform")])
        c7-selection
        (ci/stage-selection
         [(change "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")])
        checked-core-only-selection
        (ci/stage-selection [(change "language/compiler/src/uniform/checked_core.uform")])
        full-b6-selection
        (ci/stage-selection
         [(change "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform")
          (change "bootstrap/clojure/src/uniform/not-in-catalog.clj")])
        full-c7-selection
        (ci/stage-selection
         [(change "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")
          (change "bootstrap/clojure/src/uniform/not-in-catalog.clj")])
        mixed-b6-markdown-selection
        (ci/stage-selection
         [(change "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform")
          (change "README.md")])
        guard-test-paths ["bootstrap/clojure/test/uniform/backend/js_checked_guard_test.clj"
                          "bootstrap/clojure/test/uniform/backend/js_guard_reader.clj"
                          "bootstrap/clojure/test/uniform/backend/js_guard_seed.clj"]
        full-selection {:kind :full :reason :non-pull-request :paths []}
        checked-ids
        (fn [selection]
          (into #{} (map first) (ci/commands-for-selection "checked-core-runtime" selection)))]
    (is (= #{"checked-core-runtime-regression"
             "checked-core-current-binding-regression"
             "checked-core-projection-kernel-regression"
             "mir-native-validation"
             "checked-js-b6-owner-regression"
             "b6-uniform-source-check"}
           (checked-ids b6-selection)))
    (is (= #{"checked-core-runtime-regression"
             "checked-core-current-binding-regression"
             "checked-core-projection-kernel-regression"
             "mir-native-validation"
             "c7-uniform-source-consumers"}
           (checked-ids c7-selection)))
    (is (= #{"checked-core-runtime-regression"
             "checked-core-current-binding-regression"
             "checked-core-projection-kernel-regression"
             "mir-native-validation"}
           (checked-ids checked-core-only-selection)))
    (is (= :selected (:kind mixed-b6-markdown-selection)))
    (is (some #{"checked-js-b6-owner-regression"}
              (checked-ids mixed-b6-markdown-selection)))
    (is (some #{"checked-js-b6-owner-regression"}
              (checked-ids full-selection)))
    (is (some #{"checked-js-b6-owner-regression"} (checked-ids nil)))
    (is (= :full (:kind full-b6-selection)))
    (is (= :full (:kind full-c7-selection)))
    (is (some #{"checked-js-b6-owner-regression"} (checked-ids full-b6-selection)))
    (is (some #{"b6-uniform-source-check"} (checked-ids full-b6-selection)))
    (is (some #{"checked-js-b6-owner-regression"} (checked-ids full-c7-selection)))
    (is (some #{"c7-uniform-source-consumers"} (checked-ids full-c7-selection)))
    (is (not (some #{"checked-js-b6-owner-regression"}
                   (checked-ids checked-core-only-selection))))
    (is (= expected-contract-command-ids
           (mapv first (ci/commands-for-selection "contracts" c7-selection))))
    (is (not (ci/skip-for-stage-selection? "contracts" c7-selection)))
    (let [b6-commands (ci/commands-for-selection "checked-core-runtime" b6-selection)
          owner-selection (fn [selection]
                            (some (fn [[id _ argv]]
                                    (when (= "checked-js-b6-owner-regression" id)
                                      (dev-test-command-selection argv)))
                                  (ci/commands-for-selection "checked-core-runtime" selection)))
          source-command (some #(when (= "b6-uniform-source-check" (first %)) %) b6-commands)
          c7-command (some #(when (= "c7-uniform-source-consumers" (first %)) %)
                           (ci/commands-for-selection "checked-core-runtime" c7-selection))
          c7-tests (dev-test-command-selection (nth c7-command 2))
          required-owner-tests #{"uniform.backend.js-checked-mir-test/scalar-module-target-execution"
                                 "uniform.backend.js-checked-mir-test/scalar-module-composed-and-shadowed-call"
                                 "uniform.backend.js-checked-mir-test/scalar-module-discovery-and-explicit-policy-ordering"
                                 "uniform.backend.js-checked-mir-test/scalar-module-rejects-unsupported-source-extension"
                                 "uniform.backend.js-checked-mir-test/checked-add-requires-original-guard"
                                 "uniform.backend.js-checked-mir-test/canonical-selector-has-one-live-checked-js-handoff"
                                 "uniform.backend.js-checked-mir-test/canonical-selector-map-uses-utf8-spans-and-utf16-positions"
                                 "uniform.compiler.checked-targets-test/checked-target-grammar-is-closed-and-separate"
                                 "uniform.compiler.checked-targets-test/checked-target-refusals-before-compilation"
                                 "uniform.compiler.checked-targets-test/target-artifact-uc01-carriers"
                                 "uniform.compiler.checked-targets-test/checked-target-publication-is-atomic-on-late-refusal"
                                 "uniform.compiler.checked-targets-test/silicon-images-require-the-selected-request-calendar-and-fresh-replay"
                                 "uniform.backend.js-checked-guard-test/checked-add-requires-original-guard"}]
      (is (:progress? c7-tests))
      (let [{:keys [progress? selected]} (owner-selection b6-selection)]
        (is progress?)
        (is (set/subset? required-owner-tests (set selected))))
      (doseq [path guard-test-paths
              status ["A" "M"]
              :let [record (cond-> (assoc (change path) :status status)
                             (= "A" status) (assoc :old-mode "000000"))
                    selection (ci/stage-selection [record])]]
        (is (= :selected (:kind selection)) path)
        (is (= (:modes b6-selection) (:modes selection)) path)
        (is (contains? (set (ci/selection-output-lines selection)) "checked-js-owner-required=true") path)
        (is (set/subset? required-owner-tests (set (:selected (owner-selection selection)))) path))
      (is (set/subset? #{"uniform.bootstrap-test/public-check-accepts-uniform-authored-b6-javascript-typescript-backend-design"}
                       (set (:selected (dev-test-command-selection (nth source-command 2))))))
      (is (set/subset? #{"uniform.self-hosting.sh08-function-call-type-test/sh08-function-arity-current-source-composition"
                         "uniform.self-hosting.sh08-function-call-type-test/sh08-function-argument-type-current-source-composition"}
                       (set (:selected c7-tests))))
      (doseq [selection [b6-selection full-b6-selection full-c7-selection full-selection nil]]
        (is (= "true"
               (some #(when (str/starts-with? % "checked-js-owner-required=")
                        (subs % (count "checked-js-owner-required=")))
                     (ci/selection-output-lines selection)))))
      (doseq [selection [c7-selection checked-core-only-selection]]
        (is (= "false"
               (some #(when (str/starts-with? % "checked-js-owner-required=")
                        (subs % (count "checked-js-owner-required=")))
                     (ci/selection-output-lines selection))))))))

(deftest checked-core-export-runs-for-the-uniform-owner-and-the-portable-boundary
  (let [checks (fn [selection]
                 (some (fn [[id _ argv]] (when (= "checked-core-export" id) (set argv)))
                       (ci/commands-for-selection "checked-core-runtime" selection)))]
    (doseq [path ["language/compiler/src/uniform/compiler/scalar_select_checked_core.uform"
                  "bootstrap/clojure/src/uniform/compiler/checked_core_binding_report.clj"
                  "bootstrap/clojure/src/uniform/compiler/checked_core_export.clj"
                  "bootstrap/clojure/src/uniform/compiler/checked_core_identity.clj"
                  "bootstrap/clojure/test/uniform/compiler/checked_targets_test.clj"
                  "bootstrap/clojure/src/uniform/compiler/checked_targets.clj"
                  "bootstrap/clojure/src/uniform/compiler/silicon_target.clj"
                  "bootstrap/clojure/test/uniform/compiler/checked_core_application_test.clj"
                  "bootstrap/clojure/test/uniform/compiler/checked_core_binding_report_test.clj"
                  "bootstrap/clojure/src/uniform/c2_pass_cache/source_snapshot.clj"
                  "bootstrap/clojure/test/uniform/compiler/checked_core_identity_test.clj"
                  "examples/checked-core/choose.uform"]
            :let [selection (ci/stage-selection [{:path path :status "M"
                                                  :old-mode "100644" :new-mode "100644"}])]]
      (is (some #{"checked-core-runtime=true"} (ci/selection-output-lines selection)) path)
      (let [commands (ci/commands-for-selection "checked-core-runtime" selection)
            targets (some (fn [[id _ argv]] (when (= "checked-js-b6-owner-regression" id) argv))
                          commands)
            cases (set (:selected (dev-test-command-selection targets)))]
        (is (contains? cases "uniform.compiler.checked-targets-test/silicon-images-require-the-selected-request-calendar-and-fresh-replay") path)
        (is (contains? cases "uniform.backend.js-checked-mir-test/canonical-selector-has-one-live-checked-js-handoff") path))
      (is (every? (checks selection)
                  ["uniform.compiler.checked-core-application-test"
                   "uniform.compiler.checked-core-binding-report-test"
                   "uniform.compiler.checked-core-export-test"
                   "uniform.compiler.checked-core-identity-test"
                   "uniform.compiler.scalar-source-test"]) path))
    (is (checks nil))
    (is (checks {:kind :full :reason :non-pull-request}))))

(deftest checked-reader-builds-have-node-and-run-on-reader-changes
  (let [checks (fn [selection]
                 (let [commands (into {} (map (fn [[id _ args]] [id (set args)]))
                                      (ci/commands-for-selection "checked-core-runtime" selection))]
                   (and (contains? (commands "checked-reader-build") "uniform.reader.checked-build-test")
                        (contains? (commands "runtime-reader-build") "uniform.reader.runtime-artifacts-test")
                        (contains? (commands "runtime-reader-js-build") "uniform.reader.runtime-js-test"))))]
    (doseq [path ["bootstrap/clojure/test/uniform/reader/checked_build_test.clj"
                  "bootstrap/clojure/test/uniform/reader/runtime_artifacts_test.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-packet.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-manifest.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-provenance.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-artifact.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00769-js-ts-backend-validate-manifest.clj"
                  "bootstrap/clojure/test/uniform/reader/runtime_js_test.clj"
                  "bootstrap/clojure/src/uniform/cli/destination.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00666-stage2-runtime-derived-packet-owner.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00668-p15-s23-closed-runtime-packet-authentic-owner.clj"
                  "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00757-p15-s23-closed-runtime-target-record.clj"
                  "bootstrap/clojure/src/uniform/compiler/reader_application.clj"
                  "language/compiler/src/uniform/compiler/reader_projection.uform"
                  "contracts/reader-platforms.edn"
                  "examples/reader-conditionals/node.edn"]
            :let [selection (ci/stage-selection [{:path path :status "M"
                                                  :old-mode "100644" :new-mode "100644"}])]]
      (is (every? (set (ci/selection-output-lines selection))
                  ["checked-core-runtime=true" "checked-js-owner-required=true"]) path)
      (is (checks selection) path))
    (is (checks nil))
    (is (checks {:kind :full :reason :non-pull-request}))))

(deftest checked-reader-builds-run-for-every-full-selection
  (let [reader-builds #{"checked-reader-build" "runtime-reader-build" "runtime-reader-js-build"}
        selected (fn [selection]
                   (set/intersection reader-builds
                                     (set (map first (ci/commands-for-selection
                                                      "checked-core-runtime" selection)))))
        change (fn [path]
                 (ci/stage-selection [{:path path :status "M"
                                       :old-mode "100644" :new-mode "100644"}]))]
    (doseq [path ["tools/ci/run.clj" "contracts/ci-policy.edn" "deps.edn"]
            :let [selection (change path)]]
      (is (= :full (:kind selection)) path)
      (is (= [path] (:paths selection)) path)
      (is (= reader-builds (selected selection)) path)
      (is (every? (set (ci/selection-output-lines selection))
                  ["checked-core-runtime=true" "checked-js-owner-required=true"]) path))
    (is (= reader-builds (selected (ci/stage-selection []))))
    (is (empty? (selected {:kind :docs-only :paths ["README.md"]})))
    (doseq [path ["tools/ci/lint.clj" "language/compiler/src/uniform/checked_core.uform"]
            :let [selection (change path)]]
      (is (= :selected (:kind selection)) path)
      (is (empty? (selected selection)) path))))

(deftest public-js-smoke-executes-on-the-node-equipped-job
  (let [selection-for (fn [path]
                        (ci/stage-selection [{:path path :status "M"
                                              :old-mode "100644" :new-mode "100644"}]))
        smoke (fn [selection]
                (mapcat (fn [[id _ argv]]
                          (when (= "public-js-compiler-smoke" id)
                            (:selected (dev-test-command-selection argv))))
                        (ci/commands-for-selection "checked-core-runtime" selection)))
        expected ["uniform.compiler.public-js-smoke-test/public-js-compiler-smoke"
                  "uniform.compiler.public-js-smoke-test/public-js-stale-jar"]]
    (doseq [path ["bin/uniform"
                  "bootstrap/clojure/src/uniform/cli/compile_command.clj"
                  "bootstrap/clojure/test/uniform/compiler/public_js_smoke_test.clj"
                  "bootstrap/clojure/test/uniform/compiler/public_js_acceptance.clj"
                  "examples/checked-js/acceptance.uform"]
            :let [selection (selection-for path)
                  outputs (set (ci/selection-output-lines selection))]]
      (is (= expected (sort (smoke selection))) path)
      (is (every? outputs ["checked-core-runtime=true" "checked-js-owner-required=true"]) path))
    (doseq [selection [{:kind :full :reason :path-discovery-failed :paths []}
                       {:kind :full :reason :non-pull-request}]]
      (is (= expected (sort (smoke selection))))
      (is (every? (set (ci/selection-output-lines selection))
                  ["checked-core-runtime=true" "checked-js-owner-required=true"])))
    (is (empty? (smoke (selection-for "tools/advance/src/advance/workflow.clj"))))
    (is (empty? (smoke (selection-for "language/compiler/src/uniform/checked_core.uform"))))))

(deftest stage-selection-falls-back-for-cross-cutting-and-unknown-inputs
  (let [change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})]
    (doseq [path ["contracts/ci-policy.edn"
                  "docs/example.edn"
                  "specs/compiler/spec.md"
                  "deps.edn"
                  ".github/workflows/ci.yml"
                  "tools/ci/run.clj"
                  "bootstrap/clojure/src/uniform/bootstrap.clj"
                  "bootstrap/clojure/src/uniform/reader.clj/unknown.clj"
                  "bootstrap/clojure/test/uniform/self_hosting/sh07_l1_c2_surface_reader_source_coverage_test.clj"
                  "bootstrap/clojure/test/uniform/self_hosting/sh07_macro_source_coverage_test.clj"
                  "bootstrap/clojure/test/uniform/self_hosting/sh07_resolution_source_coverage_test.clj"
                  "bootstrap/clojure/test/uniform/self_hosting/sh07_c8_effect_source_coverage_test.clj"
                  "bootstrap/clojure/test/uniform/self_hosting/sh08_function_call_type_test.clj"
                  "bootstrap/clojure/test/uniform/c7_type_checker_test.clj"
                  "bootstrap/clojure/src/uniform/backend/js.clj"
                  "bootstrap/clojure/test/uniform/backend/js/pipeline_test.clj"
                  "src/new-owner.uform"
                  nil]]
      (is (= :full (:kind (ci/stage-selection [(change path)]))) (pr-str path)))))

(deftest lint-tooling-selection-keeps-only-affected-ci-surfaces
  (let [change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        compiler-modes ["bootstrap" "macro" "resolution"
                        "resolution-pipeline" "resolution-unmetered"
                        "resolution-invocation-selection" "checked-core-runtime"]
        selection (ci/stage-selection [(change "tools/ci/lint.clj")])
        output (set (ci/selection-output-lines selection))]
    (is (= :selected (:kind selection)))
    (is (= :lint-tooling-only (:reason selection)))
    (is (= [] (:stages selection)))
    (is (= #{"static" "contracts"} (:modes selection)))
    (doseq [mode ["static" "contracts"]]
      (is (not (ci/skip-for-stage-selection? mode selection)) mode))
    (doseq [mode compiler-modes]
      (is (ci/skip-for-stage-selection? mode selection) mode))
    (is (contains? output "static=true"))
    (is (contains? output "contracts=true"))
    (is (contains? output "darwin-unsupported=true"))
    (doseq [mode ["bootstrap" "macro" "resolution" "checked-core-runtime"
                  "leaves-portable" "leaves-darwin"]]
      (is (contains? output (str mode "=false")) mode))
    (is (contains? output "static-tools-required=true"))
    (is (contains? output "selection-valid=true"))
    (let [leaf (ci/leaf-selection-for-changes
                "portable" [] [(change "tools/ci/lint_facade_test.clj")])]
      (is (= :selected (:kind leaf)))
      (is (= :lint-tooling-only (:reason leaf)))
      (is (empty? (:entries leaf))))
    (doseq [path ["tools/ci/lint_context.clj"
                  "tools/ci/lint_facade_test.clj"
                  "tools/ci/lint_macro_test.clj"
                  "tools/ci/lint_macros.clj"
                  "tools/ci/kondo/config.edn"
                  "tools/ci/kondo/hooks/c2.clj"
                  "tools/ci/kondo/hooks/module_analysis.clj"
                  ".clj-kondo/config.edn"]]
      (is (= :lint-tooling-only
             (:reason (ci/stage-selection [(change path)])))
          path))
    (is (= :full (:kind (ci/stage-selection
                         [(change "tools/ci/lint.clj")
                          (change "language/compiler/src/uniform/checked_core.uform")]))))
    (doseq [path ["tools/ci/run.clj" "tools/ci/run_test.clj"
                  "tools/ci/progress_test.clj" "tools/ci/snapshot.clj"
                  "tools/ci/kondo/hooks/new_hook.clj" ".github/workflows/ci.yml"
                  "deps.edn" "language/runtime/src/uniform/runtime.uform"
                  "src/new-owner.uform"]]
      (is (= :full (:kind (ci/stage-selection [(change path)]))) path))))

(deftest stage-selection-fails-closed-for-deletes-renames-modes-and-types
  (let [regular (fn [path] {:old-mode "100644" :new-mode "100644"
                            :status "M" :path path})
        reader "bootstrap/clojure/src/uniform/reader.clj"]
    (doseq [change [{:old-mode "100644" :new-mode "000000" :status "D" :path reader}
                    {:old-mode "100644" :new-mode "100755" :status "M" :path reader}
                    {:old-mode "100644" :new-mode "120000" :status "M" :path reader}
                    {:old-mode "100755" :new-mode "100644" :status "M" :path reader}
                    {:old-mode "120000" :new-mode "100644" :status "M" :path reader}
                    {:old-mode "100644" :new-mode "100644" :status "R" :path reader}]]
      (is (= :full (:kind (ci/stage-selection [change]))) (pr-str change)))
    (is (= :selected (:kind (ci/stage-selection
                             [{:old-mode "000000" :new-mode "100644"
                               :status "A" :path reader}]))))
    (is (= :full (:kind (ci/stage-selection [(regular reader)
                                             (regular "unknown/owner.uform")]))))))

(deftest static-selection-runs-snapshot-controls-only-for-snapshot-changes
  (let [base (apply str (repeat 40 "a"))
        command-ids (fn [selection]
                      (mapv first (ci/commands-for-selection "static" selection)))
        selected {:kind :selected
                  :base base
                  :clojure-paths ["bootstrap/clojure/src/uniform/reader.clj"]}
        snapshot-selected {:kind :full
                           :base base
                           :clojure-paths ["tools/ci/snapshot.clj"]}
        snapshot-test-selected {:kind :full
                                :base base
                                :clojure-paths ["tools/ci/snapshot_test.clj"]}]
    (is (not (some #{"snapshot-controls"} (command-ids selected))))
    (is (= 1 (count (filter #{"snapshot-controls"} (command-ids snapshot-selected)))))
    (is (= 1 (count (filter #{"snapshot-controls"} (command-ids snapshot-test-selected)))))))

(deftest static-selection-runs-only-dependent-control-suites
  (let [base (apply str (repeat 40 "a"))
        command-ids (fn [selection]
                      (mapv first (ci/commands-for-selection "static"
                                                             (assoc selection :base base))))
        checked-core {:kind :selected
                      :reason :affected-stage
                      :paths ["language/compiler/src/uniform/checked_core.uform"]}
        macro-source {:kind :selected
                      :reason :lint-tooling-only
                      :paths ["tools/ci/lint_macro_test.clj"]}
        context-source {:kind :selected
                        :reason :lint-tooling-only
                        :paths ["tools/ci/lint_context.clj"]}
        facade-source {:kind :selected
                       :reason :lint-tooling-only
                       :paths ["tools/ci/lint_facade_test.clj"]}
        root-kondo-config {:kind :selected
                           :reason :lint-tooling-only
                           :paths [".clj-kondo/config.edn"]}
        full {:kind :full :paths []}
        failed {:kind :full :reason :path-discovery-failed :paths []}
        malformed {:kind :selected :paths [nil]}
        unknown {:kind :selected :paths ["src/new-owner.uform"]}]
    ;; A compiler source change has no dependency on the static control
    ;; fixtures.  Whitespace remains unconditional, while changed-file lint
    ;; remains available for Clojure/EDN inputs below.
    (is (= ["whitespace"] (command-ids checked-core)))
    (is (= ["whitespace" "clojure-lint" "clojure-format"
            "macro-context-controls" "changed-clojure-lint"]
           (command-ids macro-source)))
    (is (= ["whitespace" "clojure-lint" "clojure-format"
            "harness-controls" "macro-context-controls"
            "facade-context-controls" "changed-clojure-lint"]
           (command-ids context-source)))
    (is (= ["whitespace" "clojure-lint" "clojure-format"
            "facade-context-controls" "changed-clojure-lint"]
           (command-ids facade-source)))
    ;; tools/ci/kondo/config.edn imports the root Kondo configuration, so a
    ;; root config change affects both pinned hook/context observations.
    (is (= ["whitespace" "clojure-lint" "harness-controls"
            "macro-context-controls" "facade-context-controls"
            "changed-clojure-lint"]
           (command-ids root-kondo-config)))
    ;; Non-PR/broad selections and malformed or unknown selected data retain
    ;; the complete control suite instead of guessing a narrower dependency.
    (doseq [selection [full failed malformed unknown]]
      (is (= ["whitespace" "workflow-lint" "clojure-lint" "clojure-format"
              "harness-controls" "project-scope-runner-controls"
              "progress-controls" "macro-context-controls"
              "facade-context-controls"]
             (command-ids selection))
          (pr-str selection)))))

(deftest path-discovery-failure-cannot-green-static
  (let [base (apply str (repeat 40 "a"))
        selection {:kind :full
                   :reason :path-discovery-failed
                   :base base
                   :paths []
                   :clojure-paths []
                   :selection-error "synthetic malformed raw diff"}
        executed (atom [])
        summary (io/file "target/ci/static-summary.edn")
        bootstrap-summary (io/file "target/ci/bootstrap-summary.edn")]
    (try
      (with-redefs [ci/pull-request-selection (fn [] selection)
                    ci/execute! (fn [id _seconds _argv]
                                  (swap! executed conj id)
                                  {:id id :status :passed})]
        (is (= 1 (ci/run! "static")))
        (is (some #{"clojure-lint"} @executed))
        (is (not (some #{"changed-clojure-lint"} @executed)))
        (is (= 0 (ci/run! "bootstrap")))
        (is (some #{"cold-bootstrap-load"} @executed))
        (is (= ["static-selection-discovery" :failed]
               (let [results (edn/read-string (slurp summary))
                     failure (last results)]
                 [(:id failure) (:status failure)]))))
      (finally
        (doseq [file [summary bootstrap-summary]]
          (io/delete-file file true))))))

(deftest raw-git-selection-rejects-structural-document-lookalikes
  (is (seq (assert-git-selection! [["README.md" "# base\n"]]
                                  (fn [directory]
                                    (write-fixture-file! directory "README.md" "# changed\n"))
                                  true)))
  (doseq [path ["docs/phase-00-foundation-and-thesis/001-d0-uniform-vision-and-design-thesis.md"
                "docs/acceptance-dependencies.md"
                "bootstrap/clojure/test/uniform/reader/unreviewed-fixture.md"
                "docs/unreviewed.md"]]
    (let [changes (assert-git-selection! [["README.md" "# introduction\n"]
                                          [path "# base\n"]]
                                         (fn [directory]
                                           (write-fixture-file! directory "README.md" "# changed\n")
                                           (write-fixture-file! directory path "# changed\n"))
                                         false)]
      (is (= :full (:kind (ci/stage-selection changes))) path)
      (is (= :full (:kind (ci/leaf-selection-for-changes "portable" [] changes))) path)))
  (is (seq (assert-git-selection! [["README.md" "# base\n"]
                                   ["src/compiler.uform" "(seed)\n"]]
                                  (fn [directory]
                                    (git-fixture! directory ["rm" "-q" "src/compiler.uform"])
                                    (write-fixture-file! directory "README.md" "# changed\n"))
                                  false)))
  (is (seq (assert-git-selection! [["src/compiler.uform" "(seed)\n"]]
                                  (fn [directory]
                                    (git-fixture! directory ["rm" "-q" "src/compiler.uform"])
                                    (write-fixture-file! directory "notes.md" "# renamed\n"))
                                  false)))
  (is (seq (assert-git-selection! [["README.md" "# base\n"]]
                                  (fn [directory]
                                    (fixture-tool! directory ["chmod" "755" "README.md"] "" #{0}))
                                  false)))
  (is (seq (assert-git-selection! [["README.md" "# base\n"]]
                                  (fn [directory]
                                    (git-fixture! directory ["rm" "-q" "README.md"])
                                    (fixture-tool! directory ["ln" "-s" "docs.md" "README.md"] "" #{0}))
                                  false)))
  (is (seq (assert-git-selection! [["baseline.txt" "base\n"]]
                                  (fn [directory]
                                    (write-fixture-file! directory "script.md" "# executable\n")
                                    (fixture-tool! directory ["chmod" "755" "script.md"] "" #{0}))
                                  false))))

(deftest pr-comparison-uses-the-tested-merge-parent
  (let [stale-base (apply str (repeat 40 "a"))
        current-main (apply str (repeat 40 "b"))
        pr-head (apply str (repeat 40 "c"))]
    (is (= current-main (ci/comparison-base "pull_request" stale-base pr-head
                                            [current-main pr-head])))
    (is (= stale-base (ci/comparison-base "push" stale-base nil
                                          [current-main pr-head])))
    (doseq [parents [[] [pr-head] [current-main stale-base]
                     [current-main pr-head stale-base]]]
      (is (thrown? Exception (ci/comparison-base "pull_request" stale-base pr-head parents))))
    (is (thrown? Exception (ci/comparison-base "pull_request" stale-base nil
                                               [current-main pr-head])))))

(deftest shallow-pr-merge-retains-parents-diff-trees-and-base-blobs
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "uniform-ci-shallow-pr-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        remote (io/file root "remote")
        work (io/file root "work")
        clone (io/file root "clone")]
    (.mkdirs remote)
    (.mkdirs work)
    (.mkdirs clone)
    (try
      (git-fixture! remote ["init" "--bare" "-q"])
      (initialize-git-fixture! work)
      (git-fixture! work ["remote" "add" "origin" (.getPath remote)])
      (write-fixture-file! work "seed.txt" "seed\n")
      (let [seed (commit-fixture! work "seed")]
        (write-fixture-file! work "base.txt" "base\n")
        (let [base (commit-fixture! work "base")]
          (git-fixture! work ["branch" "-M" "main"])
          (git-fixture! work ["push" "-q" "origin" "main"])
          (git-fixture! work ["switch" "-c" "feature"])
          (write-fixture-file! work "feature.txt" "feature\n")
          (let [feature (commit-fixture! work "feature")]
            (git-fixture! work ["push" "-q" "origin" "feature"])
            (git-fixture! work ["switch" "main"])
            (git-fixture! work ["merge" "--no-ff" "--no-edit" "feature"])
            (let [merge (str/trim (git-fixture! work ["rev-parse" "HEAD"]))]
              (is (not= merge feature))
              (git-fixture! work ["push" "-q" "origin" "main"])
              (git-fixture! clone ["init" "-q"])
              (git-fixture! clone ["remote" "add" "origin" (.getPath remote)])
              (git-fixture! clone ["fetch" "-q" "--no-tags" "--depth=2" "origin"
                                   "refs/heads/main:refs/remotes/origin/main"])
              (git-fixture! clone ["checkout" "-q" "--detach" "refs/remotes/origin/main"])
              (is (= merge (str/trim (git-fixture! clone ["rev-parse" "HEAD"]))))
              (is (= "true\n" (git-fixture! clone ["rev-parse" "--is-shallow-repository"])))
              (is (= [base feature]
                     (vec (str/split (str/trim (git-fixture! clone
                                                             ["show" "-s" "--format=%P" "HEAD"]))
                                     #"\s+"))))
              (let [changes (ci/parse-raw-diff
                             (git-fixture! clone ["diff" "--raw" "--no-renames" "-z"
                                                  base "HEAD"]))]
                (is (= #{"feature.txt"} (set (map :path changes)))))
              (is (= "base\n" (git-fixture! clone ["show" (str base ":base.txt")])))
              (is (= "feature\n" (git-fixture! clone ["show" (str feature ":feature.txt")])))
              ;; A pinned commit older than the direct merge parents is not
              ;; available in this shallow checkout; jobs that need such pins
              ;; must retain a full-history checkout.
              (is (thrown? Exception
                           (git-fixture! clone ["show" (str seed ":seed.txt")])))))))
      (finally
        (delete-fixture-tree! root)))))

(deftest platform-leaves-partition-the-entire-strict-catalog
  (binding [*command-line-args* nil]
    (load-file "bootstrap/clojure/test/uniform/bootstrap_free_leaf_test_runner.clj"))
  (let [catalog (var-get (requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/catalog))
        portable (ci/leaf-selection "portable" catalog)
        darwin (ci/leaf-selection "darwin" catalog)]
    (is (= 52 (count portable)))
    (is (= ["darwin-publication"] (mapv :id darwin)))
    (is (= (set catalog) (set (concat portable darwin))))
    (is (= (count catalog) (count (concat portable darwin))))
    (is (thrown? Exception (ci/leaf-selection "unknown" catalog)))
    (is (nil? (find-ns 'uniform.bootstrap)))))

(deftest leaf-jobs-load-the-catalog-once
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-leaf-catalog-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        catalog [{:id "portable-leaf" :namespace 'fixture.portable-test}
                 {:id "darwin-publication" :namespace 'fixture.darwin-test}]
        catalog-loads (atom 0)
        launched (atom nil)]
    (try
      (with-redefs [ci/output (.getPath directory)
                    ci/pull-request-selection (constantly {:kind :full :reason :non-pull-request})
                    ci/load-leaf-catalog (fn [] (swap! catalog-loads inc) catalog)
                    ci/execute! (fn [_id _timeout argv]
                                  (reset! launched argv)
                                  {:status :passed})]
        (doseq [[platform namespace] [["portable" "fixture.portable-test"]
                                      ["darwin" "fixture.darwin-test"]]]
          (let [argv (ci/command "512m" "-M:leaf-test" "--namespace" namespace)]
            (reset! catalog-loads 0)
            (is (= 0 (ci/run-mode! (str "leaves-" platform))))
            (is (= argv @launched) platform)
            (is (= 1 @catalog-loads) platform)
            (is (= argv (ci/leaf-command platform)) platform)
            (is (= 2 @catalog-loads) platform)
            (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Empty platform leaf selection"
                                  (ci/leaf-command platform {:leaf-selection {:entries []}})))
            (is (= 2 @catalog-loads) platform))))
      (finally (delete-fixture-tree! directory)))))

(deftest affected-leaves-follow-reviewed-source-closures
  (let [catalog (ci/load-leaf-catalog)
        entry (fn [id] (some #(when (= id (:id %)) %) catalog))
        change (fn [path] {:old-mode "100644" :new-mode "100644"
                           :status "M" :path path})
        select (fn [platform paths]
                 (ci/leaf-selection-for-changes platform catalog (mapv change paths)))
        scalar (entry "c2-reader-scalar-spans")
        darwin (entry "darwin-publication")
        scalar-result (select "portable" [(:test-path scalar)])
        source-result (select "portable" [(:source-path scalar)])
        dependent-result
        (select "portable"
                ["bootstrap/clojure/src/uniform/c2_reader_product_projection/policy.clj"])
        docs-result (select "portable" ["README.md"])
        darwin-result (select "darwin" [(:test-path darwin)])
        portable-darwin-result (select "portable" [(:test-path darwin)])
        checked-owner-result
        (select "portable"
                ["language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"])
        c7-owner-result
        (select "portable"
                ["language/compiler/src/uniform/compiler/c7_type_checker_engine.uform"])
        checked-owner-mixed-result
        (select "portable"
                ["language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"
                 "bootstrap/clojure/src/uniform/not-in-catalog.clj"])
        checked-owner-markdown-result
        (select "portable"
                ["language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"
                 "README.md"])
        checked-owner-leaf-result
        (select "portable"
                ["language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"
                 (:test-path (entry "c7-type-checker"))])
        unmapped-stage-owner-result
        (select "portable" ["language/compiler/src/uniform/checked_core.uform"])
        unknown-result (select "portable" ["bootstrap/clojure/src/uniform/not-in-catalog.clj"])
        mode-result (ci/leaf-selection-for-changes
                     "portable" catalog
                     [{:old-mode "100644" :new-mode "100755" :status "M"
                       :path (:test-path scalar)}])
        empty-result (ci/leaf-selection-for-changes "portable" catalog [])
        delete-result (ci/leaf-selection-for-changes
                       "portable" catalog
                       [{:old-mode "100644" :new-mode "000000" :status "D"
                         :path (:test-path scalar)}])
        markdown-delete-result
        (ci/leaf-selection-for-changes
         "portable" catalog
         [{:old-mode "100644" :new-mode "000000" :status "D" :path "README.md"}])
        markdown-rename-result
        (ci/leaf-selection-for-changes
         "portable" catalog
         [{:old-mode "100644" :new-mode "100644" :status "R" :path "README.md"}])
        markdown-mode-result
        (ci/leaf-selection-for-changes
         "portable" catalog
         [{:old-mode "100644" :new-mode "100755" :status "M" :path "README.md"}])
        cross-cutting-result (select "portable" ["tools/ci/run.clj"])
        ids (fn [result] (set (map :id (:entries result))))]
    (is (= :selected (:kind scalar-result)))
    (is (= #{"c2-reader-scalar-spans"} (ids scalar-result)))
    (is (= :selected (:kind source-result)))
    (is (contains? (ids source-result) "c2-reader-scalar-spans"))
    (is (= :selected (:kind dependent-result)))
    (is (contains? (ids dependent-result) "c2-reader-product-projection"))
    (is (contains? (ids dependent-result) "c2-reader-scalar-spans"))
    (is (not (contains? (ids scalar-result) "c10-safety-analysis")))
    (is (= :docs-only (:kind docs-result)))
    (is (empty? (:entries docs-result)))
    (is (= ["darwin-publication"] (mapv :id (:entries darwin-result))))
    (is (= :selected (:kind portable-darwin-result)))
    (is (empty? (:entries portable-darwin-result)))
    (doseq [result [checked-owner-result c7-owner-result checked-owner-markdown-result]]
      (is (= :selected (:kind result)))
      (is (empty? (:entries result))))
    (is (= :selected (:kind checked-owner-leaf-result)))
    (is (= ["c7-type-checker"] (mapv :id (:entries checked-owner-leaf-result))))
    (is (= :full (:kind checked-owner-mixed-result)))
    (is (= 52 (count (:entries checked-owner-mixed-result))))
    (is (= :full (:kind unmapped-stage-owner-result)))
    (is (= 52 (count (:entries unmapped-stage-owner-result))))
    (is (= :full (:kind unknown-result)))
    (is (= 52 (count (:entries unknown-result))))
    (is (= :full (:kind mode-result)))
    (is (= 52 (count (:entries mode-result))))
    (doseq [result [empty-result delete-result markdown-delete-result
                    markdown-rename-result markdown-mode-result cross-cutting-result]]
      (is (= :full (:kind result)))
      (is (= 52 (count (:entries result)))))))

(deftest leaf-closure-fails-closed-for-unsupported-dependencies
  (is (= ['uniform.foo]
         (vec (ci/leaf-required-namespaces
               (read-string "(ns demo (:require [uniform.foo :as foo]))")))))
  (doseq [source ["(ns demo (:use [uniform.foo]))"
                  "(ns demo (:require (uniform.foo [bar :as bar])))"
                  "(ns demo (:require [some.dynamic (resolve x)]))"
                  "(ns demo (:require [uniform.foo (if true :as :refer)]))"
                  "(ns demo (:require [uniform.foo :as]))"
                  "(ns demo (:require [uniform.foo :refer :bad]))"]]
    (is (thrown? Exception
                 (doall (ci/leaf-required-namespaces (read-string source))))
        source))
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-leaf-closure-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        path (.getPath (io/file directory "synthetic.clj"))]
    (try
      (doseq [dependency-form [":ci.run/eof\n(require 'uniform.hidden)"
                               ":ci.run/eof\n(load \"uniform/hidden\")"]]
        (spit path (str "(ns demo)\n" dependency-form "\n"))
        (with-redefs [ci/leaf-namespace-path (constantly path)]
          (is (thrown? Exception
                       (ci/leaf-require-closure {:namespace 'demo
                                                 :source-path path
                                                 :test-path path})))))
      (finally
        (doseq [file (reverse (file-seq directory))]
          (io/delete-file file true)))))
  (let [catalog (ci/load-leaf-catalog)
        change {:old-mode "100644" :new-mode "100644"
                :status "M" :path "bootstrap/clojure/test/uniform/c2_reader_scalar_spans_test.clj"}]
    (with-redefs [ci/leaf-require-closure
                  (fn [_] (throw (ex-info "synthetic closure failure" {})))]
      (let [result (ci/leaf-selection-for-changes "portable" catalog [change])]
        (is (= :full (:kind result)))
        (is (= :leaf-closure-failed (:reason result)))
        (is (= 52 (count (:entries result))))))))

(deftest leaf-closure-fails-closed-for-use-and-clojure-core-loader-bindings
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-loader-closure-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        provider (str (io/file directory "provider.clj"))
        hidden (str (io/file directory "hidden.clj"))
        catalog [{:id "provider" :namespace 'uniform.provider
                  :source-path provider :test-path provider}
                 {:id "hidden" :namespace 'uniform.hidden
                  :source-path hidden :test-path hidden}]
        change {:old-mode "100644" :new-mode "100644"
                :status "M" :path provider}
        hidden-sources ["(ns uniform.hidden)\n(use 'uniform.digest)\n"
                        "(ns uniform.hidden)\n(clojure.core/use 'uniform.digest)\n"
                        "(ns uniform.hidden (:require [clojure.core :as core]))\n(core/require 'uniform.digest)\n"
                        "(ns uniform.hidden (:require [clojure.core :rename {require core/require}]))\n(core/require 'uniform.digest)\n"
                        "(ns uniform.hidden (:refer-clojure :rename {require hidden-require}))\n(hidden-require 'uniform.digest)\n"]]
    (try
      (spit provider "(ns uniform.provider)\n")
      (with-redefs [ci/leaf-namespace-path
                    (fn [namespace-symbol]
                      (case namespace-symbol
                        uniform.provider provider
                        uniform.hidden hidden
                        (throw (ex-info "Unexpected fixture namespace"
                                        {:namespace namespace-symbol}))))]
        (doseq [source hidden-sources]
          (spit hidden source)
          (let [result (ci/leaf-selection-for-changes "portable" catalog [change])]
            (is (= :full (:kind result)) (pr-str source))
            (is (= :leaf-closure-failed (:reason result)) (pr-str source))
            (is (= 2 (count (:entries result))) (pr-str source)))))
      (finally
        (doseq [file (reverse (file-seq directory))]
          (io/delete-file file true))))))

(deftest leaf-selection-reuses-parsed-forms-within-one-invocation
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-leaf-cache-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        path (fn [name] (.getPath (io/file directory name)))
        a-source (path "a.clj")
        b-source (path "b.clj")
        shared-source (path "shared.clj")
        a-test (path "a_test.clj")
        b-test (path "b_test.clj")
        namespace-paths {'uniform.a a-source
                         'uniform.b b-source
                         'uniform.shared shared-source}
        catalog [{:id "leaf-a" :namespace 'uniform.a
                  :source-path a-source :test-path a-test}
                 {:id "leaf-b" :namespace 'uniform.b
                  :source-path b-source :test-path b-test}]
        change {:old-mode "100644" :new-mode "100644"
                :status "M" :path a-test}
        read-count (atom 0)
        original-source-forms ci/leaf-source-forms]
    (try
      (spit a-source "(ns uniform.a (:require [uniform.shared :as shared]))\n")
      (spit b-source "(ns uniform.b (:require [uniform.shared :as shared]))\n")
      (spit shared-source "(ns uniform.shared)\n")
      (with-redefs [ci/leaf-namespace-path
                    (fn [namespace-symbol]
                      (or (get namespace-paths namespace-symbol)
                          (throw (ex-info "Unexpected fixture namespace"
                                          {:namespace namespace-symbol}))))
                    ci/leaf-source-forms
                    (fn [source-path]
                      (swap! read-count inc)
                      (original-source-forms source-path))]
        (let [first-result (ci/leaf-selection-for-changes "portable" catalog [change])]
          (is (= :selected (:kind first-result)))
          (is (= #{"leaf-a"} (set (map :id (:entries first-result)))))
          (is (= 3 @read-count))
          ;; A second invocation gets a fresh cache and must observe the
          ;; changed dependency instead of reusing the previous parse.
          (spit shared-source "(ns uniform.shared (:use [uniform.bad]))\n")
          (let [second-result (ci/leaf-selection-for-changes
                               "portable" catalog [change])]
            (is (= :full (:kind second-result)))
            (is (= :leaf-closure-failed (:reason second-result)))
            (is (= 5 @read-count))
            (is (= 2 (count (:entries second-result)))))))
      (finally
        (delete-fixture-tree! directory)))))

(deftest success-cleans-owned-descendants
  (let [child (ci/command "128m" "-M" "-e" "(Thread/sleep 30000)")
        expression (str "(let [p (.start (ProcessBuilder. " (pr-str child) "))] "
                        "(spit \"target/ci/orphan.pid\" (.pid p)) (Thread/sleep 2000))")
        result (ci/execute! "positive-orphan-cleanup" 20
                            (ci/command "128m" "-M" "-e" expression))
        child-pid (read-string (slurp "target/ci/orphan.pid"))]
    (is (= :passed (:status result)))
    (is (some #{child-pid} (:descendant-pids result)))
    (is (not (alive? child-pid)))
    (is (not (alive? (:pid result))))))

(deftest receipts-preserve-failure-and-launch-errors
  (is (= :failed (:status (ci/execute! "negative-exit" 15
                                       (ci/command "128m" "-M" "-e" "(System/exit 7)")))))
  (is (= 7 (:exit-code (read-string (slurp "target/ci/negative-exit.edn")))))
  (is (= :launch-error (:status (ci/execute! "negative-launch" 1
                                             ["/nonexistent/ci-command"])))))

(deftest execute-output-keeps-success-quiet-and-failure-bounded
  (let [success-output
        (with-out-str
          (let [result (ci/execute!
                        "output-success-bounded" 15
                        (ci/command "128m" "-M" "-e"
                                    "(println \"success-payload\")"))]
            (is (= :passed (:status result)))))
        failure-output
        (with-out-str
          (let [result (ci/execute!
                        "output-failure-bounded" 15
                        (ci/command "128m" "-M" "-e"
                                    "(do (println (apply str (repeat 10000 \\x))) (System/exit 7))"))]
            (is (= :failed (:status result)))))
        success-log (slurp "target/ci/output-success-bounded.log")
        failure-log (slurp "target/ci/output-failure-bounded.log")]
    (is (str/includes? success-output "CI command output-success-bounded finished :passed exit 0"))
    (is (not (str/includes? success-output "success-payload")))
    (is (< (count success-output) 1000))
    (is (str/includes? failure-output "CI command output-failure-bounded finished :failed exit 7"))
    (is (str/includes? failure-output "CI log preview:"))
    (is (str/includes? failure-output "[log preview truncated"))
    (is (< (count failure-output) 6000))
    (is (str/includes? success-log "success-payload"))
    (is (str/includes? failure-log "xxxxxxxx"))))

(deftest log-preview-counts-multibyte-characters
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-output-preview-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        exact-file (io/file directory "exact.log")
        extra-file (io/file directory "extra.log")
        exact-content (apply str (repeat 4096 "\u00e9"))
        extra-content (str exact-content "\u00e9")
        preview-fn (ns-resolve 'ci.run 'log-preview)
        marker "[log preview truncated"]
    (try
      (spit exact-file exact-content :encoding "UTF-8")
      (spit extra-file extra-content :encoding "UTF-8")
      (let [exact-preview (preview-fn exact-file)
            extra-preview (preview-fn extra-file)]
        (is (= 8192 (.length exact-file)))
        (is (= exact-content exact-preview))
        (is (str/starts-with? extra-preview exact-content))
        (is (str/includes? extra-preview marker)))
      (finally
        (delete-fixture-tree! directory)))))

(deftest log-preview-reads-short-chunks-without-unbounded-read
  (let [preview-fn (ns-resolve 'ci.run 'read-log-preview)
        source (apply str (repeat 10000 "x"))
        source-length (count source)
        offset (atom 0)
        reader (proxy [java.io.Reader] []
                 (read [buffer start _length]
                   (let [position @offset]
                     (if (= position source-length)
                       -1
                       (do
                         (aset-char buffer start (.charAt source position))
                         (swap! offset inc)
                         1))))
                 (close [] nil))
        preview (preview-fn reader "short-read.log")]
    (is (= 4097 @offset))
    (is (str/starts-with? preview (apply str (repeat 4096 "x"))))
    (is (str/includes? preview
                       "[log preview truncated; full log: short-read.log]"))))

(deftest timeout-is-a-failure
  (let [result (ci/execute! "negative-timeout" 1
                            (ci/command "128m" "-M" "-e" "(Thread/sleep 30000)"))]
    (is (= :timeout (:status result)))
    (is (not (alive? (:pid result)))))
  (is (= 124 (:exit-code (read-string (slurp "target/ci/negative-timeout.edn"))))))

(deftest fatal-wait-failure-cleans-the-owned-process-before-rethrowing
  (let [process (.start (doto (ProcessBuilder. ^java.util.List
                               ["/bin/sh" "-c" "sleep 30"])))
        fatal (OutOfMemoryError. "injected fatal wait failure")
        wait-var (ns-resolve 'uniform.process-supervision 'wait-for-process!)]
    (try
      (let [thrown (with-redefs-fn
                     {wait-var (fn [& _] (throw fatal))}
                     #(try
                        (ci/await! process 1)
                        nil
                        (catch Throwable error error)))]
        (is (identical? fatal thrown))
        (is (false? (.isAlive process))))
      (finally
        (when (.isAlive process)
          (try (ci/stop! process []) (catch Throwable _ nil)))
        (.waitFor process 5 java.util.concurrent.TimeUnit/SECONDS)))))

(deftest wait-error-is-failed-rather-than-timeout
  (let [process (.start (doto (ProcessBuilder. ^java.util.List
                               ["/bin/sh" "-c" "sleep 30"])))
        wait-var (ns-resolve 'uniform.process-supervision 'wait-for-process!)]
    (try
      (let [result (with-redefs-fn
                     {wait-var (fn [& _]
                                 {:completed? false
                                  :interrupted? true
                                  :error "injected wait interruption"})}
                     #(ci/await! process 1))]
        (is (= :failed (:status result)) result)
        (is (= 1 (:exit-code result)) result))
      (finally
        (when (.isAlive process) (.destroyForcibly process))
        (.waitFor process 5 java.util.concurrent.TimeUnit/SECONDS)))))

(deftest incomplete-tracked-cleanup-cannot-be-reported-as-a-pass
  (let [process (.start (ProcessBuilder. ^java.util.List
                         ["/bin/sh" "-c" "exit 0"]))
        finalize-var (ns-resolve 'uniform.process-supervision
                                 'finalize-owned-process!)]
    (try
      (let [result (with-redefs-fn
                     {finalize-var
                      (fn [_ _]
                        {:tracked-complete? false
                         :root-alive? true
                         :descendants-alive 1
                         :survivor-pids [7002]
                         :descendant-pids []})}
                     #(ci/await! process 1))]
        (is (= :failed (:status result)) result)
        (is (= 1 (:exit-code result)) result))
      (finally
        (when (.isAlive process) (.destroyForcibly process))
        (.waitFor process 5 java.util.concurrent.TimeUnit/SECONDS)))))

(deftest resource-context-preserves-real-bindings-and-diagnostic-identity
  (let [directory (.toFile (java.nio.file.Files/createTempDirectory
                            "uniform-ci-context-" (make-array java.nio.file.attribute.FileAttribute 0)))
        holder "bootstrap/clojure/src/uniform/bootstrap_impl/holder.clj"
        foreign "bootstrap/clojure/src/uniform/bootstrap_impl/foreign.clj"
        selected "bootstrap/clojure/src/uniform/bootstrap_impl/selected.clj"
        header "(ns uniform.bootstrap (:require [clojure.string :as str]) (:import [java.io File]))\n"
        body "(let [token (nth captured 0)]\n(defn selected [] [token (str/join [] [\"ok\"]) (File. \".\")]))\n"
        observe (fn [holder-text selected-text]
                  (let [view (context/assemble!
                              directory
                              {:paths [context/bootstrap holder foreign selected]
                               :inputs (into {} (map (fn [[path text]] [path (.getBytes ^String text "UTF-8")])
                                                     {context/bootstrap header holder holder-text
                                                      foreign "(ns separate.context)\n(def unrelated 1)\n"
                                                      selected selected-text}))})
                        raw (edn/read-string
                             (fixture-tool! directory
                                            ["clj-kondo" "--repro" "--cache" "false" "--config"
                                             "{:output {:format :edn}}" "--lint" "-"] (slurp (:file view)) #{0 2 3}))]
                    {:view view :findings (mapv #(context/remap! view %) (:findings raw))}))]
    (try
      (let [positive (observe "(def captured [1])\n" body)]
        (is (empty? (:findings positive)) (pr-str positive))
        (is (= 4 (count (get-in positive [:view :inputs]))))
        (let [crlf (observe "(def captured [1])\r\n" (str/replace body "\n" "\r\n"))
              bad-alias (observe "(def captured [1])\r\n"
                                 (-> body (str/replace "str/join" "missing-alias/join")
                                     (str/replace "\n" "\r\n")))
              finding (first (filter #(= :unresolved-namespace (:type %)) (:findings bad-alias)))]
          (is (empty? (:findings crlf)) (pr-str crlf))
          (is (= [selected 2 2] ((juxt :filename :row :end-row) finding))))
        (is (thrown? clojure.lang.ExceptionInfo
                     (observe "(def captured [1])\r" (str/replace body "\n" "\r"))))
        (doseq [[holder-text source expected]
                [["(def wrong-name [1])\n" body :unresolved-symbol]
                 ["(def captured [1])\n" (str/replace body "str/join" "missing-alias/join") :unresolved-namespace]
                 ["(def captured [1])\n" (str/replace body "token (nth" "unused 1 token (nth") :unused-binding]
                 ["(def captured [1])\n" (str/replace body "(File. \".\")" "(missing-function)") :unresolved-symbol]]]
          (let [findings (:findings (observe holder-text source))
                finding (first (filter #(= expected (:type %)) findings))]
            (is (= selected (:filename finding)) (pr-str findings))
            (is (<= 1 (:row finding) (:end-row finding) 2))))
        (let [view (:view positive)
              gap (dec (:start (last (:spans view))))]
          (is (thrown? clojure.lang.ExceptionInfo
                       (context/remap! view {:row gap :end-row gap :col 1 :end-col 2})))
          (is (thrown? clojure.lang.ExceptionInfo
                       (context/remap! view {:row 1 :end-row 1000 :col 1 :end-col 2})))))
      (is (thrown? clojure.lang.ExceptionInfo (context/resource-path! "uniform/bootstrap_impl/../outside.clj")))
      (is (thrown? clojure.lang.ExceptionInfo (context/plan! (constantly (.getBytes "changed loader" "UTF-8")))))
      (finally
        (doseq [file (reverse (file-seq directory))] (.delete file))))))

(deftest context-recipe-and-resource-boundaries-fail-closed
  (let [bytes #(.getBytes ^String % "UTF-8")
        entry "(ns uniform.bootstrap)\n(clojure.core/require 'uniform.bootstrap-impl.loader)\n(uniform.bootstrap-impl.loader/load-components! \"uniform/bootstrap_impl/load_order.edn\")\n"
        inputs {context/bootstrap (bytes entry)
                context/loader (context/local-bytes! context/loader)
                context/manifest (bytes "[{:resource \"uniform/bootstrap_impl/a.clj\"} {:resource \"uniform/bootstrap_impl/b.clj\"}]")
                (str context/source-root "uniform/bootstrap_impl/a.clj") (bytes "(def captured [1])\n")
                (str context/source-root "uniform/bootstrap_impl/b.clj") (bytes "(def value (first captured))\n")}
        read-bytes (fn [inputs] (fn [path] (or (get inputs path) (throw (ex-info "Missing fixture" {:path path})))))]
    (is (= 3 (count (:paths (context/plan! (read-bytes inputs))))))
    (is (true? (context/whole-context-path? context/semantic-late-manifest)))
    (is (= (:paths (context/plan! (read-bytes inputs)))
           (:paths (context/selected-plan! (read-bytes inputs) [context/semantic-late-manifest]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (context/selected-plan! (read-bytes inputs)
                                         [(str context/source-root "uniform/bootstrap_impl/unregistered.edn")])))
    (doseq [changed [(str/replace entry "(uniform.bootstrap-impl.loader/load-components! \"uniform/bootstrap_impl/load_order.edn\")" "")
                     (str/replace entry "load_order.edn" "different.edn")
                     (str "(uniform.bootstrap-impl.loader/load-components! \"uniform/bootstrap_impl/load_order.edn\")\n" entry)]]
      (is (thrown? clojure.lang.ExceptionInfo
                   (context/plan! (read-bytes (assoc inputs context/bootstrap (bytes changed)))))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (context/plan! (read-bytes (update inputs context/manifest
                                                    #(bytes (str (String. ^bytes % "UTF-8") " []")))))))
    ;; The concatenation is balanced, but each Compiler/load input is invalid.
    (is (= 1 (count (context/source-forms! "combined" (bytes "(do (def captured [1])\n(def value (first captured)))\n")))))
    (is (thrown? Exception
                 (context/plan! (read-bytes (assoc inputs
                                                   (str context/source-root "uniform/bootstrap_impl/a.clj") (bytes "(do (def captured [1])\n")
                                                   (str context/source-root "uniform/bootstrap_impl/b.clj") (bytes "(def value (first captured)))\n"))))))
    (is (thrown? Exception (context/source-forms! "reader-eval" (bytes "#=(+ 1 2)"))))
    (is (nil? (find-ns 'uniform.bootstrap)))))

(deftest source-reader-resolves-ns-keywords-without-evaluation
  (let [source-ns 'uniform.ci-lint-reader-regression
        bytes #(.getBytes ^String % "UTF-8")
        source (str "(ns " source-ns " (:require [clojure.test :as test]))\n"
                    "(def test-fixture-key ::test/once-fixtures)\n"
                    "(def local-key ::local)\n")
        forms (context/source-forms! "reader-aliases" (bytes source))]
    (is (= :clojure.test/once-fixtures
           (nth (second forms) 2)))
    (is (= :uniform.ci-lint-reader-regression/local
           (nth (nth forms 2) 2)))
    (is (thrown? Exception
                 (context/source-forms!
                  "unknown-reader-alias"
                  (bytes (str "(ns " source-ns ")\n"
                              "(def missing ::unknown/key)\n")))))
    (is (nil? (find-ns source-ns)))))

(deftest bootstrap-selection-runs-historical-input-controls-only-at-boundary
  (let [command-ids (fn [selection]
                      (mapv first (ci/commands-for-selection "bootstrap" selection)))
        has-input-controls? (fn [selection]
                              (some #{"bootstrap-input-controls"}
                                    (command-ids selection)))
        ordinary-reader {:kind :selected
                         :paths ["bootstrap/clojure/src/uniform/reader.clj"]}
        boundary-paths ["contracts/bootstrap-inputs.edn"
                        "deps.edn"
                        ".github/workflows/ci.yml"
                        "tools/ci/run.clj"
                        "tools/ci/run_test.clj"
                        "bootstrap/clojure/src/uniform/bootstrap/rebuild/inputs.clj"
                        "bootstrap/clojure/test/uniform/bootstrap/rebuild/inputs_test.clj"
                        "bootstrap/clojure/fixtures/accepted/profile-accepted-meta.uform"
                        "bootstrap/clojure/fixtures/rejected/core-unknown-form.uform"
                        "bootstrap/clojure/src/uniform/digest.clj"
                        "bootstrap/clojure/src/uniform/process_supervision.clj"
                        "bootstrap/clojure/test/uniform/development_test_runner.clj"]
        selected-boundary (fn [path] {:kind :selected :paths [path]})
        full {:kind :full :reason :path-discovery-failed :paths []}
        unknown {:kind :selected :paths ["src/new-owner.clj"]}
        docs-only {:kind :docs-only :paths ["README.md"]}]
    (let [ordinary-catalog (ci/commands-for-selection "bootstrap" ordinary-reader)
          ordinary-commands (mapv first ordinary-catalog)]
      (is (some #{"reader-regression"} ordinary-commands))
      (let [[_ _ args] (some #(when (= "reader-regression" (first %)) %) ordinary-catalog)]
        (is (every? (set args) ["uniform.reader.selectors-test"
                                "uniform.reader.conditionals-test"
                                "uniform.reader.projection-test"
                                "uniform.reader.portable-api-test"
                                "uniform.reader.hosted-build-test"
                                "uniform.reader.compiler-source-test"
                                "uniform.cli.destination-test"
                                "uniform.tooling.reader-conditionals-test"])))
      (is (some #{"syntax-regression"} ordinary-commands))
      (is (= [["compiler-controls" 240
               (ci/command "2g" "-M:dev-test"
                           "--namespace" "uniform.compiler-probe-test"
                           "--namespace" "uniform.formal.replay-test"
                           "--namespace" "uniform.stage2-plan-compiler-test")]]
             (filterv #(= "compiler-controls" (first %)) ordinary-catalog)))
      (is (not (has-input-controls? ordinary-reader)))
      (let [[syntax-id syntax-timeout syntax-argv]
            (some #(when (= "syntax-regression" (first %)) %) ordinary-catalog)]
        (is (= "syntax-regression" syntax-id))
        (is (= 600 syntax-timeout))
        (is (= (ci/command "2g" "-M:dev-test"
                           "--namespace" "uniform.syntax.pipeline-test"
                           "--namespace" "uniform.syntax.owner-calls-test"
                           "--namespace" "uniform.bootstrap-compatibility.c3-test"
                           "--namespace" "uniform.reader.inspection-test"
                           "--namespace" "uniform.self-hosting.sh04-fresh-c2-construction-test"
                           "--namespace" "uniform.self-hosting.sh04-form-index-test"
                           "--namespace" "uniform.self-hosting.sh04-literal-index-test")
               syntax-argv))))
    (doseq [path boundary-paths]
      (is (ci/bootstrap-input-control-path? path) path)
      (is (has-input-controls? (selected-boundary path)) path))
    (is (has-input-controls? full))
    (is (has-input-controls? unknown))
    (is (has-input-controls? nil))
    (is (not (has-input-controls? docs-only)))))

(deftest exact-selection-validates-all-names-before-running
  (let [invoked (atom false)
        selected-test "ci.run-test/bootstrap-selection-runs-historical-input-controls-only-at-boundary"
        result (with-redefs [run-selected-tests!
                             (fn [_]
                               (reset! invoked true)
                               {:test 1 :pass 1 :fail 0 :error 0})]
                 (run-exact-selection! [exact-selector
                                        selected-test
                                        "ci.run-test/exact-selection-missing-test"]))]
    (is (= {:test 0 :pass 0 :fail 1 :error 0} result))
    (is (false? @invoked))))

(deftest exact-selection-does-not-swallow-execution-ex-info
  (let [selected-test "ci.run-test/bootstrap-selection-runs-historical-input-controls-only-at-boundary"]
    (with-redefs [run-selected-tests!
                  (fn [_] (throw (ex-info "selected test failed" {:phase :execution})))]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo
                            #"selected test failed"
                            (run-exact-selection! [exact-selector selected-test]))))))

(deftest exact-selection-preserves-fixtures-and-report-counters
  (let [once-calls (atom 0)
        each-calls (atom 0)
        body-calls (atom 0)
        fixture-ns (create-ns (symbol (str "ci.run-test.fixture-" (gensym))))
        test-body (fn []
                    (is (= 1 (swap! body-calls inc))))
        test-var (intern fixture-ns 'fixture-test test-body)]
    (try
      (alter-meta! test-var assoc :test test-body)
      (alter-meta! fixture-ns assoc
                   :clojure.test/once-fixtures
                   [(fn [f] (swap! once-calls inc) (f))]
                   :clojure.test/each-fixtures
                   [(fn [f] (swap! each-calls inc) (f))])
      (let [result (run-selected-tests! [test-var])]
        (is (= {:test 1 :pass 1 :fail 0 :error 0} result))
        (is (= 1 @once-calls))
        (is (= 1 @each-calls))
        (is (= 1 @body-calls)))
      (finally
        (remove-ns (ns-name fixture-ns))))))

(deftest no-argument-dispatch-keeps-full-suite-namespaces
  (let [summary {:test 2 :pass 2 :fail 0 :error 0}
        calls (atom [])]
    (with-redefs [run-tests (fn [& namespaces]
                              (swap! calls conj namespaces)
                              summary)]
      (is (= summary (run-command! nil)))
      (is (= [['ci.run-test 'ci.lint-context-test]] @calls)))))

(let [result (if (seq *command-line-args*)
               (run-command! *command-line-args*)
               (run-command! nil))]
  (System/exit (if (zero? (+ (:fail result) (:error result))) 0 1)))
