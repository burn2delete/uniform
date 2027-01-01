(declare sh03-reader-read-target-source-bytes!)


(defn compile-source-from-records
  [source-path source-text records]
  (let [macro-artifact (macro-source-artifact-from-records
                        source-path source-text records)
        module (assoc (:module macro-artifact) :forms (:expanded-forms macro-artifact))
        _ (executable-profile! source-path module (:forms module))
        _ (validate-module-effects! module)
        evidence (p15-s23-confirm-reader-build! source-path source-text)]
    (merge
     {:kind :uniform/stage0-hosted-artifact
     :compiler {:owner :clojure-bootstrap
                :stage :stage0
                :retirement-objective :replace-with-uniform-self-hosted-compiler}
     :module (select-keys module [:module :source-path :profile :target :effects :capabilities])
     :syntax-object-stream (:expanded-syntax-object-stream macro-artifact)
     :macro-expansion-trace (:macro-expansion-trace macro-artifact)
     :hosted-execution {:entrypoint 'main
                        :runtime :clojure/jvm
                        :effects (:effects module)
                        :capabilities (:capabilities module)}}
     evidence)))

(defn compile-source
  [source-path source-text]
  (reader-conditionals/with-request source-path nil
    #(compile-source-from-records
      source-path source-text
      (read-source-form-records source-path source-text))))

(defn source-path-policy-fail!
  ([source-path]
   (let [source-file (java.io.File. source-path)
         bytes (when (.isFile source-file)
                 (java.nio.file.Files/readAllBytes (.toPath source-file)))]
     (source-path-policy-fail! source-path bytes)))
  ([source-path bytes]
   (uniform.reader/reject-source-path! #'uniform-source-extension #'canonical-source-extensions
                                      #'sha256-bytes-hex #'fail! source-path bytes)))

(defn decode-uniform-source-bytes
  "Decode one already-captured source snapshot without reopening its path."
  [path bytes]
  (uniform.reader/decode-source-bytes #'sha256-bytes-hex #'fail! path bytes))

(defn read-uniform-source-text
  [path]
  (uniform.reader/read-source-text #'uniform-source? #'source-path-policy-fail!
                                   #'decode-uniform-source-bytes #'sh03-reader-read-target-source-bytes! path))

(defn compile-file
  [path]
  (compile-source path (read-uniform-source-text path)))

(defn read-file-artifact
  [path]
  (read-source-artifact path (read-uniform-source-text path)))

(defn module-file-artifact
  [path]
  (module-source-artifact path (read-uniform-source-text path)))

(defn core-file-artifact
  [path]
  (core-source-artifact path (read-uniform-source-text path)))
