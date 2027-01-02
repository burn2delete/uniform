(ns uniform.compiler.silicon-target
  "Optional, version-locked study transport. No private checkout is needed
   to build or run the compiler. Only a configured installation is invoked."
  (:require [clojure.java.io :as io]
            [uniform.compiler.checked-core-export :as core]
            [uniform.compiler.uc01 :as uc01])
  (:import [java.lang ProcessBuilder ProcessBuilder$Redirect]
           [java.nio.file Files LinkOption Path]
           [java.nio.file.attribute FileAttribute]
           [java.util Arrays]
           [java.util.concurrent TimeUnit]))

(def ^:private driver "inet/refinement/target.mjs")

;; Pin the JavaScript import closure before invoking the separately installed
;; driver. The descriptor then binds the generated machine, board, profile,
;; runtime, registry, importer, firmware, RTL, ABI and one exact calendar.
(def ^:private scripts
  {"inet/checked-core/tools/validate.mjs" "9cbdfa18a9c0d3828a0f11a4666e844830677cc20f50d3e1f621e31de6629dea"
   "inet/execution/runtime-lock.mjs" "372d60137ee0faa580b0176232c6e98601bf1ccebf911b0614313bb7163ee1d2"
   "inet/lowering/tools/abi.mjs" "49daf45e32bc7e1aa1b91bf6b54ee0d976011225127dfe569816472879109fab"
   "inet/lowering/tools/board.mjs" "07d8b89c3e01ac68f954f80430497e6804e61525e5df182fe8914ba2e220f3e5"
   "inet/lowering/tools/image.mjs" "bda300c8814e7c736f8a40e59f1b566ed70b96fcf1bc49df4a3a2d37e216ae53"
   "inet/lowering/tools/install-subject.mjs" "037e361e5a1d4e761833ddafc7823a1c93d47951b58d7e34908c5908388c6958"
   "inet/lowering/tools/lower.mjs" "4ad4dc9c9d68cb84953123011c69a67d898b33a99fb58b0f6a225e91ee0627dd"
   "inet/profile/profile.js" "b69dedab0028feb921b6fdb3044508131f35d3a1d00a8886183380d5b0bcec45"
   driver "fa1afc066905de07f030ab4b6d5db494da0fc51cee8e3894e5fa82e97f23b6bc"})

(def ^:private registrations
  {"scheduled" "sha256:4ab589f0a70208a0a33f1ac678692f42ab204163a68cb199103527ec0f8af72e"
   "fixed" "sha256:127baeec51c19098578522dc581ed19451f64177bdfa38bb72a9cd503d4442cd"})

(defn- require! [condition reason]
  (when-not condition
    (throw (ex-info "Checked silicon-i64 target rejected"
                    {:id "U08-SILICON" :missing-fact reason :target :silicon-i64}))))

