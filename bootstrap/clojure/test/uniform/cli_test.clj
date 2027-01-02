(ns uniform.cli-test
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.cli :as cli]
            [uniform.cli.diagnostic-presentation :as diagnostic-presentation]
            [uniform.cli.dispatch :as dispatch]
            [uniform.cli.entrypoint :as entrypoint]))

(defn- expected-version-record
  [packaged?]
  {:command "uniform"
   :phase (if packaged? "P18-T02" "P18-T01")
   :bootstrap-hosted? true
   :packaged-jvm-cli? packaged?
   :seedless-release? false
   :executable-command-contract? true
   :executable-command-contract-scope :established-bootstrap-subset
   :experimental-verified-mir-c-route
   {:status :implementation-present-public-exposure-disabled
    :experiment-state :proposed
    :exposure :internal-only
    :public-command-route? false
    :excluded-from-executable-command-contract-credit? true
    :governance-conforming? false
    :t1-cli-conformance? false
    :p18-t04-proof-credited? false
    :public-target-support-claim? false}
   :delegates-to
   (if packaged?
     "java -Duniform.packaged.jvm.cli=true -cp target/development-loop-batches/phase-18/jvm-cli/uniform-jvm-cli.jar:<clojure-runtime-classpath> clojure.main -m uniform.cli.launcher"
     "clojure -M:uniform")
   :replaced-by "Phase 18 self-hosted release artifact"})

(defn- expected-help-text
  [packaged?]
  (str
   "uniform bootstrap-hosted command\n\n"
   "Usage:\n"
   "  uniform --version\n"
   "  uniform help\n"
   (when-not packaged?
     (str "  uniform prove PROOF.uform --request REQUEST.uform [--library LIB.uform]... [--replay RECEIPT.edn]\n"
          "    (source-only formal proof replay, no safety check elision)\n"
          "  uniform inspect <file.uform> [--destination <file.edn>]\n"
          "  uniform fmt <file.uform> [--destination <file.edn>]\n"
          "    (print formatted source with all branches and comments)\n"
          "  Add --destination <file.edn> to read, check, run, run-compiled or compile.\n"
          "    Also supported by module, macro, core, typed and compiler C2-C5 commands.\n"
          "    (one locked R2 destination or a vector with the primary destination first)\n"))
   "  uniform check <file.uform>\n"
   "  uniform sh07-core <file.uform>\n"
   "  uniform run <file.uform>\n"
   "  uniform run <file.uform> --target c --lowering runtime-derived\n"
   "  uniform compile <file.uform>\n"
   "  uniform target-policy <file.uform> --target js-ts|silicon-i64\n"
   "    (source-policy admission only; does not build a target product)\n"
   "  uniform compile <file.uform> -o <executable>\n"
   "  uniform compile <file.uform> --target js|js-ts -o <fresh-directory>\n"
   "    (checked hosted/safe scalar module; Node 20 / ES2022 ESM)\n"
   "    (canonical source target :js-ts; compiler host Clojure/JVM)\n"
   "    (Node syntax validation during compilation; import exports to execute)\n"
   "  uniform compile <file.uform> --target js|js-ts\n"
   "    --lowering runtime-derived -o <directory>\n"
   "    (explicit legacy route; retains its existing results and failures)\n"
   "  uniform compile <file.uform> --target c -o <executable>\n"
   "  uniform compile <file.uform> --target c --lowering runtime-derived -o <executable>\n"
   "  uniform build --reader-inputs EDN --principal PACKAGE --profile meta --target jvm\n"
   "    --allow-read KEY --package-policy EDN --workspace-policy EDN --format json\n"
   "    (local hermetic input entry; effectful Reader bridge unavailable)\n"
   "  uniform test\n"
   "  uniform self-host verify\n"
   "  uniform p18-t05-seedless-release-boundary\n"
   "  uniform p18-t05-write-seedless-release-artifacts\n"
   "  uniform p18-t06-final-release\n"
   "  uniform p18-t06-write-final-release-artifacts\n"
   "  uniform p18-t00-canonical-source-extensions\n"
   "  uniform p18-t00-write-canonical-source-extension-artifacts\n"
   "  uniform <artifact-command> <file.uform>\n\n"
   "Metadata:\n"
   "  :bootstrap-hosted? true\n"
   "  :packaged-jvm-cli? " (if packaged? "true" "false") "\n"
   "  :seedless-release? false\n"
   "  bounded runtime-derived run route: bootstrap-hosted and non-seedless; argv is forwarded unchanged\n"
   "  :delegates-to \""
   (if packaged?
     "java -Duniform.packaged.jvm.cli=true -cp target/development-loop-batches/phase-18/jvm-cli/uniform-jvm-cli.jar:<clojure-runtime-classpath> clojure.main -m uniform.cli.launcher"
     "clojure -M:uniform")
   "\"\n"
   "Use uniform-bootstrap for explicit Clojure seed audit and recovery.\n"
   "  :experimental-verified-mir-c-route \"implementation present; public exposure disabled pending feature-specific GOV4, GOV9, and GOV7 records; exact requests reject before source-file I/O, output-filesystem I/O, native calls, tool execution, or publication\"\n"))

