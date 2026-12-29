;; Preserve the CLI and load-file entry point used by governance consumers.
(load-file (.getPath (java.io.File. (.getParentFile (java.io.File. *file*))
                                   "uniform/workstream_governance.clj")))

(when-not (= "true" (System/getProperty "uniform.workstream-governance.library"))
  (apply (ns-resolve 'uniform.workstream-governance '-main) *command-line-args*))
