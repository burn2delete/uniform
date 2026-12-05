

(defn p15-s23-final-seed-retirement-evidence
  []
  (let [source-path "bootstrap/uniform/p15_s23/compiler.uform"]
    (when (.isFile (java.io.File. source-path))
      (try
        (p15-s23-final-seed-retirement-evidence-summary
         (p15-s23-final-seed-retirement-file-artifact source-path))
        (catch Exception _
          nil)))))