(deftest presentation-values-are-extracted-with-bootstrap-parity
  (doseq [packaged? [false true]]
    (testing (str "deterministic presentation for packaged?=" packaged?)
      (let [version (cli/p18-cli-version-record packaged?)
            help (cli/p18-cli-help-text packaged?)]
        (is (= (expected-version-record packaged?) version))
        (is (= (expected-help-text packaged?) help))
        (is (= version (cli/p18-cli-version-record packaged?)))
        (is (= help (cli/p18-cli-help-text packaged?)))
        (is (string? help))
        (is (.endsWith help "\n"))
        (is (= packaged? (:packaged-jvm-cli? version)))
        (is (= (if packaged? "P18-T02" "P18-T01")
               (:phase version)))
        (is (true? (:bootstrap-hosted? version)))
        (is (false? (:seedless-release? version)))
        (is (false?
             (get-in version
                     [:experimental-verified-mir-c-route
                      :public-target-support-claim?])))
        (is (false?
             (get-in version
                     [:experimental-verified-mir-c-route
                      :public-command-route?])))
        (is (.contains help ":bootstrap-hosted? true"))
        (is (.contains help
                       (str ":packaged-jvm-cli? "
                            (if packaged? "true" "false"))))
        (is (not (.contains
                  help
                  "--target c --lowering verified-mir")))
        (is (.contains help "public exposure disabled"))
        (is (.contains help "exact requests reject before source-file I/O"))
        (with-redefs [bootstrap/p18-packaged-jvm-cli?
                      (constantly packaged?)]
          (is (= version (bootstrap/p18-cli-version-record)))
          (is (= help (bootstrap/p18-cli-help-text)))))))
  (testing "the compatibility wrappers retain their zero-arity surface"
    (is (= '([]) (:arglists (meta #'bootstrap/p18-cli-version-record))))
    (is (= '([]) (:arglists (meta #'bootstrap/p18-cli-help-text))))))

(deftest checked-in-shell-help-is-rendered-by-the-cli-presentation
  (let [source (slurp "bootstrap/clojure/resources/uniform/cli/help-source.txt")
        archived (slurp "bootstrap/clojure/resources/uniform/cli/help-archived-packaged-jvm.txt")]
    (is (= (cli/p18-cli-help-resource-text :source) source))
    (is (= (cli/p18-cli-help-resource-text :archived-packaged-jvm-cli)
           archived))
    (is (= (cli/p18-cli-help-text false) source))
    (is (str/includes? source "uniform compile <file.uform> --target js|js-ts"))
    (is (str/includes? source "uniform target-policy <file.uform> --target js-ts|silicon-i64"))
    (is (str/includes? source ":delegates-to \"clojure -M:uniform\""))
    (is (str/includes? archived ":packaged-jvm-cli? true"))
    (is (str/includes? archived
                       ":delegates-to \"java -cp <packaged-jar>:<clojure-runtime-classpath> uniform.cli.Main\""))))

(deftest usage-text-remains-the-entrypoint-compatibility-value
  (let [usage (cli/cli-usage-text)]
    (is (= usage entrypoint/usage-text))
    (is (string? usage))
    (is (.startsWith usage "usage: clojure -M:uniform "))))

