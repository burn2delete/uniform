(ns uniform.stage0-output
  "The two Stage0 entrypoints return stdout on normal completion. On a
   transfer an invocation may capture the already-written prefix separately.
   Compilation and replay are silent unless an observer was requested.")

(def ^:dynamic *on-transfer* nil)

(defn capture [f]
  (let [out (java.io.StringWriter.)]
    (try
      (binding [*out* out] (f))
      (str out)
      (catch Throwable failure
        ;; Prefix reporting is passive. A broken sink must not replace the
        ;; operand's exception or cause the program to run a second time.
        (when *on-transfer*
          (try (*on-transfer* (str out))
               (catch Throwable _)))
        (throw failure)))))
