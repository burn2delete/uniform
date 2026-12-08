

(defn reader-canonical-value
  [value]
  (c2-artifact-identity-call
   :reader-canonical-value
   c2-artifact-identity/reader-canonical-value value))

(def ^:private c2-artifact-identity-canonical-defaults
  [reader-canonical-value c2-artifact-identity/reader-canonical-value])

(declare ^:private c2-artifact-identity-hash-defaults)

(defn reader-canonical-hash
  [value]
  (let [^objects defaults @c2-artifact-identity-hash-defaults
        ^clojure.lang.Var pr-str-var (aget defaults 7)
        ^clojure.lang.Var pr-var (aget defaults 9)]
    (if (and (or (not *c2-artifact-identity-leaf-call?*)
                 *c2-artifact-identity-default-ops-bound?*)
             *print-readably*
             (not *print-dup*)
             (identical? reader-canonical-value (aget defaults 0))
             (identical? c2-artifact-identity/reader-canonical-value (aget defaults 1))
             (identical? reader-canonical-hash (aget defaults 2))
             (identical? c2-artifact-identity/reader-canonical-hash (aget defaults 3))
             (identical? sha256-hex (aget defaults 4))
             (identical? digest/sha256-hex (aget defaults 5))
             (identical? digest/sha256-output-hex (aget defaults 6))
             (identical? (.getRawRoot pr-str-var) (aget defaults 8))
             (nil? (.getThreadBinding pr-str-var))
             (identical? (.getRawRoot pr-var) (aget defaults 10))
             (nil? (.getThreadBinding pr-var))
             (identical? c2-artifact-identity-ops (aget defaults 11)))
      (uniform.c2-artifact-identity.canonical/stream-reader-canonical-hash
       digest/sha256-output-hex value)
      (c2-artifact-identity-call
       :reader-canonical-hash
       c2-artifact-identity/reader-canonical-hash value))))

(def ^:private c2-artifact-identity-hash-defaults
  (delay
    (object-array
     [reader-canonical-value
      c2-artifact-identity/reader-canonical-value
      reader-canonical-hash
      c2-artifact-identity/reader-canonical-hash
      sha256-hex
      digest/sha256-hex
      digest/sha256-output-hex
      #'clojure.core/pr-str
      (.getRawRoot #'clojure.core/pr-str)
      #'clojure.core/pr
      (.getRawRoot #'clojure.core/pr)
      c2-artifact-identity-ops])))
(def standard-reader-policy
  {:policy :uniform/standard-reader
   :version 1
   :registered-tags ['inst 'uuid]
   :ambient-authority :denied})

(defn reader-project-root-path
  [source-path]
  (let [source-file (.getCanonicalFile (java.io.File. source-path))
        start (if (.isDirectory source-file)
                source-file
                (.getParentFile source-file))]
    (or (loop [candidate start]
          (when candidate
            (if (.isFile (java.io.File. candidate "deps.edn"))
              candidate
              (recur (.getParentFile candidate)))))
        start
        (.getParentFile source-file))))

(defn reader-project-root-id
  [project-root-path]
  (let [manifest (java.io.File. project-root-path "deps.edn")]
    (if (.isFile manifest)
      (reader-canonical-hash
       {:project-manifest "deps.edn"
        :bytes-hash
        (str "sha256:"
             (sha256-bytes-hex
              (java.nio.file.Files/readAllBytes (.toPath manifest))))})
      (reader-canonical-hash {:project-root-kind :standalone-source-root}))))

(declare reader-normalize-relative-path)

(defn reader-project-context-for-source
  [source-path]
  (let [source-file (.getCanonicalFile (java.io.File. source-path))
        project-root (.getCanonicalFile
                      (reader-project-root-path source-path))
        relative-path (.relativize (.toPath project-root)
                                   (.toPath source-file))]
    {:project-root-id (reader-project-root-id project-root)
     :project-root-path (.getPath project-root)
     :project-relative-path (reader-normalize-relative-path relative-path)}))

(declare reader-normalize-relative-path
         reader-platform-neutral-absolute-path?
         reader-valid-project-relative-path?
         reader-explicit-project-context
         reader-valid-options?
         reader-validate-options!
         reader-project-root-record
         reader-source-identity-inputs
         c2-source-unit-record
         c2-token-record
         c2-form-record
         c2-literal-records
         c2-trivia-records)
