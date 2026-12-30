;; Semantic C2 pass-cache component loaded by uniform.c2-pass-cache.
;; It deliberately evaluates in the facade namespace to retain private test seams.
(defn- read-source-snapshot! [path bind-file?]
   (with-contained-host-errors
    "C16-KEY" :source-snapshot
    (fn []
      (let [source-path (normalized-absolute-path! path)
            parent (.getParent source-path)
            relative (.getFileName source-path)
            parent-identity (directory-identity parent false)]
        (with-open [raw-parent (Files/newDirectoryStream parent)]
          (let [parent-stream
                (require-secure-directory-stream!
                 raw-parent :source-snapshot)
                _ (verify-secure-directory-handle! parent-stream
                                                   parent-identity)
                {:keys [^BasicFileAttributes basic
                        ^PosixFileAttributes posix]}
                (secure-child-attributes parent-stream relative)
                links (correlated-unix-link-count! source-path basic
                                                   "C16-KEY")]
            (when-not (and (.isRegularFile basic)
                           (not (.isSymbolicLink basic))
                           (= 1 links)
                           (= (current-owner-name) (.getName (.owner posix)))
                           (<= 0 (.size basic)))
              (cache-fail!
               "C16-KEY" "source snapshot is not a secure file"
               {:path (str source-path)
                :regular-file? (.isRegularFile basic)
                :symbolic-link? (.isSymbolicLink basic)
                :link-count links
                :owner (.getName (.owner posix))
                :required-owner (current-owner-name)
                :observed-bytes (.size basic)}))
            (let [expected-size (long (.size basic))
                  raw-channel
                  (.newByteChannel ^SecureDirectoryStream parent-stream relative
                                   (HashSet. [StandardOpenOption/READ
                                              LinkOption/NOFOLLOW_LINKS])
                                   (make-array FileAttribute 0))
                  channel
                  (require-file-channel! raw-channel "C16-KEY"
                                         :source-snapshot)]
              (with-open [channel channel]
                (let [first-bytes
                      (read-channel-exact! channel expected-size "C16-KEY"
                                           "source snapshot")
                      _ (.position channel 0)
                      second-bytes
                      (read-channel-exact! channel expected-size "C16-KEY"
                                           "source snapshot recheck")
                      after-attributes
                      (secure-child-attributes parent-stream relative)
                      ^BasicFileAttributes after (:basic after-attributes)
                      ^PosixFileAttributes after-posix
                      (:posix after-attributes)
                      after-links
                      (correlated-unix-link-count! source-path after "C16-KEY")]
                  (when-not (and (= expected-size (.size channel))
                                 (same-basic-file? basic after)
                                 (= 1 after-links)
                                 (= (.getName (.owner posix))
                                    (.getName (.owner after-posix)))
                                 (= (.permissions posix)
                                    (.permissions after-posix))
                                 (java.util.Arrays/equals
                                  ^bytes first-bytes ^bytes second-bytes))
                    (cache-fail! "C16-KEY"
                                 "source changed during stable double snapshot"
                                 {:path (str source-path)}))
                  (verify-secure-directory-handle! parent-stream
                                                   parent-identity)
                  (verify-directory-identity! parent-identity)
                  (cond-> {:artifact :uniform/source-snapshot
                           :schema-version 1
                           :canonical-path (str source-path)
                           :byte-count (alength first-bytes)
                           :bytes-hash (str "sha256:" (digest/sha256-bytes-hex first-bytes))
                           :bytes first-bytes}
                    bind-file? (assoc :file-key (some-> (.fileKey basic) str))))))))))))

(defn source-snapshot!
  "Read a no-follow regular source file into one immutable snapshot.

  The returned byte array is an execution input, not part of the key record;
  only its byte count and SHA-256 identity enter the semantic preimage."
  [path]
  (read-source-snapshot! path false))

(defn file-bound-source-snapshot!
  "Private receipt transport. Carry the file key checked on both sides of
  the double read. Never include this extra field in a semantic cache key."
  [path]
  (let [snapshot (read-source-snapshot! path true)]
    (when-not (seq (:file-key snapshot))
      (cache-fail! "C16-KEY" "source snapshot requires a stable file identity" {}))
    snapshot))

(defn bounded-source-snapshot!
  "Compatibility entrypoint; legacy size arguments impose no admission quota."
  ([path] (source-snapshot! path))
  ([path _legacy-size] (source-snapshot! path)))
