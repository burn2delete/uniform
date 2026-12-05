

;; SH-03 executes only this exact Uniform-authored reader closure.  The pinned
;; values are filled after the leaf source and its independent review freeze.
;; Keeping these separate from the builder makes the source/plan tripwire
;; explicit and prevents a rebuild from silently authorizing changed code.
(def sh03-reader-expected-source-byte-count 301789)
(def sh03-reader-uncredited-source-model-entrypoints
  ['stage1-read-source-formal-release-governance-seed-retirement
   'stage1-read-source-release-attestation-seed-retirement
   'stage1-read-source-diverse-bootstrap-verification
   'stage1-read-source-verified-boot-chain
   'stage1-read-source-runtime-image
   'stage1-read-source-runtime-entrypoint
   'stage1-read-source-compiler-driver
   'stage1-read-source-core-bootstrap
   'stage1-read-source-self-hosted-runtime])
(def sh03-reader-expected-source-content-hash
  "sha256:4b1f12713d7a74ab1af14c3d91b8f486b33245d653a6ff53ab1d27b29793ef00")
(def sh03-reader-expected-plan-semantic-hash
  "sha256:45f0b581058d1f984d6682d9bcad70aa3d7ad74967c1235abf03ff9ac53aae47")
(def sh03-reader-expected-functions-semantic-hash
  "sha256:433dde287670008e1d1563d85675e79c94edc06bd1e855758d5159f2db58ae1b")
(def sh03-reader-expected-function-count 237)
(def sh03-reader-expected-function-names-hash
  "sha256:f489bfd8cb402682f798ed9819dca3c230f37c2353fa58224c0f58b24474b555")
(def sh03-reader-expected-function-shapes-hash
  "sha256:cd457cade2bce28d633da5feb15980500522b6e4d33d70629bef73f0b8f7104d")
(def sh03-reader-expected-entrypoint-semantic-hash
  "sha256:4cb37bbc9667defc3d4ad935362d8f2b7079a5158bd0f2e7d389ad5437dba7b6")
(def sh03-reader-expected-verifier-semantic-hash
  "sha256:1eb8c5ff1d1f4888281e8ffe3bf1407182860a1e45edc25d51313e99deff2d8a")
(def sh03-reader-expected-builtin-functions-hash
  "sha256:85964b048bc6b769eaaba47208f6f3455b32d5084ba283bdc601a23be93b2e52")

(declare sh03-reader-read-target-source-bytes!)

(def sh03-reader-source-relative-path
  "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
(def sh03-reader-entrypoint 'sh03-read-source-unit)
(def sh03-reader-verifier 'sh03-verify-reader-result)
(def sh03-reader-function-prefix "sh03-")

(def sh03-reader-plan-keys
  #{:kind :compiler-artifact-plan? :entrypoint :source :compiler :module
    :functions :instruction-summary :effect-summary :sh03-reader :plan-id})

(def sh03-reader-function-keys
  #{:name :params :arity :body-form-count :binding :instructions})

(def sh03-reader-binding-keys
  #{:name :kind :namespace :profile :target :visibility :effects
    :capabilities})

(def sh03-reader-instruction-keysets
  {:literal #{:op :value}
   :quote #{:op :value}
   :local #{:op :name}
   :vector-literal #{:op :items}
   :set-literal #{:op :items}
   :map-literal #{:op :entries}
   :do #{:op :body}
   :if #{:op :test :then :else}
   :let #{:op :bindings :body}
   :loop #{:op :bindings :binding-count :body}
   :recur #{:op :args}
   :builtin-call #{:op :function :args}
   :function-call #{:op :function :args}})

(def sh03-reader-allowed-opcodes
  (set (keys sh03-reader-instruction-keysets)))

(def sh03-reader-allowed-builtins
  (set/union stage0-builtin-functions
             p15-s23-stage2-compiler-artifact-builtins))

(defn sh03-reader-boundary-fail!
  [source-path missing-fact subject facts]
  (c2-reader-fail!
   "C2-HASH" source-path
   {:stage :read-source
    :source-span (source-span source-path 0)
    :reader-options standard-reader-options}
   {:missing-fields [missing-fact]
    :facts (merge {:sh03-boundary :uniform-reader-plan}
                  facts)
    :observed subject}))

(defn sh03-reader-resolve-source-path
  []
  (let [anchor (java.io.File.
                (p15-s23-stage2-compiler-artifact-source-path))
        start (if (.isDirectory anchor) anchor (.getParentFile anchor))]
    (or
     (loop [directory start]
       (when directory
         (let [candidate (java.io.File. directory
                                        sh03-reader-source-relative-path)]
           (if (.isFile candidate)
             (.getPath candidate)
             (recur (.getParentFile directory))))))
     sh03-reader-source-relative-path)))

(defn sh03-reader-read-pinned-source-bytes!
  [request-source]
  (let [source-path (sh03-reader-resolve-source-path)
        path (.toPath (java.io.File. source-path))
        nofollow (into-array java.nio.file.LinkOption
                             [java.nio.file.LinkOption/NOFOLLOW_LINKS])
        attributes
        (try
          (java.nio.file.Files/readAttributes
           path java.nio.file.attribute.BasicFileAttributes nofollow)
          (catch Exception error
            (sh03-reader-boundary-fail!
             request-source :pinned-sh03-reader-source-readable
             source-path {:cause-message (.getMessage error)})))]
    (when-not (and attributes
                   (.isRegularFile attributes)
                   (= (long sh03-reader-expected-source-byte-count)
                      (.size attributes)))
      (sh03-reader-boundary-fail!
       request-source :exact-regular-pinned-sh03-reader-source
       source-path
       {:expected-source-byte-count sh03-reader-expected-source-byte-count
        :observed-source-byte-count (when attributes (.size attributes))
        :regular-file? (boolean (and attributes
                                     (.isRegularFile attributes)))}))
    (let [limit (inc sh03-reader-expected-source-byte-count)
          buffer (byte-array limit)
          observed
          (try
            (with-open [input
                        (java.nio.file.Files/newInputStream
                         path
                         (into-array java.nio.file.OpenOption
                                     [java.nio.file.LinkOption/NOFOLLOW_LINKS]))]
              (loop [offset 0]
                (if (= offset limit)
                  offset
                  (let [n (.read input buffer offset (- limit offset))]
                    (if (= -1 n) offset (recur (+ offset n)))))))
            (catch Exception error
              (sh03-reader-boundary-fail!
               request-source :stable-pinned-sh03-reader-source-read
               source-path {:cause-message (.getMessage error)})))
          bytes (java.util.Arrays/copyOf
                 buffer sh03-reader-expected-source-byte-count)
          content-hash (str "sha256:" (sha256-bytes-hex bytes))]
      (when-not (and (= sh03-reader-expected-source-byte-count observed)
                     (= sh03-reader-expected-source-content-hash content-hash))
        (sh03-reader-boundary-fail!
         request-source :pinned-sh03-reader-source-identity
         source-path
         {:expected-source-byte-count sh03-reader-expected-source-byte-count
          :observed-source-byte-count observed
          :expected-source-content-hash
          sh03-reader-expected-source-content-hash
          :observed-source-content-hash content-hash}))
      {:source-path source-path
       :bytes bytes
       :source-byte-count observed
       :source-content-hash content-hash})))

(defn sh03-reader-strict-source-text!
  [request-source source-path bytes]
  (try
    (str
     (.decode
      (doto (.newDecoder java.nio.charset.StandardCharsets/UTF_8)
        (.onMalformedInput java.nio.charset.CodingErrorAction/REPORT)
        (.onUnmappableCharacter java.nio.charset.CodingErrorAction/REPORT))
      (java.nio.ByteBuffer/wrap bytes)))
    (catch java.nio.charset.CharacterCodingException error
      (sh03-reader-boundary-fail!
       request-source :valid-utf8-pinned-sh03-reader-source
       source-path {:cause-message (.getMessage error)}))))

(defn- sh03-reader-read-selected-source-bytes! [request-source selected-path]
  (when-not (string? selected-path)
    (sh03-reader-boundary-fail! request-source :selected-current-sh03-reader-source
                               nil {:required-source sh03-reader-source-relative-path}))
  (try
    (when-not (= (.getCanonicalPath (java.io.File. (sh03-reader-resolve-source-path)))
                 (.getCanonicalPath (java.io.File. selected-path)))
      (sh03-reader-boundary-fail! request-source :selected-current-sh03-reader-source
                                 nil {:required-source sh03-reader-source-relative-path}))
    (let [snapshot (c2-pass-cache/source-snapshot! selected-path)]
      {:source-path (:canonical-path snapshot) :bytes (:bytes snapshot)
       :source-byte-count (:byte-count snapshot) :source-content-hash (:bytes-hash snapshot)})
    (catch clojure.lang.ExceptionInfo error
      (if (= "C2-HASH" (:id (ex-data error))) (throw error)
        (sh03-reader-boundary-fail! request-source :stable-current-sh03-reader-source
                                   selected-path {:cause-id (:id (ex-data error))})))
    (catch Exception error
      (sh03-reader-boundary-fail! request-source :stable-current-sh03-reader-source
                                 nil {:cause-class (.getName (class error))}))))

(defn- sh03-reader-invocation-source! [source-path selected-path expected-binding]
  (let [source (sh03-reader-read-selected-source-bytes! source-path selected-path)
        identity-keys [:source-content-hash :source-byte-count]]
    (when (and expected-binding
               (not (and (= :uniform/sh03-current-source-reader-plan-binding (:artifact expected-binding))
                         (= (select-keys source identity-keys)
                            (select-keys expected-binding identity-keys)))))
      (sh03-reader-boundary-fail!
       source-path :fresh-sh03-reader-invocation-source-binding nil {}))
    source))
