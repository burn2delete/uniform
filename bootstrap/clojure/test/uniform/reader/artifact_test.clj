(ns uniform.reader.artifact-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.reader :as reader]
            [uniform.reader.pure-text :as pure-text]))

(defn- fixture [disposition stem extension]
  (str "bootstrap/clojure/fixtures/" disposition "/" stem extension))

(defn- operations []
  {:read-source-form-records bootstrap/read-source-form-records
   :validate-ns-syntax! bootstrap/validate-ns-syntax!
   :reader-module-context bootstrap/reader-module-context
   :syntax-object-stream bootstrap/syntax-object-stream
   :l1-source-unit-artifacts bootstrap/l1-source-unit-artifacts
   :standard-reader-options bootstrap/standard-reader-options
   :uniform-source-extension bootstrap/uniform-source-extension
   :uniform-source-kind bootstrap/uniform-source-kind
   :utf8-byte-count bootstrap/utf8-byte-count})

(defn- direct-artifact [path text]
  (reader/read-source-artifact
   path text (bootstrap/reader-project-context-for-source path) (operations)))

(defn- rejection [thunk]
  (try (thunk) ::unexpected-success
       (catch clojure.lang.ExceptionInfo exception exception)))

(deftest paired-source-artifacts-preserve-the-existing-reader-product
  (doseq [[extension kind] [[".uform" :uniform-branded-source]]]
    (let [path (fixture "accepted" "surface-syntax" extension)
          text (slurp path)
          direct (direct-artifact path text)
          compatibility (bootstrap/read-source-artifact path text)
          file-artifact (bootstrap/read-file-artifact path)
          syntax (:syntax-object-stream direct)]
      (is (= direct compatibility file-artifact))
      (is (= direct (direct-artifact path text)))
      (is (= :uniform/stage0-reader-artifact (:kind direct)))
      (is (= {:path path :extension extension :encoding :utf-8
              :source-kind kind :byte-count (bootstrap/utf8-byte-count text)
              :form-count 2}
             (:source direct)))
      (is (= {:module 'syntax.surface :profile :hosted :target :jvm :safety :safe}
             (select-keys (:module-context direct)
                          [:module :profile :target :safety])))
      (is (= {:doc "metadata survives reading"} (:metadata (second syntax))))
      (is (= path (get-in (first syntax) [:span :source])))
      (is (= 0 (get-in (first syntax) [:span :byte-start])))
      (is (= 1 (get-in (first syntax) [:span :start :line])))
      (is (seq (:namespace-clause-syntax direct)))
      (is (not (contains? (:module-context direct) :namespace-clause-syntax)))
      (is (= [] (:diagnostics direct)))
      (is (= path (get-in direct [:source-unit-record :path])))
      (is (= extension (get-in direct [:source-unit-record :extension])))
      (is (= kind (get-in direct [:source-unit-record :source-kind])))
      (is (re-matches #"sha256:[0-9a-f]{64}"
                      (get-in direct [:source-unit-record :source-id]))))))

(deftest identity-remains-sensitive-to-source-options-and-project-context
  (let [path (fixture "accepted" "surface-syntax" ".uform")
        text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        produce #(reader/read-source-artifact path %1 %2 %3)
        original (produce text context (operations))
        source-id #(get-in % [:source-unit-record :source-id])
        changed-text (produce (str text "\n") context (operations))
        changed-options
        (produce text context
                 (assoc-in (operations) [:standard-reader-options :retain-comments] false))
        changed-context
        (produce text (assoc context :project-root-id
                             (bootstrap/reader-canonical-hash {:project :other}))
                 (operations))]
    (is (= (source-id original) (source-id (produce text context (operations)))))
    (is (not= (source-id original) (source-id changed-text)))
    (is (not= (source-id original) (source-id changed-options)))
    (is (not= (source-id original) (source-id changed-context)))
    (is (= (:syntax-object-stream original) (:syntax-object-stream changed-text)))
    (is (= (:source original) (:source changed-options)))
    (is (not= (:source original) (:source changed-text)))))

(deftest real-invalid-inputs-retain-stage-owned-diagnostics
  (doseq [extension [".uform"]
          [stem expected] [["surface-syntax-l1-delimiter" "L1-DELIMITER"]]]
    (let [path (fixture "rejected" stem extension)
          text (slurp path)
          direct (rejection #(direct-artifact path text))
          compatibility (rejection #(bootstrap/read-source-artifact path text))]
      (is (instance? clojure.lang.ExceptionInfo direct))
      (is (= expected (:id (ex-data direct))))
      (is (= (ex-message direct) (ex-message compatibility)))
      (is (= (ex-data direct) (ex-data compatibility)))
      (is (= path (get-in (ex-data direct) [:source-span :source]))))))

(deftest namespace-shape-rejection-remains-with-the-reader-owner
  (let [path (fixture "rejected" "invalid-ns-shape" ".uform")
        text (slurp path)
        direct (rejection #(direct-artifact path text))
        compatibility (rejection #(bootstrap/read-source-artifact path text))]
    (is (= "L1-NS-SHAPE" (:id (ex-data direct))))
    (is (= (ex-data direct) (ex-data compatibility)))))

(deftest compatibility-interposition-and-operation-order-survive-extraction
  (let [path (fixture "accepted" "surface-syntax" ".uform")
        text (slurp path)
        calls (atom [])
        original (operations)
        observed
        (into {} (map (fn [[key operation]]
                        [key (if (fn? operation)
                               (fn [& args]
                                 (swap! calls conj [key args])
                                 (apply operation args))
                               operation)]) original))
        context (bootstrap/reader-project-context-for-source path)
        result (reader/read-source-artifact path text context observed)]
    (is (= result (bootstrap/read-source-artifact path text context)))
    (is (= [:read-source-form-records :validate-ns-syntax!
            :reader-module-context :syntax-object-stream :l1-source-unit-artifacts
            :uniform-source-extension :uniform-source-kind :utf8-byte-count]
           (mapv first @calls)))
    (is (= [path text bootstrap/standard-reader-options context]
           (second (nth @calls 4))))
    (testing "a rejection is propagated unchanged before later stages run"
      (let [sentinel (ex-info "owner rejection" {:id "L1-NS-SHAPE" :owner :reader})
            later-calls (atom 0)
            raised
            (with-redefs [bootstrap/validate-ns-syntax! (fn [& _] (throw sentinel))
                          bootstrap/syntax-object-stream
                          (fn [& _] (swap! later-calls inc))]
              (rejection #(bootstrap/read-source-artifact path text context)))]
        (is (identical? sentinel raised))
        (is (zero? @later-calls))))
    (testing "the compatibility wrapper enters the stage API"
      (let [seen (atom nil)
            sentinel {:kind :test-seam}
            result
            (with-redefs [reader/read-source-artifact
                          (fn [& args] (reset! seen args) sentinel)]
              (bootstrap/read-source-artifact path text context))]
        (is (identical? sentinel result))
        (is (= [path text context] (vec (take 3 @seen))))
        (is (= (operations) (last @seen)))))))

(deftest namespace-contract-is-narrow-and-preserves-compatibility-arities
  (let [contract (:uniform/namespace-contract (meta #'reader/read-source-artifact))]
    (is (= #{'read-source-artifact 'decode-source-bytes 'read-source-text 'reject-source-path!
             'compatibility-reader-products 'validate-native-reader-report! 'native-document-projection
             'tokenize-compatibility-source 'build-compatibility-forms
             'classify-compatibility-token 'reject-compatibility-numeric! 'decode-compatibility-atom
             'decode-compatibility-string 'decode-compatibility-character 'parse-compatibility-records
             'ordered-occurrences 'strip-reader-internal-metadata 'rehydrate-ordered-form-tree
             'with-stage0-host-numeric-literals 'project-selected-node}
           (set (keys (ns-publics 'uniform.reader)))))
    (let [projection (get-in contract [:public-api 'project-selected-node])]
      (is (= (:arglists (meta #'reader/project-selected-node)) (:arglists projection)))
      (is (= :none (:admission projection)))
      (is (every? false? ((juxt :authenticates-inputs? :opens-source? :selects-branches?)
                          projection))))
    (is (= (set (keys (:public-api contract)))
           (set (keep (fn [[name operation]]
                        (when (:uniform/namespace-contract (meta operation)) name))
                      (ns-interns 'uniform.reader)))))
    (is (every? #(= contract (:uniform/namespace-contract (meta %)))
                (vals (ns-publics 'uniform.reader))))
    (is (every? #(not (:private (meta %)))
                (vals (ns-publics 'uniform.reader))))
    (is (empty? (ns-aliases 'uniform.reader)))
    (is (= :native-reader-intake-literals-tokenization-forms-products-report-validation-and-document-projection (:contract-boundary contract)))
    (is (= ['clojure.core] (get-in contract [:dependency-direction :requires])))
    (is (= ['uniform.bootstrap 'uniform.cli 'uniform.release]
           (get-in contract [:dependency-direction :forbids])))
    (is (= (set (:operation-inputs contract)) (set (keys (operations)))))
    (is (= ["L1-SOURCE-ENCODING" "L1-SOURCE-EXTENSION"] (get-in contract [:diagnostic-ownership :owns])))
    (is (= :supplied-caller (get-in contract [:diagnostic-ownership :admission-owner])))
    (is (= ["C2-ENCODING"] (get-in contract [:diagnostic-ownership :delegates])))
    (is (true? (get-in contract [:public-api 'read-source-text :opens-source?])))
    (is (false? (get-in contract [:public-api 'read-source-text :grants-file-authority?])))
    (is (true? (:clojure-seed-boundary? contract)))
    (is (false? (:canonical-c2-reader? contract)))
    (is (false? (:authenticated-reader? contract)))
    (is (false? (:self-hosted? contract)))
    (is (= '([source-path source-text] [source-path source-text project-context])
           (:arglists (meta #'bootstrap/read-source-artifact))))
    (is (= '([path]) (:arglists (meta #'bootstrap/read-uniform-source-text))))))

(defn- decode [path bytes]
  (reader/decode-source-bytes #'bootstrap/sha256-bytes-hex #'bootstrap/fail! path bytes))

(defn- raw-bytes [values] (byte-array (map unchecked-byte values)))

(defn- read-native-source [path]
  (reader/read-source-text #'bootstrap/uniform-source?
                           #'bootstrap/source-path-policy-fail!
                           #'bootstrap/decode-uniform-source-bytes
                           #'bootstrap/sh03-reader-read-target-source-bytes! path))

(defn- with-native-source-file [extension bytes f]
  (let [path (java.nio.file.Files/createTempFile
              "uniform-reader-intake-" extension
              (make-array java.nio.file.attribute.FileAttribute 0))]
    (try
      (java.nio.file.Files/write path bytes (make-array java.nio.file.OpenOption 0))
      (f (.toString path))
      (finally (java.nio.file.Files/deleteIfExists path)))))

(deftest native-source-intake-preserves-real-file-bytes-and-spellings
  (doseq [extension [".uform"]]
    (let [text "first\r\n\u03bb\n" input (.getBytes text "UTF-8")]
      (with-native-source-file
        extension input
        (fn [path]
          (is (= text (read-native-source path) (bootstrap/read-uniform-source-text path)))
          (is (= (seq input) (seq (java.nio.file.Files/readAllBytes
                                  (.toPath (java.io.File. path))))))
          (is (= extension (bootstrap/uniform-source-extension path))))))))

(deftest extension-refusal-precedes-source-decoding-and-retains-byte-hash
  (let [input (raw-bytes [65 195 40]) calls (atom 0)]
    (with-native-source-file
      ".txt" input
      (fn [path]
        (with-redefs [bootstrap/decode-uniform-source-bytes
                      (fn [& _] (swap! calls inc) (throw (ex-info "unexpected decode" {})))]
          (doseq [invoke [read-native-source bootstrap/read-uniform-source-text]]
            (let [data (ex-data (rejection #(invoke path)))
                  hash (str "sha256:" (bootstrap/sha256-bytes-hex input))]
              (is (= "L1-SOURCE-EXTENSION" (:id data)))
              (is (= hash (:source-id data) (get-in data [:primary :artifact])))
              (is (= path (get-in data [:source-span :source])))
              (is (= 3 (get-in data [:facts :byte-count])))))
          (is (zero? @calls)))))))

(deftest native-intake-reads-the-decoder-var-after-path-policy
  (doseq [invoke [read-native-source bootstrap/read-uniform-source-text]]
    (with-native-source-file
      ".uform" (.getBytes "before" "UTF-8")
      (fn [path]
        (let [events (atom []) original-decoder bootstrap/decode-uniform-source-bytes]
          (with-redefs [bootstrap/uniform-source?
                        (fn [observed]
                          (swap! events conj [:predicate observed])
                          (spit path "after" :encoding "UTF-8")
                          (alter-var-root
                           #'bootstrap/decode-uniform-source-bytes
                           (constantly (fn [observed bytes]
                                         (swap! events conj [:late-decoder observed (vec bytes)])
                                         (original-decoder observed bytes))))
                          true)
                        bootstrap/source-path-policy-fail! (fn [& _] (throw (ex-info "unexpected policy refusal" {})))
                        bootstrap/decode-uniform-source-bytes (fn [& _] (throw (ex-info "stale decoder" {})))]
            (is (= "after" (invoke path))))
          (is (= [[:predicate path] [:late-decoder path (vec (.getBytes "after" "UTF-8"))]] @events)))))))

(deftest native-intake-preserves-original-dependency-exceptions
  (with-native-source-file
    ".uform" (.getBytes "source" "UTF-8")
    (fn [path]
      (doseq [invoke [read-native-source bootstrap/read-uniform-source-text]
              port [:predicate :policy :decoder :bytes]]
        (let [sentinel (ex-info "native intake dependency failure" {:port port})
              fail (fn [& _] (throw sentinel))
              substitutions
              (case port
                :predicate {#'bootstrap/uniform-source? fail}
                :policy {#'bootstrap/uniform-source? (constantly false)
                         #'bootstrap/source-path-policy-fail! fail}
                :decoder {#'bootstrap/decode-uniform-source-bytes fail}
                :bytes {#'bootstrap/sh03-reader-read-target-source-bytes! fail})]
          (with-redefs-fn substitutions
            #(is (identical? sentinel (rejection (fn [] (invoke path)))))))))))

(deftest missing-native-files-fail-before-decoder-invocation
  (with-native-source-file
    ".uform" (byte-array 0)
    (fn [path]
      (java.nio.file.Files/delete (.toPath (java.io.File. path)))
      (let [calls (atom 0)]
        (with-redefs [bootstrap/decode-uniform-source-bytes
                      (fn [& _] (swap! calls inc) (throw (ex-info "unexpected decoder" {})))]
          (doseq [invoke [read-native-source bootstrap/read-uniform-source-text]]
            (let [error (ex-data (rejection #(invoke path)))]
              (is (= "C2-ENCODING" (:id error)))
              (is (= path (get-in error [:source-span :source])))
              (is (= :source-file-attributes (get-in error [:facts :failure-kind])))
              (is (= "java.nio.file.NoSuchFileException"
                     (get-in error [:facts :contained-host-error])))))
          (is (zero? @calls)))))))

(deftest strict-utf8-preserves-valid-bytes-as-text-without-consulting-error-ports
  (let [contract (:uniform/namespace-contract (meta #'reader/decode-source-bytes))]
    (is (= (:arglists (meta #'reader/decode-source-bytes))
           (get-in contract [:public-api 'decode-source-bytes :arglists])))
    (is (= :none (get-in contract [:public-api 'decode-source-bytes :admission])))
    (is (false? (get-in contract [:public-api 'decode-source-bytes :opens-source?]))))
  (doseq [text ["" "ascii" "first\r\nsecond\n" "\u03bb" "\u00e9" "\u4e2d"
                (String. (Character/toChars 128578)) "\u0000" "\ufefftext"]]
    (let [input (.getBytes ^String text "UTF-8")]
      (is (= text (decode "valid.uform" input)
             (bootstrap/decode-uniform-source-bytes "valid.uform" input)))
      (with-redefs [bootstrap/sha256-bytes-hex (fn [_] (throw (ex-info "Unexpected hash" {})))
                    bootstrap/fail! (fn [& _] (throw (ex-info "Unexpected diagnostic" {})))]
        (is (= text (decode "valid.uform" input)))))))

(deftest malformed-utf8-keeps-exact-byte-source-hash-and-diagnostic-provenance
  (doseq [values [[195] [195 40] [65 195 40] [128] [192 175] [224 128 175]
                  [237 160 128] [240 159 153] [244 144 128 128] [245 128 128 128] [255]]]
    (let [input (raw-bytes values)
          path "malformed.uform"
          direct (rejection #(decode path input))
          compatibility (rejection #(bootstrap/decode-uniform-source-bytes path input))
          data (ex-data direct)
          raw-hash (str "sha256:" (bootstrap/sha256-bytes-hex input))]
      (is (= "L1-SOURCE-ENCODING" (:id data)))
      (is (= (ex-message direct) (ex-message compatibility)))
      (is (= data (ex-data compatibility)))
      (is (= raw-hash (:source-id data) (get-in data [:facts :bytes-hash])))
      (is (= path (get-in data [:source-span :source])))
      (is (= (:source-span data) (get-in data [:primary :span])))
      (is (= raw-hash (get-in data [:primary :artifact])))
      (is (= {:stage :source-decoding :encoding :utf-8} (:reader-state data)))))
  (let [data (ex-data (rejection #(decode "offset.uform" (raw-bytes [65 195 40]))))]
    (is (= {:source "offset.uform" :byte-start 1 :byte-end 2} (:source-span data)))
    (is (= 1 (get-in data [:facts :malformed-input-length])))))

(deftest real-invalid-source-files-stop-before-form-reading
  (doseq [extension [".uform"]]
    (let [path (java.nio.file.Files/createTempFile
                "uniform-stage-utf8-" extension
                (make-array java.nio.file.attribute.FileAttribute 0))
          input (raw-bytes [65 195 40]) reads (atom 0)]
      (try
        (java.nio.file.Files/write path input (make-array java.nio.file.OpenOption 0))
        (let [error
              (with-redefs [bootstrap/read-source-form-records
                            (fn [& _] (swap! reads inc) (throw (ex-info "Unexpected parser" {})))]
                (rejection #(bootstrap/read-file-artifact (str path))))]
          (is (= "L1-SOURCE-ENCODING" (:id (ex-data error))))
          (is (= (str path) (get-in (ex-data error) [:source-span :source])))
          (is (= (str "sha256:" (bootstrap/sha256-bytes-hex input)) (:source-id (ex-data error))))
          (is (zero? @reads)))
        (finally (java.nio.file.Files/deleteIfExists path))))))

(deftest raw-byte-hash-and-diagnostic-var-order-and-exceptions-remain-native
  ;; Explicit trusted host interposition only; no authenticated input or grant.
  (doseq [operation [decode bootstrap/decode-uniform-source-bytes]]
    (let [input (raw-bytes [195 40]) original-hash bootstrap/sha256-bytes-hex
          calls (atom [])
          final (fn [id message data]
                  (swap! calls conj [:diagnostic id message (:source-id data)])
                  (throw (ex-info message (assoc data :id id))))]
      (with-redefs [bootstrap/sha256-bytes-hex
                    (fn [bytes]
                      (swap! calls conj [:hash (vec bytes)])
                      (alter-var-root #'bootstrap/fail! (constantly final))
                      (original-hash bytes))
                    bootstrap/fail! (fn [& _] (throw (ex-info "Premature diagnostic root" {})))]
        (let [error (rejection #(operation "late.uform" input))]
          (is (= "L1-SOURCE-ENCODING" (:id (ex-data error))))))
      (is (= [:hash :diagnostic] (mapv first @calls)))))
  (let [sentinel (ex-info "hash owner failed" {:id "HASH-OWNER"}) diagnostics (atom 0)
        error (with-redefs [bootstrap/sha256-bytes-hex (fn [_] (throw sentinel))
                            bootstrap/fail! (fn [& _] (swap! diagnostics inc))]
                (rejection #(decode "hash-failure.uform" (raw-bytes [195 40]))))]
    (is (identical? sentinel error))
    (is (zero? @diagnostics))))

(deftest intake-uses-the-late-byte-owner-and-resolves-decoder-before-capture
  ;; Isolated trusted dependency interposition, not source authentication.
  (doseq [invoke [read-native-source bootstrap/read-uniform-source-text]]
    (let [events (atom []) captured (byte-array [65 66])]
      (with-redefs [bootstrap/uniform-source?
                    (fn [path]
                      (swap! events conj [:predicate path])
                      (alter-var-root #'bootstrap/sh03-reader-read-target-source-bytes!
                        (constantly
                          (fn [selected]
                            (swap! events conj [:bytes selected])
                            (alter-var-root #'bootstrap/decode-uniform-source-bytes
                              (constantly (fn [& _] :replaced-during-capture)))
                            captured)))
                      true)
                    bootstrap/sh03-reader-read-target-source-bytes! (fn [& _] (throw (ex-info "stale byte owner" {})))
                    bootstrap/decode-uniform-source-bytes
                    (fn [path bytes]
                      (swap! events conj [:decoder path])
                      (is (identical? captured bytes))
                      :resolved-before-capture)]
        (is (= :resolved-before-capture (invoke "selected.uform"))))
      (is (= [[:predicate "selected.uform"] [:bytes "selected.uform"] [:decoder "selected.uform"]]
             @events)))))

(deftest intake-preserves-the-byte-owners-regular-file-and-final-link-policy
  (with-native-source-file
    ".uform" (.getBytes "source" "UTF-8")
    (fn [target]
      (let [link (.resolveSibling (.toPath (java.io.File. target))
                                 (str (.getName (java.io.File. target)) ".link.uform"))]
        (try
          (java.nio.file.Files/createSymbolicLink link (.toPath (java.io.File. target))
                                                 (make-array java.nio.file.attribute.FileAttribute 0))
          (let [path (.toString link)
                expected (ex-data (rejection #(bootstrap/sh03-reader-read-target-source-bytes! path)))]
            (is (= "C2-ENCODING" (:id expected)))
            (doseq [invoke [read-native-source bootstrap/read-uniform-source-text]]
              (is (= expected (ex-data (rejection #(invoke path)))))))
          (finally (java.nio.file.Files/deleteIfExists link)))))))

(defn- direct-path-refusal [path captured-bytes]
  (reader/reject-source-path! #'bootstrap/uniform-source-extension
                              #'bootstrap/canonical-source-extensions
                              #'bootstrap/sha256-bytes-hex #'bootstrap/fail!
                              path captured-bytes))

(deftest source-path-refusals-preserve-real-file-and-supplied-snapshot-provenance
  (let [captured (.getBytes "original source snapshot" java.nio.charset.StandardCharsets/UTF_8)]
    (with-native-source-file
      ".txt" captured
      (fn [path]
        (let [one (ex-data (rejection #(bootstrap/source-path-policy-fail! path)))
              two (ex-data (rejection #(bootstrap/source-path-policy-fail! path captured)))
              direct (ex-data (rejection #(direct-path-refusal path captured)))
              expected-hash (str "sha256:" (bootstrap/sha256-bytes-hex captured))]
          (is (= one two direct))
          (is (= "L1-SOURCE-EXTENSION" (:id direct)))
          (is (= {:source path :byte-start 0 :byte-end 0} (:source-span direct)))
          (is (= expected-hash (:source-id direct) (get-in direct [:facts :bytes-hash])
                 (get-in direct [:primary :artifact]) (get-in direct [:origin-chain 0 :source-id])))
          (is (= (alength captured) (get-in direct [:facts :byte-count])))
          (is (= [".uform"] (get-in direct [:facts :allowed-extensions])))
          (is (nil? (:profile direct)))
          (is (nil? (:target direct)))
          (spit path "changed on disk")
          (is (= direct (ex-data (rejection #(direct-path-refusal path captured)))))
          (is (not= expected-hash
                    (:source-id (ex-data (rejection #(bootstrap/source-path-policy-fail! path))))))
          (java.nio.file.Files/delete (.toPath (java.io.File. path)))
          (let [missing (ex-data (rejection #(bootstrap/source-path-policy-fail! path)))]
            (is (= "L1-SOURCE-EXTENSION" (:id missing)))
            (is (= path (get-in missing [:source-span :source])))
            (is (not (contains? (:facts missing) :bytes-hash)))
            (is (not (contains? (:facts missing) :byte-count)))))))))

(deftest source-path-wrapper-retains-late-stage-interposition
  (let [captured (byte-array [1 2]) observed (atom nil)]
    (with-redefs [reader/reject-source-path! (fn [& args] (reset! observed (vec args)) :stage-observed)]
      (is (= :stage-observed (bootstrap/source-path-policy-fail! "module.txt" captured)))
      (is (= [#'bootstrap/uniform-source-extension #'bootstrap/canonical-source-extensions
              #'bootstrap/sha256-bytes-hex #'bootstrap/fail! "module.txt" captured] @observed))
      (is (identical? captured (last @observed))))))

(deftest one-argument-path-wrapper-keeps-its-own-late-two-argument-call
  (let [original bootstrap/source-path-policy-fail! captured (byte-array [4 5 6])
        observed (atom nil)]
    (with-native-source-file
      ".txt" captured
      (fn [path]
        (with-redefs [bootstrap/source-path-policy-fail!
                      (fn [selected supplied] (reset! observed [selected (vec supplied)]) :late-two-arity)]
          (is (= :late-two-arity (original path)))
          (is (= [path [4 5 6]] @observed)))))))

(deftest source-path-dependencies-retain-operator-and-argument-lookup-order
  ;; Trusted host interposition only; these labels/hash do not authenticate data.
  (let [events (atom []) received (atom nil)
        after-extension (fn [& _] (swap! events conj :after-extension-failure) :after-extension)
        after-hash (fn [_ _ data] (swap! events conj :after-hash-failure)
                     (reset! received data) :after-hash)]
    (with-redefs [bootstrap/sha256-bytes-hex
                  (fn [_] (swap! events conj :hash)
                    (alter-var-root #'bootstrap/fail! (constantly after-hash)) "synthetic-byte-hash")
                  bootstrap/uniform-source-extension
                  (fn [_] (swap! events conj :extension)
                    (alter-var-root #'bootstrap/fail! (constantly after-extension))
                    (alter-var-root #'bootstrap/canonical-source-extensions (constantly #{".after"}))
                    ".observed")
                  bootstrap/canonical-source-extensions #{".before"}
                  bootstrap/fail! (fn [& _] :before-hash)]
      (is (= :after-hash (direct-path-refusal "module.txt" (byte-array [1]))))
      (is (= [:hash :extension :after-hash-failure] @events))
      (is (= ".observed" (get-in @received [:facts :actual-extension])))
      (is (= [".after"] (get-in @received [:facts :allowed-extensions])))
      (is (= "sha256:synthetic-byte-hash" (:source-id @received)))
      (is (= :after-extension (direct-path-refusal "module.txt" nil)))
      (is (= [:hash :extension :after-hash-failure :extension :after-extension-failure] @events)))))

(deftest source-path-dependency-exceptions-retain-the-original-identity
  (doseq [dependency [#'bootstrap/sha256-bytes-hex #'bootstrap/uniform-source-extension #'bootstrap/fail!]]
    (let [sentinel (IllegalStateException. "original source-path dependency exception")
          outcome (with-redefs-fn {dependency (fn [& _] (throw sentinel))}
                    #(try (direct-path-refusal "module.txt" (byte-array [1]))
                       (catch Throwable error error)))]
      (is (identical? sentinel outcome)))))

(deftest source-path-api-declares-no-input-admission-or-file-access
  (let [contract (:uniform/namespace-contract (meta #'reader/reject-source-path!))
        api (get-in contract [:public-api 'reject-source-path!])]
    (is (= (:arglists (meta #'reader/reject-source-path!)) (:arglists api)))
    (is (= :none (:admission api)))
    (is (false? (:opens-source? api)))
    (is (= '([source-path] [source-path bytes])
           (:arglists (meta #'bootstrap/source-path-policy-fail!))))))

(defn- compatibility-operations []
  {:source-unit-record-var #'bootstrap/c2-source-unit-record
   :reader-table-var #'bootstrap/stage1-reader-table
   :token-stream-var #'bootstrap/stage1-reader-token-stream
   :token-record-var #'bootstrap/c2-token-record
   :parsed-products-var #'bootstrap/stage1-reader-products-from-token-stream
   :form-record-var #'bootstrap/c2-form-record
   :reader-fail-var #'bootstrap/c2-reader-fail!
   :source-span-var #'bootstrap/source-span})

(defn- compatibility-products [path text context]
  (reader/compatibility-reader-products
   path text bootstrap/standard-reader-options context (compatibility-operations)))

(deftest compatibility-oracle-emits-real-products-with-original-provenance
  (doseq [extension [".uform"]]
    (let [path (fixture "accepted" "surface-syntax" extension)
          text (slurp path)
          context (bootstrap/reader-project-context-for-source path)
          product (compatibility-products path text context)
          source-unit (:source-unit product)
          source-id (:source-id source-unit)]
      (is (= product (bootstrap/c2-reader-products-clojure-oracle
                     path text bootstrap/standard-reader-options)))
      (is (= product (bootstrap/c2-reader-products-clojure-oracle
                     path text bootstrap/standard-reader-options context)))
      (is (= product (compatibility-products path text context)))
      (is (= path (:path source-unit)))
      (is (= extension (:extension source-unit)))
      (is (= (str "sha256:" (bootstrap/sha256-hex text)) (:bytes-hash source-unit)))
      (is (= source-id (bootstrap/reader-canonical-hash (:identity-inputs source-unit))))
      (is (seq (:token-stream product)))
      (is (seq (:form-tree product)))
      (is (= 2 (count (:parsed-records product))))
      (is (every? #(= source-id (:source-id %) (get-in % [:span :file]))
                  (concat (:token-stream product) (:form-tree product))))
      (is (every? #(= path (:source-path %))
                  (concat (:token-stream product) (:form-tree product))))
      (is (not= source-id (get-in (compatibility-products path (str text "\n") context)
                                 [:source-unit :source-id]))))))

(deftest compatibility-oracle-retains-native-malformed-source-diagnostics
  (doseq [extension [".uform"]]
    (let [path (fixture "rejected" "surface-syntax-l1-delimiter" extension)
          text (slurp path)
          context (bootstrap/reader-project-context-for-source path)
          direct (rejection #(compatibility-products path text context))
          wrapper (rejection #(bootstrap/c2-reader-products-clojure-oracle
                                path text bootstrap/standard-reader-options context))]
      (is (= "STAGE1READER002" (:id (ex-data direct))))
      (is (= (ex-message direct) (ex-message wrapper)))
      (is (= (ex-data direct) (ex-data wrapper)))
      (is (= bootstrap/standard-reader-options (:reader-options (ex-data direct))))
      (is (re-matches #"sha256:[0-9a-f]{64}" (:source-id (ex-data direct))))
      (is (= path (get-in (ex-data direct) [:source-span :source])))
      (is (instance? clojure.lang.ExceptionInfo (ex-cause direct))))))

(deftest compatibility-oracle-preserves-containment-boundaries-and-exception-causes
  (let [path "src/compatibility.uform"
        context (bootstrap/reader-project-context-for-source path)]
    (doseq [dependency [#'bootstrap/c2-source-unit-record #'bootstrap/stage1-reader-table]]
      (let [sentinel (ex-info "outside protected region" {:origin dependency})
            result (with-redefs-fn {dependency (fn [& _] (throw sentinel))}
                     #(rejection (fn [] (compatibility-products path "x" context))))]
        (is (identical? sentinel result))))
    (let [sentinel (ex-info "native parser refusal"
                            {:source-id :owner-id :reader-options :owner-options})
          result (with-redefs [bootstrap/stage1-reader-products-from-token-stream
                               (fn [& _] (throw sentinel))]
                   (rejection #(compatibility-products path "x" context)))]
      (is (not (identical? sentinel result)))
      (is (identical? sentinel (ex-cause result)))
      (is (= (ex-data sentinel) (ex-data result)))
      (is (= (ex-message sentinel) (ex-message result))))
    (let [sentinel (IllegalStateException. "opaque native parser failure")
          result (with-redefs [bootstrap/stage1-reader-products-from-token-stream
                               (fn [& _] (throw sentinel))]
                   (try (compatibility-products path "x" context)
                        (catch Throwable error error)))]
      (is (identical? sentinel result)))))

(deftest compatibility-oracle-preserves-late-owner-lookups-and-stack-containment
  (let [events (atom [])
        captured (compatibility-operations)
        replacement (fn [token source]
                      (swap! events conj :late-token)
                      (assoc token :source-id (:source-id source)))
        source-unit {:source-id :native-source}
        product
        (with-redefs [bootstrap/c2-source-unit-record
                      (fn [& _] (swap! events conj :source) source-unit)
                      bootstrap/stage1-reader-table
                      (fn [] (swap! events conj :table) :native-table)
                      bootstrap/stage1-reader-token-stream
                      (fn [& _] (swap! events conj :tokens)
                        (alter-var-root #'bootstrap/c2-token-record (constantly replacement))
                        {:tokens [{:index 0} {:index 1}]})
                      bootstrap/c2-token-record (fn [& _] (throw (AssertionError. "stale owner")))
                      bootstrap/stage1-reader-products-from-token-stream
                      (fn [_ _ _ stream] (swap! events conj :parse)
                        {:form-tree [] :root-form-ids [] :records []
                         :parsed-values (:tokens stream)})]
          (reader/compatibility-reader-products "native.uform" "" {} {} captured))]
    (is (= [:source :table :tokens :late-token :late-token :parse] @events))
    (is (identical? source-unit (:source-unit product)))
    (is (= (:token-stream product) (:parsed-values product))))
  (let [path "src/stack.uform"
        context (bootstrap/reader-project-context-for-source path)
        result (with-redefs [bootstrap/stage1-reader-token-stream
                             (fn [& _] (throw (StackOverflowError. "controlled native stack")))]
                 (rejection #(compatibility-products path "x" context)))]
    (is (= "C2-HASH" (:id (ex-data result))))
    (is (= [:stack-safe-reader-form-construction] (:missing-fields (ex-data result))))
    (is (= :reader-host-stack-overflow (get-in (ex-data result) [:facts :failure-kind])))
    (is (= "java.lang.StackOverflowError"
           (get-in (ex-data result) [:facts :contained-host-error])))))

(deftest compatibility-oracle-retains-failure-operator-before-span-lookup
  (let [events (atom [])
        path "src/stack-order.uform"
        context (bootstrap/reader-project-context-for-source path)
        result
        (with-redefs [bootstrap/c2-source-unit-record (fn [& _] {:source-id :native-source})
                      bootstrap/stage1-reader-table (constantly :native-table)
                      bootstrap/stage1-reader-token-stream
                      (fn [& _] (throw (StackOverflowError. "controlled native stack")))
                      bootstrap/source-span
                      (fn [& _]
                        (swap! events conj :span)
                        (alter-var-root #'bootstrap/c2-reader-fail!
                                        (constantly (fn [& _] :late-failure)))
                        {:source path})
                      bootstrap/c2-reader-fail!
                      (fn [& _] (swap! events conj :original-failure) :original-return)]
          (compatibility-products path "x" context))]
    (is (= :original-return result))
    (is (= [:span :original-failure] @events))))

(deftest compatibility-oracle-does-not-enter-canonical-reader-admission
  (let [path (fixture "accepted" "surface-syntax" ".uform")
        text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        forbidden (fn [& _] (throw (AssertionError. "canonical Reader route entered")))]
    (with-redefs [bootstrap/c2-reader-products forbidden
                  bootstrap/sh03-reader-resolved-result! forbidden
                  bootstrap/sh03-reader-adapt-products! forbidden
                  bootstrap/compiler-c2-reader-source-artifact forbidden]
      (is (= 2 (count (:parsed-records (compatibility-products path text context))))))))

(def ^:private native-reader-rules
  [[:source-unit-hash-stable? "C2-HASH"]
   [:token-and-form-spans-present? "C2-HASH"]
   [:abbreviation-origins-present? "C2-ABBREV"]
   [:literal-facts-present? "C2-STRING"]
   [:trivia-retained? "C2-HASH"]
   [:extension-policy-recorded? "C2-EXTENSION"]
   [:incremental-hashes-stable? "C2-HASH"]
   [:diagnostics-covered? "C2-HASH"]
   [:lexical-token-stream? "C2-HASH"]
   [:nested-form-tree? "C2-HASH"]])

(defn- validate-native-report [path artifact]
  (reader/validate-native-reader-report!
   #'bootstrap/c2-reader-capability-proof #'bootstrap/c2-reader-fail!
   #'bootstrap/source-span path artifact))

(defn- native-compatibility-view [path text]
  (let [products (compatibility-products path text (bootstrap/reader-project-context-for-source path))
        source (:source-unit products) tokens (:token-stream products) forms (:form-tree products)
        module (bootstrap/reader-module-context (:parsed-values products))
        seeds (bootstrap/c2-syntax-seed-stream path products module)
        extensions (bootstrap/c2-reader-extension-invocations forms)]
    {:kind :uniform/native-reader-compatibility-view :admission :none :authenticates-inputs? false
     :source-unit-record source :token-stream tokens :form-tree forms
     :literal-decoding-records (bootstrap/c2-literal-records forms)
     :trivia-retention-records (bootstrap/c2-trivia-records tokens)
     :reader-extension-policy {:status :registered}
     :incremental-reader-hashes (bootstrap/c2-incremental-hashes source tokens forms seeds extensions [])
     :rejected-design-coverage bootstrap/c2-reader-rejected-designs
     :semantic-error-deferment-record {:deferred? true}
     :lexical-product-validation
     (bootstrap/c2-lexical-product-validation text tokens forms (:root-form-ids products))}))

(deftest native-reader-validation-checks-real-compatibility-products-without-admission
  (doseq [extension [".uform"]]
    (let [path (fixture "accepted" "surface-syntax" extension)
          view (native-compatibility-view path (slurp path))]
      (is (= :none (:admission view)))
      (is (false? (:authenticates-inputs? view)))
      (is (= :partial (:status (bootstrap/c2-reader-capability-proof view))))
      (is (= :complete (validate-native-report path view)))
      (is (= :complete (bootstrap/c2-reader-validate! path view)))
      (doseq [[altered expected-id field]
              [[(assoc-in view [:source-unit-record :source-id] "changed") "C2-HASH" :source-unit-hash-stable?]
               [(assoc view :literal-decoding-records []) "C2-STRING" :literal-facts-present?]
               [(dissoc view :reader-extension-policy) "C2-EXTENSION" :extension-policy-recorded?]
               [(assoc-in view [:incremental-reader-hashes :token-stream] "changed") "C2-HASH" :incremental-hashes-stable?]
               [(assoc view :lexical-product-validation {}) "C2-HASH" :lexical-token-stream?]]]
        (let [failure (rejection #(validate-native-report path altered))]
          (is (= expected-id (:id (ex-data failure))))
          (is (= [field] (:missing-fields (ex-data failure))))
          (is (= path (get-in (ex-data failure) [:source-span :source]))))))))

(deftest native-reader-validation-preserves-every-rule-and-native-truthiness
  (let [path "native.uform" span {:source path :byte-start 0 :byte-end 1}
        artifact {:source-unit-record {:source-id "sha256:native" :reader-options {}}
                  :token-stream [{:span span}]}
        truthy (zipmap (map first native-reader-rules) (repeat :native-truthy))]
    (with-redefs [bootstrap/c2-reader-capability-proof (constantly truthy)
                  bootstrap/c2-reader-fail! (fn [& _] (throw (AssertionError. "truthy field rejected")))
                  bootstrap/source-span (fn [& _] (throw (AssertionError. "unneeded fallback")))]
      (is (= :complete (validate-native-report path artifact))))
    (doseq [[field id] native-reader-rules
            absent [nil false]]
      (with-redefs [bootstrap/c2-reader-capability-proof (constantly (assoc truthy field absent))]
        (let [failure (rejection #(validate-native-report path artifact))]
          (is (= id (:id (ex-data failure))))
          (is (= [field] (:missing-fields (ex-data failure))))
          (is (= (assoc span :file "sha256:native")
                 (:source-span (ex-data failure)))))))))

(deftest native-reader-validation-retains-repeated-failure-and-late-span-order
  (let [events (atom [])
        later (fn [id _ _ extra] (swap! events conj [:late id (:missing-fields extra)]) :ignored)
        result
        (with-redefs [bootstrap/c2-reader-capability-proof
                      (fn [_] (swap! events conj :proof) {})
                      bootstrap/source-span
                      (fn [& _] (swap! events conj :span)
                        (alter-var-root #'bootstrap/c2-reader-fail! (constantly later))
                        {:source "fallback"})
                      bootstrap/c2-reader-fail!
                      (fn [id _ _ extra] (swap! events conj [:first id (:missing-fields extra)]) :ignored)]
          (validate-native-report "native.uform" {}))
        failures (filterv vector? @events)]
    (is (= :complete result))
    (is (= :proof (first @events)))
    (is (= 10 (count (filter #{:span} @events))))
    (is (= (mapv (fn [[field id]] [id [field]]) native-reader-rules)
           (mapv #(subvec % 1) failures)))
    (is (= [:first] (mapv first (take 1 failures))))
    (is (every? #(= :late (first %)) (rest failures)))))

(deftest native-reader-validation-propagates-owner-exceptions-with-original-identity
  (doseq [dependency [#'bootstrap/c2-reader-capability-proof #'bootstrap/c2-reader-fail!
                      #'bootstrap/source-span]]
    (let [sentinel (ex-info "native owner exception" {:owner dependency})
          result
          (with-redefs [bootstrap/c2-reader-capability-proof (constantly {})
                        bootstrap/c2-reader-fail! (fn [& _] :ignored)
                        bootstrap/source-span (fn [& _] {})]
            (with-redefs-fn {dependency (fn [& _] (throw sentinel))}
              #(rejection (fn [] (validate-native-report "native.uform" {})))))]
      (is (identical? sentinel result)))))

(defn- native-document-operations []
  {:governing-document-var #'bootstrap/c2-reader-governing-document
   :diagnostic-ids-var #'bootstrap/c2-reader-diagnostic-ids
   :uncredited-entrypoints-var #'bootstrap/sh03-reader-uncredited-source-model-entrypoints
   :trivia-records-var #'bootstrap/c2-trivia-records
   :rejected-designs-var #'bootstrap/c2-reader-rejected-designs
   :validate-var #'bootstrap/c2-reader-validate!
   :capability-proof-var #'bootstrap/c2-reader-capability-proof
   :pure-text-options-var #'pure-text/options?
   :resource-options-var #'bootstrap/reader-resource-options?
   :artifact-id-var #'bootstrap/c2-reader-artifact-id})

(defn- native-document-views [path text]
  (let [products (compatibility-products path text (bootstrap/reader-project-context-for-source path))
        source (:source-unit products) tokens (:token-stream products) forms (:form-tree products)
        module (bootstrap/reader-module-context (:parsed-values products))
        seeds (bootstrap/c2-syntax-seed-stream path products module)
        literals (bootstrap/c2-literal-records forms)
        deferred (bootstrap/c2-deferred-semantic-literals forms)
        extensions (bootstrap/c2-reader-extension-invocations forms)
        lexical (bootstrap/c2-lexical-product-validation text tokens forms (:root-form-ids products))
        hashes (bootstrap/c2-incremental-hashes source tokens forms seeds extensions [])]
    {:overrides (bootstrap/c2-reader-overrides-from-forms (:parsed-values products))
     :products products :module-context module :source-unit source
     :lexical-token-stream? (every? true? (map lexical [:ordered-token-ids-unique? :token-raw-slices-exact? :token-provenance-complete? :no-token-contains-top-level-form?]))
     :nested-form-tree? (every? true? (map lexical [:form-ids-unique? :graph-valid? :root-form-ids-resolve? :form-raw-slices-exact? :form-links-resolve? :parent-spans-enclose-children? :collection-delimiters-resolve?]))
     :token-stream tokens :form-tree forms :top-level-form-ids (:root-form-ids products)
     :lexical-validation lexical :syntax-seeds seeds :literal-records literals
     :extension-invocations extensions :deferred-literals deferred :diagnostics []
     :incremental-hashes hashes
     :integrity-record (bootstrap/c2-reader-product-integrity-record source (:root-form-ids products) hashes literals deferred)}))

(defn- project-native-document [path text context views operations]
  (reader/native-document-projection path text context bootstrap/standard-reader-options views operations))

(deftest native-document-projection-emits-real-products-with-preserved-identity
  (doseq [extension [".uform"]]
    (let [path (fixture "accepted" "surface-syntax" extension) text (slurp path)
          context (bootstrap/reader-project-context-for-source path)
          views (native-document-views path text)
          source (with-meta (:source-unit views) {:ai/human-review :required})
          overrides {:unsafe-island :native-fixture :ai/human-review :required}
          views (assoc views :source-unit source :overrides overrides)
          envelope (project-native-document path text context views (native-document-operations))
          artifact (:artifact envelope)]
      (is (= {:kind :uniform/native-c2-document-projection :admission :none :authenticates-inputs? false}
             (dissoc envelope :artifact)))
      (is (= :uniform/stage0-c2-reader-document-artifact (:kind artifact)))
      (is (= :partial (get-in artifact [:capability-based-proof :status])))
      (is (= :partial (get-in artifact [:c2-reader-results :status])))
      (is (true? (get-in artifact [:uniform-reader-boundary :clojure-adapter-residual?])))
      (is (false? (get-in artifact [:uniform-reader-boundary :self-hosted?])))
      (is (identical? source (:source-unit-record artifact)))
      (is (identical? overrides (:source-overrides artifact)))
      (is (= {:ai/human-review :required} (meta (:source-unit-record artifact))))
      (doseq [[input output] [[:token-stream :token-stream] [:form-tree :form-tree]
                              [:syntax-seeds :syntax-seed-stream] [:literal-records :literal-decoding-records]
                              [:integrity-record :reader-product-integrity] [:incremental-hashes :incremental-reader-hashes]]]
        (is (identical? (get views input) (get artifact output))))
      (is (= path (get-in artifact [:module :source-path])))
      (is (= (:artifact-id artifact) (bootstrap/c2-reader-artifact-id artifact)))
      (is (not= (:artifact-id artifact) (bootstrap/c2-reader-artifact-id envelope)))
      (is (= envelope (project-native-document path text context views (native-document-operations)))))))

(deftest native-document-projection-refuses-real-altered-views-before-identity
  (let [path (fixture "accepted" "surface-syntax" ".uform") text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        views (native-document-views path text)]
    (doseq [[changed id field]
            [[(assoc-in views [:source-unit :source-id] "changed") "C2-HASH" :source-unit-hash-stable?]
             [(assoc views :literal-records []) "C2-STRING" :literal-facts-present?]
             [(assoc-in views [:incremental-hashes :token-stream] "changed") "C2-HASH" :incremental-hashes-stable?]
             [(assoc views :lexical-validation {}) "C2-HASH" :lexical-token-stream?]
             [(assoc-in views [:source-unit :reader-options :retain-comments] false) "C2-HASH" :trivia-retained?]]]
      (let [failure
            (with-redefs [bootstrap/c2-reader-artifact-id (fn [& _] (throw (AssertionError. "identity after refusal")))]
              (rejection #(project-native-document path text context changed (native-document-operations))))]
        (is (= id (:id (ex-data failure))))
        (is (= [field] (:missing-fields (ex-data failure))))
        (is (= path (get-in (ex-data failure) [:source-span :source])))))))

(deftest native-document-projection-closes-ports-before-view-observation
  (let [observations (atom 0)
        views (reify clojure.lang.ILookup
                (valAt [_ _] (swap! observations inc) (throw (AssertionError. "views observed")))
                (valAt [_ _ _] (swap! observations inc) (throw (AssertionError. "views observed"))))
        operations (native-document-operations)]
    (doseq [ports (concat (map #(dissoc operations %) (keys operations))
                          [(assoc operations :source-constructor (fn [& _] :forbidden)) {}])]
      (let [failure (rejection #(project-native-document "native.uform" "" {} views ports))]
        (is (= :native-c2-assembly-operations (:id (ex-data failure))))))
    (is (zero? @observations))))

(deftest native-document-projection-preserves-opaque-inputs-without-callback-type-guards
  (let [sentinel (ex-info "original opaque product lookup" {:native :opaque})
        products (reify clojure.lang.ILookup
                   (valAt [_ _] (throw sentinel))
                   (valAt [_ _ _] (throw sentinel)))
        views {:products products}
        operations (native-document-operations)
        result (rejection #(project-native-document "native.uform" "" {} views operations))]
    (is (identical? sentinel result)))
  (let [sentinel (ex-info "original opaque view lookup" {:native :opaque-view})
        views (reify clojure.lang.ILookup
                (valAt [_ _] (throw sentinel))
                (valAt [_ _ _] (throw sentinel)))
        operations (zipmap (keys (native-document-operations)) (repeat (Object.)))
        result (rejection #(project-native-document "native.uform" "" {} views operations))]
    (is (identical? sentinel result))))

(deftest native-document-projection-preserves-original-late-snapshots-and-duplicate-proof
  (let [path (fixture "accepted" "surface-syntax" ".uform") text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        views (native-document-views path text)
        events (atom []) proofs (atom []) proof-inputs (atom []) validation-input (atom nil) identity-input (atom nil)
        original-trivia bootstrap/c2-trivia-records
        late-id (fn [artifact] (swap! events conj :late-identity) (reset! identity-input artifact) :native-control-id)
        envelope
        (with-redefs-fn
          {#'bootstrap/c2-reader-governing-document :before-trivia-document
           #'bootstrap/c2-reader-diagnostic-ids ["before-trivia-id"]
           #'bootstrap/sh03-reader-uncredited-source-model-entrypoints [:before-trivia-entrypoint]
           #'bootstrap/c2-reader-rejected-designs [:before-trivia-design]
           #'bootstrap/c2-trivia-records
           (fn [tokens]
             (swap! events conj :trivia)
             (alter-var-root #'bootstrap/c2-reader-governing-document (constantly :after-trivia-document))
             (alter-var-root #'bootstrap/c2-reader-diagnostic-ids (constantly ["after-trivia-id"]))
             (alter-var-root #'bootstrap/sh03-reader-uncredited-source-model-entrypoints (constantly [:after-trivia-entrypoint]))
             (alter-var-root #'bootstrap/c2-reader-rejected-designs (constantly [:after-trivia-design]))
             (original-trivia tokens))
           #'bootstrap/c2-reader-validate!
           (fn [_ artifact]
             (swap! events conj :validate) (reset! validation-input artifact)
             (bootstrap/c2-reader-capability-proof artifact)
             (alter-var-root #'bootstrap/c2-reader-diagnostic-ids (constantly ["after-validation-id"])) :ignored)
           #'bootstrap/c2-reader-capability-proof
           (fn [artifact]
             (swap! events conj :proof) (swap! proof-inputs conj artifact)
             (let [proof {:status :partial :native-control-proof (inc (count @proofs))}]
               (swap! proofs conj proof) proof))
           #'pure-text/options?
           (fn [_] (swap! events conj :pure)
             (alter-var-root #'bootstrap/c2-reader-artifact-id (constantly late-id)) false)
           #'bootstrap/reader-resource-options? (fn [_] (swap! events conj :resource) false)
           #'bootstrap/c2-reader-artifact-id (fn [& _] (throw (AssertionError. "stale identity callback")))}
          #(project-native-document path text context views (native-document-operations)))
        artifact (:artifact envelope)]
    ;; This trace and these snapshots were measured from the original raw tail.
    ;; Native map literal evaluation must not be inferred from textual field order.
    (is (= [:trivia :validate :proof :proof :pure :resource :late-identity] @events))
    (is (= :after-trivia-document (:governing-document artifact)))
    (is (= ["after-trivia-id"] (get-in artifact [:pass :rejects])))
    (is (= [:after-trivia-entrypoint] (get-in artifact [:uniform-reader-boundary :uncredited-source-models :entrypoints])))
    (is (= [:after-trivia-design] (:rejected-design-coverage artifact)))
    (is (= ["after-validation-id"] (get-in artifact [:c2-reader-results :required-diagnostic-ids])))
    (is (= 2 (count @proofs)))
    (is (every? #(identical? @validation-input %) @proof-inputs))
    (is (identical? (second @proofs) (:capability-based-proof artifact)))
    (is (not (contains? @validation-input :capability-based-proof)))
    (is (not (contains? @validation-input :artifact-id)))
    (is (= (dissoc artifact :artifact-id) @identity-input))
    (is (= :uniform/stage0-c2-reader-document-artifact (:kind @identity-input)))
    (is (not (contains? @identity-input :admission)))
    (is (= :native-control-id (:artifact-id artifact)))))

(deftest native-document-projection-preserves-policy-branches-without-source-execution
  (let [path (fixture "accepted" "surface-syntax" ".uform") text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        views (native-document-views path text)
        options bootstrap/standard-reader-options
        forbidden (fn [& _] (throw (AssertionError. "source construction from native policy projection")))]
    (doseq [mode [:standard :pure-text :resource]]
      (let [events (atom []) identity-input (atom nil)
            envelope
            (with-redefs-fn
              {#'pure-text/options? (fn [observed] (is (identical? options observed))
                                     (swap! events conj :pure) (= mode :pure-text))
               #'bootstrap/reader-resource-options? (fn [observed] (is (identical? options observed))
                                                      (swap! events conj :resource) (= mode :resource))
               #'bootstrap/c2-reader-artifact-id (fn [artifact] (reset! identity-input artifact) :policy-control-id)
               #'bootstrap/compiler-c2-reader-source-artifact forbidden
               #'bootstrap/sh03-reader-resolved-result! forbidden
               #'bootstrap/reader-resource-products! forbidden}
              #(reader/native-document-projection path text context options views (native-document-operations)))
            artifact (:artifact envelope)
            extensions (get-in artifact [:reader-extension-policy :extensions])]
        (is (= (if (= mode :pure-text) [:pure] [:pure :resource]) @events))
        (is (= (dissoc artifact :artifact-id) @identity-input))
        (case mode
          :standard
          (do (is (= ['inst 'uuid] (mapv :tag extensions)))
              (is (not (contains? (:uniform-reader-boundary artifact) :pure-text-reconstruction-input))))
          :pure-text
          (do (is (= [{:tag 'text :handler 'sh03-reader-read-text :build-effects #{}
                       :capabilities #{} :profiles #{:meta} :output :syntax-seed}] extensions))
              (is (identical? text (get-in artifact [:uniform-reader-boundary :pure-text-reconstruction-input :source-text])))
              (is (identical? context (get-in artifact [:uniform-reader-boundary :pure-text-reconstruction-input :project-context]))))
          :resource
          (do (is (= [{:tag 'resource :handler 'uniform.reader/read-input :build-effects #{:build/read-file}
                       :capabilities #{:fs/read} :profiles #{:meta} :output :syntax-seed}] extensions))
              (is (not (contains? (:uniform-reader-boundary artifact) :pure-text-reconstruction-input)))))
        (is (= :none (:admission envelope)))
        (is (false? (:authenticates-inputs? envelope)))))))

(deftest native-document-projection-propagates-owner-exceptions-unchanged
  (let [path (fixture "accepted" "surface-syntax" ".uform") text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        views (native-document-views path text)]
    (doseq [dependency [#'bootstrap/c2-trivia-records #'bootstrap/c2-reader-validate!
                        #'bootstrap/c2-reader-capability-proof #'pure-text/options?
                        #'bootstrap/reader-resource-options? #'bootstrap/c2-reader-artifact-id]]
      (let [sentinel (ex-info "native projection owner exception" {:owner dependency})
            result (with-redefs-fn {dependency (fn [& _] (throw sentinel))}
                     #(rejection (fn [] (project-native-document path text context views (native-document-operations)))))]
        (is (identical? sentinel result))))))

(deftest native-document-projection-keeps-every-proof-refusal-before-policy-and-identity
  (let [path (fixture "accepted" "surface-syntax" ".uform") text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        views (native-document-views path text)
        truthy (zipmap (map first native-reader-rules) (repeat true))
        forbidden (fn [& _] (throw (AssertionError. "policy or identity after native refusal")))]
    (doseq [[field id] native-reader-rules]
      (let [failure
            (with-redefs-fn {#'bootstrap/c2-reader-capability-proof (constantly (assoc truthy field false))
                            #'pure-text/options? forbidden
                            #'bootstrap/reader-resource-options? forbidden
                            #'bootstrap/c2-reader-artifact-id forbidden}
              #(rejection (fn [] (project-native-document path text context views (native-document-operations)))))]
        (is (= id (:id (ex-data failure))))
        (is (= [field] (:missing-fields (ex-data failure))))))))

(deftest public-four-argument-precomputed-route-refuses-a-forged-native-proof
  (let [path (fixture "accepted" "surface-syntax" ".uform") text (slurp path)
        context (bootstrap/reader-project-context-for-source path)
        views (native-document-views path text)
        artifact (:artifact (project-native-document path text context views (native-document-operations)))
        forged (assoc-in artifact [:capability-based-proof :status] :complete)
        forged (assoc forged :artifact-id (bootstrap/c2-reader-artifact-id forged))
        forbidden (fn [& _] (throw (AssertionError. "construction after public precomputed guard")))
        failure
        (with-redefs [bootstrap/c2-reader-products forbidden
                      bootstrap/sh03-reader-resolved-result! forbidden
                      bootstrap/sh03-reader-adapt-products! forbidden
                      reader/native-document-projection forbidden]
          (rejection #(bootstrap/compiler-c2-reader-source-artifact path text context forged)))]
    ;; One public four-argument refusal only; no candidate token or other arity.
    (is (= "C2-HASH" (:id (ex-data failure))))
    (is (= [:internal-sh03-precomputed-product-authority] (:missing-fields (ex-data failure))))
    (is (= path (get-in (ex-data failure) [:source-span :source])))))
