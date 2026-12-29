;; Load the migration without dispatching either command in library mode.
(load-file (.getPath (java.io.File. (.getParentFile (java.io.File. *file*))
                                   "uniform/tools/migrate_workstream_ledger.clj")))

(when-not (= "true" (System/getProperty "uniform.workstream.ledger.library"))
  (apply (ns-resolve 'uniform.tools.migrate-workstream-ledger '-main)
         *command-line-args*))