(defn- regular-bytes [^Path path limit]
  (require! (and (Files/isRegularFile path (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
                 (<= 1 (Files/size path) limit)) :bounded-regular-artifact)
  (with-open [in (Files/newInputStream path (into-array java.nio.file.OpenOption [LinkOption/NOFOLLOW_LINKS]))]
    (let [raw (.readNBytes in (inc limit))]
      (require! (<= 1 (alength raw) limit) :bounded-response)
      raw)))

(defn- check-scripts! [root]
  (doseq [[relative sha] (sort-by key scripts)]
    (let [file (io/file root relative)]
      (require! (and (= file (.getCanonicalFile file))
                     (= (str "sha256:" sha) (uc01/sha256 (regular-bytes (.toPath file) 1048576))))
                :pinned-driver))))

(defn- run-driver! [{:keys [node root calendar]} operation inputs]
  (check-scripts! root)
  (let [out (Files/createTempFile "uniform-h-target-" ".uc01" (make-array FileAttribute 0))
        args (into [node (.getPath (io/file root driver)) operation calendar] inputs)]
    (try
      (let [builder (doto (ProcessBuilder. ^java.util.List args)
                      (.directory root)
                      (.redirectOutput (.toFile out))
                      (.redirectError ProcessBuilder$Redirect/DISCARD))
            env (.environment builder)
            _ (doseq [key ["NODE_OPTIONS" "NODE_PATH" "LEAN_PATH" "LEAN_SRC_PATH" "ELAN_TOOLCHAIN"]]
                (.remove env key))
            child (.start builder)]
        (try
          (.close (.getOutputStream child))
          (require! (.waitFor child 360 TimeUnit/SECONDS) :driver-completion)
          (check-scripts! root)
          (let [raw (regular-bytes out (if (= operation "--describe") 8192 (* 64 1024 1024)))]
            (when-not (zero? (.exitValue child))
              (let [stage (try (get (uc01/decode-canonical raw) "stage") (catch Exception _ nil))]
                (throw (ex-info "Independent silicon-i64 validation failed"
                                {:id "U08-SILICON" :target :silicon-i64
                                 :missing-fact :independent-target-validation
                                 :underlying-diagnostic (if (and (string? stage) (re-matches #"[HV][0-9]{2}" stage))
                                                          stage "driver-refused")}))))
            raw)
          (finally (when (.isAlive child) (.destroyForcibly child)))))
      (finally (Files/deleteIfExists out)))))

(defn register!
  "Resolve the trusted local tools explicitly. There is no calendar default."
  [calendar]
  (let [root (System/getenv "UNIFORM_SILICON_ROOT")
        node (System/getenv "UNIFORM_SILICON_NODE")]
    (require! (contains? registrations calendar) :explicit-calendar)
    (require! (and root node (.isAbsolute (io/file root)) (.isAbsolute (io/file node))
                   (.isDirectory (io/file root)) (.isFile (io/file node)) (.canExecute (io/file node)))
              :registered-silicon-i64)
    (let [host {:root (.getCanonicalFile (io/file root))
                :node (.getCanonicalPath (io/file node)) :calendar calendar}
          ;; Registration must also fail on a source-only checkout lacking
          ;; the native importer front doors. Reproducible builds of these
          ;; local executables are part of the trusted tool installation.
          _ (doseq [tool ["typedCli" "validateCli"]]
              (let [file (io/file (:root host) "inet/checked-core/.lake/build/bin" tool)]
                (require! (and (= file (.getCanonicalFile file))
                               (.isFile file) (.canExecute file)) :installed-silicon-importer)))
          raw (run-driver! host "--describe" [])]
      (require! (= (registrations calendar) (uc01/sha256 raw)) :locked-target-descriptor)
      (assoc host :registration (uc01/decode-canonical raw)))))

(defn available? []
  (try (every? register! (keys registrations)) (catch Exception _ false)))

(defn- quantity [value limit]
  (require! (and (string? value) (re-matches #"0|[1-9][0-9]{0,9}" value)
                 (<= (Long/parseLong value) limit)) :resource-bounds)
  (Long/parseLong value))

(defn- rom-bytes [hex words]
  (require! (and (string? hex) (= (count hex) (* words 32)) (re-matches #"[0-9a-f]+" hex))
            :le128-rom)
  (let [raw (byte-array (* words 16))]
    (dotimes [i (alength raw)]
      (aset-byte raw i (unchecked-byte (Integer/parseInt ^CharSequence hex (* 2 i) (+ 2 (* 2 i)) 16))))
    raw))

(defn- required-words [core]
  (+ 22 (* 6 (count (get core "nodes"))) (* 5 (- (count (get core "bindings")) 3))))

(defn- check-image! [registration packet forwarded raw]
  (let [image (uc01/decode-canonical raw)
        m (get image "manifest")
        conf (get m "configuration")
        words (quantity (get m "imageLength") 262144)
        rom (rom-bytes (get image "romHex") words)
        req (get m "requirements")
        core (get packet "core")
        hashes (get packet "integrity")]
    (require! (= {"kind" "uniform.selector.static-image/0.1.0" "admitted" false "installed" false
                  "installable" false "authority" "none" "registration" registration}
                 (dissoc image "manifest" "romHex")) :registered-image-envelope)
    (require! (and (= "uniform.selector.install-subject/0.1.0" (get m "kind"))
                   (= "none" (get m "authority")) (false? (get m "deployment"))
                   (= hashes (select-keys m (keys hashes)))
                   (= (:package-id forwarded) (get m "packageDigest"))
                   (= (:package-request-id forwarded) (get m "requestId"))
                   (= (get-in packet ["provenance" "sources" 0 "digest"]) (get m "sourceDigest"))
                   (= (get core "requiredFeatures") (get m "coreFeatures"))
                   (= [] (get m "requiredFeatures"))
                   (= "silicon-i64" (get m "target")) (= "e0" (get m "entry"))
                   (= "0.1.0" (get m "schema")) (= "uniform.foundation.0" (get m "edition"))
                   (= "0.2.0" (get m "registry")) (= core/registry-digest (get m "registryId"))
                   (= (get registration "registry") (get m "registryDigest"))
                   (= (get registration "interchangeLock") (get m "interchangeLock"))
                   (= "scalar-select.0" (get m "fragment")))
              :source-core-and-silicon-request)
    (require! (and (= (get registration "configurationDigest") (get m "configurationIdentity")
                      (uc01/sha256 (uc01/canonical-bytes conf)))
                   (= "silicon.inet-i64-uma64.0" (get conf "profile"))
                   (= "uniform-silicon-inet-i64-uma64-128b-v0" (get conf "machine"))
                   (= (get registration "calendar") (get conf "calendar"))
                   (= (get registration "descriptor") (get conf "descriptor"))
                   (= "sha256:b4450edbded5e6e27f23d37b5bacbdbc51f891888e0766d755837baca1ee247b"
                      (uc01/sha256 (uc01/canonical-bytes (get m "portLayout")))))
              :single-context-calendar-and-abi)
    (require! (and (= "uniform-h-rom-le128/0.1" (get m "format"))
                   (= words (required-words core) (quantity (get req "romWords") 262144))
                   (= (* 8 (quantity (get req "depth") 256)) (quantity (get req "stackWords") 2048))
                   (pos? (quantity (get req "coldCallHeapWords") 4294699008))
                   (= (uc01/sha256 rom) (get m "imageRawDigest"))
                   (= [{"kind" "rom" "base" "0" "length" (str words) "wordBits" "128"
                        "digest" (get m "imageRawDigest")}] (get m "segments")))
              :image-segment-and-resources)
    {:bytes raw :manifest m :rom rom}))

(defn build!
  "Run the H importer and assembler on the forwarded bytes. Rebuild and
   compare the complete image in another process before accepting it."
  [{:keys [registration calendar] :as host} packet forwarded ^Path scratch]
  (require! (= host (register! calendar)) :stable-target-registration)
  (let [core (get packet "core")
        inputs (mapv #(str (.resolve scratch ^String %)) ["checked-core.uc01" "source.uform"])
        path (.resolve scratch "silicon.uc01")]
    (require! (and (= 0 (:c11-products forwarded))
                   (= (:package-id forwarded) (uc01/sha256 (:bytes forwarded)))
                   (= (get registrations calendar)
                      (uc01/sha256 (uc01/canonical-bytes registration)))
                   (every? #{"if" "let" "local" "literal"} (get core "requiredFeatures"))
                   (<= 22 (required-words core) 262144)) :registered-selector-fit)
    (let [built (run-driver! host "--build" inputs)
          target (check-image! registration packet forwarded built)]
      (Files/write path ^bytes built (into-array java.nio.file.OpenOption [java.nio.file.StandardOpenOption/CREATE_NEW]))
      (let [verified (run-driver! host "--verify" (conj inputs (str path)))]
        (require! (and (Arrays/equals ^bytes built ^bytes verified)
                       (Arrays/equals ^bytes built ^bytes (regular-bytes path (* 64 1024 1024))))
                  :independent-image-replay))
      target)))
