(ns uniform.cli.launcher
  "Bootstrap-hosted CLI launcher with a bootstrap-free presentation path."
  (:require [uniform.cli :as cli]
            [uniform.cli.commands.bootstrap :as bootstrap-commands]
            [uniform.cli.commands.compiler :as compiler-commands]
            [uniform.cli.commands.platform :as platform-commands]
            [uniform.cli.compile-request :as compile-request]
            [uniform.cli.destination :as destination]
            [uniform.cli.diagnostic-presentation :as diagnostic-presentation]))

(def ^:private bootstrap-command-names
  (into #{"--assert-seedless-release" "assert-seedless-release"
          "test" "self-host" "compile" "target-policy" "check" "run"
          "run-compiled" "build" "inspect" "fmt" "prove"}
        (concat (keys bootstrap-commands/path-commands)
                (keys bootstrap-commands/no-argument-commands)
                (keys bootstrap-commands/optional-path-commands)
                (keys compiler-commands/commands)
                (keys platform-commands/commands))))

(defn- packaged-jvm-cli?
  []
  (= "true" (System/getProperty "uniform.packaged.jvm.cli")))

(defn- bootstrap-main
  []
  (require 'uniform.bootstrap)
  (or (ns-resolve 'uniform.bootstrap '-main)
      (throw (IllegalStateException.
              "bootstrap CLI entrypoint is unavailable"))))

(defn- exit!
  [status]
  (System/exit status))

(defn- usage-error!
  []
  (binding [*out* *err*]
    (println (cli/cli-usage-text)))
  (exit! 2))

(defn- print-compile-argument-error!
  [arguments]
  (try
    (compile-request/validate! (:arguments (destination/split-options! arguments)))
    false
    (catch clojure.lang.ExceptionInfo exception
      (diagnostic-presentation/print-diagnostic! (constantly nil) exception)
      (exit! 1)
      true)))

(defn- run-build!
  [arguments]
  ;; Keep the presentation and shape-error paths independent of the larger
  ;; entrypoint/dispatch graph. Only the complete build command needs this
  ;; existing process-boundary adapter.
  ((requiring-resolve 'uniform.cli.entrypoint/run-build!) arguments exit!))

(defn -main
  [& arguments]
  (case (first arguments)
    ("help" "--help" "-h")
    (print (cli/p18-cli-help-text (packaged-jvm-cli?)))

    ("version" "--version")
    (prn (cli/p18-cli-version-record (packaged-jvm-cli?)))

    nil (usage-error!)
    (if (= "build" (first arguments))
      (run-build! arguments)
      (if (= "compile" (first arguments))
        (when-not (print-compile-argument-error! arguments)
          (apply (bootstrap-main) arguments))
        (if (contains? bootstrap-command-names (first arguments))
          (apply (bootstrap-main) arguments)
          (usage-error!))))))
