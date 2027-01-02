(ns uniform.cli.dispatch
  "Bootstrap command routing over explicitly injected operations."
  (:require [uniform.build.invocation :as build-invocation]
            [uniform.cli.commands.bootstrap :as bootstrap-commands]
            [uniform.cli.commands.compiler :as compiler-commands]
            [uniform.cli.commands.platform :as platform-commands]
            [uniform.cli.compile-command :as compile-command]
            [uniform.cli.compile-request :as compile-request]
            [uniform.cli.destination :as destination]
            [uniform.stage0-output :as stage0-output]))

(def ^:private path-commands
  (merge compiler-commands/commands
         platform-commands/commands
         bootstrap-commands/path-commands))

(def ^:private special-commands
  #{"help" "--help" "-h" "--version" "version"
    "--assert-seedless-release" "assert-seedless-release" "target-policy"
    "test" "self-host" "compile" "check" "run" "run-compiled" "build" "inspect" "fmt"})

(defn- invoke
  [resolve-operation operation & arguments]
  (apply (resolve-operation operation) arguments))

(defn- operation-value
  [resolve-operation operation]
  (var-get (resolve-operation operation)))

(defn- print-artifact!
  [resolve-operation operation arguments]
  (prn (apply invoke resolve-operation operation arguments)))

(defn- dispatch-generic!
  [resolve-operation command path]
  (cond
    (contains? path-commands command)
    (do (print-artifact! resolve-operation (get path-commands command) [path])
        true)

    (contains? bootstrap-commands/no-argument-commands command)
    (do (print-artifact! resolve-operation
                         (get bootstrap-commands/no-argument-commands command)
                         [])
        true)

    (contains? bootstrap-commands/optional-path-commands command)
    (let [[operation default-operation]
          (get bootstrap-commands/optional-path-commands command)]
      (print-artifact!
       resolve-operation operation
       [(or path (operation-value resolve-operation default-operation))])
      true)

    :else false))

(defn- run-test-command!
  [resolve-operation arguments]
  (if (seq (rest arguments))
    (invoke resolve-operation 'p18-t04-public-test-overclaim! arguments)
    (print-artifact! resolve-operation
                     'p18-t04-public-test-command-artifact! [])))

(defn- run-stage0!
  [resolve-operation operation path]
  (binding [stage0-output/*on-transfer* #(do (print %) (flush))]
    (print (invoke resolve-operation operation path))))

(defn- run-command!
  [resolve-operation arguments]
  (let [path (second arguments)
        request (invoke resolve-operation 'p18-t04-parse-run-request arguments)]
    (if (:runtime-derived-requested? request)
      (print (:stdout
              (invoke resolve-operation
                      'p18-t04-run-runtime-derived-c-file! request)))
      (run-stage0! resolve-operation 'run-file path))))

(defn- dispatch-command!
  [resolve-operation arguments]
  (let [[command path] arguments]
    (if (contains? special-commands command)
      (do
        (case command
          "build" (println (:json (build-invocation/success-json
                                   (build-invocation/run-declared-input-build! (vec arguments)))))
          "help" (print (invoke resolve-operation 'p18-cli-help-text))
          "--help" (print (invoke resolve-operation 'p18-cli-help-text))
          "-h" (print (invoke resolve-operation 'p18-cli-help-text))
          "--version" (print-artifact! resolve-operation
                                       'p18-cli-version-record [])
          "version" (print-artifact! resolve-operation
                                     'p18-cli-version-record [])
          "--assert-seedless-release"
          (invoke resolve-operation 'p18-seedless-overclaim!)
          "assert-seedless-release"
          (invoke resolve-operation 'p18-seedless-overclaim!)
          "test" (run-test-command! resolve-operation arguments)
          "self-host"
          (invoke resolve-operation
                  'p18-t04-public-self-host-verify-command! arguments)
          "compile" (compile-command/run! resolve-operation arguments)
          "inspect" (prn ((requiring-resolve 'uniform.tooling.reader-conditionals/inspect-file!)
                           path))
          "fmt" (print ((requiring-resolve 'uniform.tooling.reader-conditionals/format-file)
                         path))
          "target-policy"
          (compile-command/run-target-policy! resolve-operation arguments)
          "check"
          (let [artifact (invoke resolve-operation 'check-file-artifact path)]
            (println "uniform stage0 check passed:"
                     (invoke resolve-operation
                             'check-artifact-module-name artifact)))
          "run" (run-command! resolve-operation arguments)
          "run-compiled"
          (run-stage0! resolve-operation 'run-compiled-file path))
        true)
      (dispatch-generic! resolve-operation command path))))

(defn dispatch!
  "Dispatches arguments. Returns false only when the command is unknown."
  [resolve-operation arguments]
  ;; The selector family has one source policy and two separately verified
  ;; projections. Never manufacture a singleton destination from the first
  ;; --target. Its closed option grammar rejects --destination itself.
  (cond
    (= "prove" (first arguments))
    (do (print ((requiring-resolve 'uniform.formal.cli/prove!) (rest arguments)))
        true)

    (compile-request/checked-targets? arguments)
    (dispatch-command! resolve-operation arguments)

    (and (= "check" (first arguments))
         (some #(and (string? %) (re-matches #"--checked-js-owner(?:=.*)?" %)) arguments))
    (let [[_ path] arguments]
      (when-not (and (string? path) (not (.startsWith ^String path "-"))
                     (= ["check" path "--checked-js-owner"] (vec arguments)))
        (throw (ex-info "usage: uniform check FILE --checked-js-owner"
                        {:id "B1-INPUT" :stage :command-line :missing-fact :checked-js-owner-path})))
      (let [check (requiring-resolve 'uniform.backend.js-checked-mir/check-owner-source!)
            result (check path)]
        (println "uniform checked JS owner passed (development):"
                 (invoke resolve-operation 'check-artifact-module-name (:artifact result)))
        true))

    :else
    (destination/with-options! arguments #(dispatch-command! resolve-operation %))))