(deftest cli-namespace-contract-is-narrow-and-acyclic
  (let [contract-var
        (get (ns-interns 'uniform.cli) 'namespace-contract)
        contract (var-get contract-var)]
    (is (= #{'p18-cli-version-record 'p18-cli-help-text
             'p18-cli-help-resource-text 'cli-usage-text 'sh07-core-input}
           (set (keys (ns-publics 'uniform.cli)))))
    (is (true? (:private (meta contract-var))))
    (is (= 'uniform.cli (:namespace contract)))
    (is (= :bootstrap-cli-presentation-and-core-arguments
           (:contract-boundary contract)))
    (is (= #{'p18-cli-version-record 'p18-cli-help-text
             'p18-cli-help-resource-text 'cli-usage-text 'sh07-core-input}
           (set (keys (:public-api contract)))))
    (is (= [:packaged-jvm-cli-state :selected-sh07-command-arguments] (:artifact-inputs contract)))
    (is (= [:bootstrap-version-record :bootstrap-help-text
            :bootstrap-help-resource-text :bootstrap-usage-text :sh07-core-input]
           (:artifact-outputs contract)))
    (is (= ['clojure.core]
           (get-in contract [:dependency-direction :requires])))
    (is (= ['uniform.bootstrap 'uniform.diagnostics]
           (get-in contract [:dependency-direction :forbids])))
    (is (some #{:diagnostic-authenticity}
              (get-in contract [:ownership :does-not-own])))
    (is (some #{:command-dispatch}
              (get-in contract [:ownership :does-not-own])))
    (is (empty? (ns-aliases 'uniform.cli)))
    (is (true? (:bootstrap-hosted? contract)))
    (is (false? (:production-t1-cli-conformance? contract)))
    (is (false? (:full-t1-command-surface? contract)))
    (is (false? (:seedless-release? contract)))
    (is (false? (:self-hosted? contract)))))

(deftest selected-core-arguments-preserve-values-and-refuse-before-source-io
  (let [wrapper (ns-resolve 'uniform.bootstrap 'sh07-public-core-cli-input)
        reads (atom 0)
        rejection (fn [parse arguments]
                    (try (parse arguments) nil
                         (catch clojure.lang.ExceptionInfo error
                           {:message (.getMessage error) :data (ex-data error)})))]
    (is (= '([arguments]) (:arglists (meta #'cli/sh07-core-input))))
    (is (= :already-selected (get-in (:uniform/namespace-contract (meta #'cli/sh07-core-input))
                                     [:public-api 'sh07-core-input :command-selection])))
    (with-redefs [bootstrap/read-uniform-source-text
                  (fn [_] (swap! reads inc) (throw (AssertionError. "Unexpected target read")))]
      (doseq [[arguments expected] [[["sh07-core" "module.uform"] ["module.uform" {}]]
                                    [["sh07-core" "module.uform" "--development-current-reader"]
                                     ["module.uform" {:reader :development-current}]]
                                    [["sh07-core" ""] ["" {}]]]
              parse [cli/sh07-core-input wrapper]]
        (is (= expected (parse arguments))))
      (doseq [arguments [["sh07-core"] ["sh07-core" nil] ["sh07-core" 0]
                        ["sh07-core" "--unknown"] ["sh07-core" "module.uform" "--unknown"]
                        ["sh07-core" "module.uform" "extra.uform"]
                        ["sh07-core" "module.uform" "--development-current-reader" "extra"]
                        ["sh07-core" "module.uform" "--development-current-reader" "--development-current-reader"]]
              parse [cli/sh07-core-input wrapper]]
        (is (= {:message "usage: uniform sh07-core FILE [--development-current-reader]"
                :data {:id "SH07-CLI-ARGS" :stage :command-line :severity :error}}
               (rejection parse arguments)))))
    (is (zero? @reads))))

(deftest diagnostic-presentation-is-sanitized-and-bootstrap-free
  (let [writer (java.io.StringWriter.)
        exception (ex-info "hidden host detail"
                           {:id "C15-TEST"
                            :severity :error
                            :cause-message "stable"
                            :secret "must-not-render"})]
    (binding [*err* writer]
      (diagnostic-presentation/print-diagnostic!
       (fn [_] {:facts {:authenticated true}})
       exception))
    (let [rendered (str writer)
          projection (edn/read-string (str/trim rendered))]
      (is (= "C15-TEST" (:id projection)))
      (is (= :error (:severity projection)))
      (is (= "stable" (:cause-message projection)))
      (is (= {:authenticated true} (:facts projection)))
      (is (not (str/includes? rendered "must-not-render")))))
  (doseq [namespace ['uniform.cli.diagnostic-presentation
                     'uniform.cli.dispatch]]
    (is (not-any? #{'uniform.bootstrap}
                  (map ns-name (vals (ns-aliases namespace)))))))

(deftest public-compile-diagnostics-preserve-command-facts
  (let [source "never-created.uform"
        output "target/public-compile-options"
        prefix ["compile" source "--target" "js"]]
    (doseq [[arguments expected]
            [[(into prefix ["--unknown" "value" "-o" output])
              {:id "P18T04002" :unsupported-option "--unknown"}]
             [["compile" source "--target"]
              {:id "P18T04002" :option "--target" :missing-fields [:target]}]
             [(into prefix ["-o"])
              {:id "P18T04002" :option "-o" :missing-fields [:output-path]}]
             [(into prefix ["--lowering"])
              {:id "P18T04002" :option "--lowering" :missing-fields [:lowering-mode]}]
             [(into prefix ["--target" "js-ts" "-o" output])
              {:id "P18T04002" :option "--target" :missing-fields [:duplicate-target-option]}]
             [(into prefix ["-o" output "--output" output])
              {:id "P18T04002" :option "--output" :missing-fields [:duplicate-output-option]}]
             [(into prefix ["--lowering" "runtime-derived" "--lowering" "runtime-derived" "-o" output])
              {:id "P18T04002" :option "--lowering" :missing-fields [:duplicate-lowering-option]}]
             [(into prefix ["--lowering" "not-supported" "-o" output])
              {:id "B6-TARGET" :option "--lowering"
               :source-span {:source "bin/uniform"}
               :lowering-mode :not-supported
               :supported-lowering-modes [:runtime-derived]}]]]
      (let [rejected (try
                       (dispatch/dispatch! #(ns-resolve 'uniform.bootstrap %) arguments)
                       nil
                       (catch clojure.lang.ExceptionInfo exception exception))]
        (is (instance? clojure.lang.ExceptionInfo rejected) (str arguments))
        (when rejected
          (let [writer (java.io.StringWriter.)]
            (binding [*err* writer]
              (diagnostic-presentation/print-diagnostic! (constantly nil) rejected))
            (let [projection (edn/read-string (str writer))]
              (doseq [[key value] expected]
                (is (= value (get projection key)) (str arguments " " key)))
              (is (empty? (select-keys (:source-span projection)
                                      [:line :column :start :end :byte-start :byte-end]))
                  "Command-option errors do not invent source coordinates"))))))))

(defn- fake-resolver [operation]
  (case operation
    p18-cli-help-text (fn [] "injected help\n")
    p18-cli-version-record (fn [] {:version "injected"})
    compiler-c2-reader-file-artifact (fn [path] {:artifact :reader :path path})
    check-file-artifact (fn [path] {:module path})
    check-artifact-module-name :module
    run-file (fn [path] (str "ran " path "\n"))
    run-compiled-file (fn [path] (str "compiled " path "\n"))
    (throw (ex-info "unexpected fake operation" {:operation operation}))))

(deftest extracted-dispatch-uses-injected-operations
  (let [result (atom nil)
        help-output (with-out-str
                      (reset! result (dispatch/dispatch! fake-resolver ["help"])))
        read-output (with-out-str
                      (reset! result (dispatch/dispatch! fake-resolver
                                                         ["read" "module.uform"])))]
    (is (true? @result))
    (is (= "injected help\n" help-output))
    (is (= {:artifact :reader :path "module.uform"}
           (edn/read-string read-output))))
  (let [result (atom nil)
        output (with-out-str
                 (reset! result (dispatch/dispatch! fake-resolver
                                                    ["not-a-command"])))]
    (is (false? @result))
    (is (empty? output))))

(deftest target-policy-command-forwards-one-source-owned-request-only
  (let [calls (atom [])
        resolver
        (fn [operation]
          (case operation
            authorize-source-target
            (fn [path target]
              (swap! calls conj [path target])
              {:artifact :uniform/source-target-admission
               :status :admitted
               :request {:target target :product :not-built}})
            (throw (ex-info "unexpected target-policy operation"
                            {:operation operation}))))
        output (with-out-str
                 (dispatch/dispatch!
                  resolver
                  ["target-policy" "choose.uform" "--target" "silicon-i64"]))]
    (is (= [["choose.uform" :silicon-i64]] @calls))
    (is (= {:artifact :uniform/source-target-admission
            :status :admitted
            :request {:target :silicon-i64 :product :not-built}}
           (edn/read-string output))))
  (let [failure (ex-info "invalid target-policy CLI request"
                         {:id "U01-CLI-REQUEST"})
        resolver
        (fn [operation]
          (case operation
            fail! (fn [& _] (throw failure))
            (throw (ex-info "unexpected target-policy operation"
                            {:operation operation}))))]
    (is (= failure
           (try
             (dispatch/dispatch! resolver
                                 ["target-policy" "choose.uform" "--target"
                                  "js-ts" "extra"])
             nil
             (catch clojure.lang.ExceptionInfo error error))))))

(deftest public-compile-preserves-operation-resolution-and-target-boundaries
  (let [source "module.uform"
        output "target/public-compile-dispatch"]
    (doseq [[flags expected-operation expected-arguments]
            [[[] 'compile-file [source]]
             [["-o" output] 'p18-t04-compile-executable-file! [source output]]
             [["--target" "jvm"] 'compile-file [source]]
             [["--target" "jvm" "-o" output]
              'p18-t04-compile-executable-file! [source output]]
             [["--target" "jvm" "--lowering" "runtime-derived" "-o" output]
              'p18-t04-compile-jvm-target-file! [source output :jvm :runtime-derived]]
             [["--target" "c" "-o" output]
              'p18-t04-compile-c-target-file! [source output :c nil]]
             [["--target" "c" "--lowering" "verified-mir" "-o" output]
              'p18-t04-compile-experimental-verified-mir-c-target-file! :request]
             [["--target" "js" "-o" output]
              'p18-t04-compile-checked-js-target-file! :request]
             [["--target" "js-ts" "-o" output]
              'p18-t04-compile-checked-js-target-file! :request]
             [["--target" "js" "--lowering" "runtime-derived" "-o" output]
              'p18-t04-compile-js-ts-target-file! [source output :js-ts :runtime-derived]]
             [["--target" "js-ts" "--lowering" "runtime-derived" "-o" output]
              'p18-t04-compile-js-ts-target-file! [source output :js-ts :runtime-derived]]
             [["--target" "js" "--lowering" "verified-mir" "-o" output]
              'p18-t04-compile-checked-js-target-file! :request]
             [["--target" "js-ts" "--lowering" "verified-mir" "-o" output]
              'p18-t04-compile-checked-js-target-file! :request]
             [["--target" "js" "--lowering" "not-supported" "-o" output]
              'p18-t04-compile-checked-js-target-file! :request]]]
      (let [arguments (into ["compile" source] flags)
            request (bootstrap/p18-t04-parse-compile-request arguments)
            calls (atom [])
            selected? (atom nil)
            resolver
            (fn [operation]
              (case operation
                p18-t04-parse-compile-request #'bootstrap/p18-t04-parse-compile-request
                preflight-compile-source-target!
                (fn [& values]
                  (swap! calls conj [operation (vec values)])
                  nil)
                js-ts-backend-target #'bootstrap/js-ts-backend-target
                c-backend-supported-targets #'bootstrap/c-backend-supported-targets
                (fn [& values]
                  (swap! calls conj [operation (vec values)])
                  {:operation operation})))
            stdout (with-out-str
                     (reset! selected? (dispatch/dispatch! resolver arguments)))]
        (is (true? @selected?) (str arguments))
        (let [output-call [expected-operation
                           (if (= :request expected-arguments) [request] expected-arguments)]
              preflight ['preflight-compile-source-target!
                         [source (when (:target-requested? request) (:target request))]]
              direct? (or (= :verified-mir (:lowering-mode request))
                          (and (= :js-ts (:target request)) (:lowering-mode request)))]
          (is (= (if direct? [output-call] [preflight output-call]) @calls)
              (str arguments)))
        (is (= {:operation expected-operation} (edn/read-string stdout)))))))

(deftest extracted-entrypoint-owns-error-exits
  (let [statuses (atom [])
        shutdowns (atom 0)
        stderr (java.io.StringWriter.)]
    ;; The injected exit returns in the test. Verify cleanup without closing
    ;; the worker pool used by the following launcher subprocess tests.
    (with-redefs [shutdown-agents #(swap! shutdowns inc)]
      (binding [*err* stderr]
        (entrypoint/run!
         ["not-a-command"]
         {:resolve-operation fake-resolver
          :print-diagnostic! (fn [_] (throw (AssertionError.)))
          :exit! #(swap! statuses conj %)})))
    (is (= 1 @shutdowns))
    (is (= [2] @statuses))
    (is (str/starts-with? (str stderr) "usage: clojure -M:uniform ")))
  (let [statuses (atom [])
        diagnostics (atom [])
        resolver (fn [operation]
                   (case operation
                     compiler-c2-reader-file-artifact
                     (fn [_] (throw (ex-info "rejected" {:id "TEST"})))))]
    (entrypoint/run!
     ["read" "rejected.uform"]
     {:resolve-operation resolver
      :print-diagnostic! #(swap! diagnostics conj (ex-data %))
      :exit! #(swap! statuses conj %)})
    (is (= [{:id "TEST"}] @diagnostics))
    (is (= [1] @statuses))))

(deftest extracted-command-boundary-is-bootstrap-free
  (doseq [namespace ['uniform.cli.commands.bootstrap
                     'uniform.cli.commands.compiler
                     'uniform.cli.commands.platform
                     'uniform.cli.compile-command
                     'uniform.cli.dispatch
                     'uniform.cli.entrypoint]]
    (require namespace)
    (is (not-any? #{'uniform.bootstrap}
                  (map ns-name (vals (ns-aliases namespace)))))))
