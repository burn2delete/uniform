(ns uniform.cli.compile-command
  "Dispatch for the bootstrap compile command."
  (:refer-clojure :exclude [run!])
  (:require [clojure.string :as str]
            [uniform.cli.compile-request :as request]))

(defn- operation-value
  [resolve-operation operation]
  (var-get (resolve-operation operation)))

(defn- invoke
  [resolve-operation operation & arguments]
  (apply (resolve-operation operation) arguments))

(defn- run-single!
  [resolve-operation arguments]
  (let [path (second arguments)
        request (invoke resolve-operation
                        'p18-t04-parse-compile-request arguments)
        {:keys [source-path target output-path target-requested? lowering-mode]} request]
    ;; Option, output and governance errors belong to their existing command.
    ;; In particular the disabled verified-MIR C route cannot observe source.
    ;; Runtime-derived JS checks Node before its packet checks the actual text.
    (when (and (or (nil? lowering-mode) (= :runtime-derived lowering-mode))
               (not (and (= :js-ts target) (= :runtime-derived lowering-mode)))
               (or output-path
                   (and (nil? lowering-mode)
                        (not (contains? #{:js-ts :c :c-hosted :c11} target)))))
      (invoke resolve-operation 'preflight-compile-source-target!
              source-path (when target-requested? target)))
    (if (and (= :verified-mir lowering-mode) (not= :js-ts target))
      (prn
       (invoke resolve-operation
               'p18-t04-compile-experimental-verified-mir-c-target-file!
               request))
      (if target-requested?
        (cond
          (= :jvm target)
          (if lowering-mode
            (prn (invoke resolve-operation
                         'p18-t04-compile-jvm-target-file!
                         path output-path target lowering-mode))
            (if output-path
              (prn (invoke resolve-operation
                           'p18-t04-compile-executable-file!
                           path output-path))
              (prn (invoke resolve-operation 'compile-file path))))

          (= (operation-value resolve-operation 'js-ts-backend-target) target)
          (prn (if (= :runtime-derived lowering-mode)
                 (invoke resolve-operation
                         'p18-t04-compile-js-ts-target-file!
                         path output-path target lowering-mode)
                 (invoke resolve-operation
                         'p18-t04-compile-checked-js-target-file! request)))

          (contains? (operation-value resolve-operation
                                      'c-backend-supported-targets)
                     target)
          (prn (invoke resolve-operation
                       'p18-t04-compile-c-target-file!
                       path output-path target lowering-mode))

          :else
          (let [span (invoke resolve-operation 'source-span path 0)]
            (invoke
             resolve-operation
             'fail!
             "C14-TARGET"
             "requested compile target is unsupported"
             {:severity :error
              :stage :target-selection
              :diagnostic-family :c14-target-lowering
              :source-span span
              :primary {:span span}
              :target target
              :backend nil
              :supported-targets [:jvm :c :c-hosted :c11 :js :js-ts]
              :missing-fact :supported-target
              :remediation
              (str "Select jvm, c, js, or js-ts; other documented targets "
                   "remain unimplemented.")})))
        (if output-path
          (prn (invoke resolve-operation
                       'p18-t04-compile-executable-file!
                       path output-path))
          (prn (invoke resolve-operation 'compile-file path)))))))

(defn run!
  [resolve-operation arguments]
  (cond
    (= ["compile" "--help"] (vec arguments))
    (print ((requiring-resolve 'uniform.compiler.checked-targets/help-text)))

    (request/checked-targets? arguments)
    (let [shape (request/checked-shape!
                 arguments #(invoke resolve-operation 'p18-t04-fail! "P18T04002" %))]
      (prn ((requiring-resolve 'uniform.compiler.checked-targets/compile-source!) shape)))

    :else (run-single! resolve-operation arguments)))

(defn run-target-policy!
  "Run a policy-only check for one source-declared target request.

  This command does not dispatch a backend or build an executable product."
  [resolve-operation arguments]
  (let [[_ path option target & extra] arguments]
    (when-not (and (= 4 (count arguments))
                   (string? path) (not (str/blank? path))
                   (= "--target" option)
                   (string? target) (not (str/blank? target))
                   (empty? extra))
      (invoke resolve-operation
              'fail!
              "U01-CLI-REQUEST"
              "target-policy command requires one source path and one --target value"
              {:source-span {:source (or path "bin/uniform")}
               :command arguments
               :remediation "Use uniform target-policy <file.uform> --target js-ts|silicon-i64."}))
    (prn (invoke resolve-operation 'authorize-source-target
                 path (keyword target)))))
