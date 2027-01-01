

(defn run-file
  [path]
  (reader-conditionals/with-request path :jvm
    #(let [source (read-uniform-source-text path)
           macro-artifact (macro-source-artifact path source)
           module (assoc (:module macro-artifact) :forms (:expanded-forms macro-artifact))
           _ (executable-profile! path module (:forms module))
           _ (p15-s23-confirm-reader-build! path source)]
       (run-main module))))

(defn p18-diagnostic-id
  [f]
  (try
    (f)
    nil
    (catch clojure.lang.ExceptionInfo ex
      (:id (ex-data ex)))))

(defn p18-executable?
  [path]
  (let [file (java.io.File. path)]
    (and (.isFile file) (.canExecute file))))
