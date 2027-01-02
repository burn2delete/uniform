(ns uniform.compiler.checked-targets-test
  "Public checked-target dispatch, transport and transactional publication."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.backend.js :as js]
            [uniform.backend.js-checked-mir :as backend]
            [uniform.cli.compile-request :as compile-request]
            [uniform.cli.dispatch :as dispatch]
            [uniform.compiler.application :as application]
            [uniform.compiler.checked-core-export :as export]
            [uniform.compiler.checked-targets :as targets]
            [uniform.compiler.silicon-target :as silicon]
            [uniform.compiler.uc01 :as uc01])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private selector "examples/checked-core/choose.uform")

(defn- refusal [run]
  (try (run) nil
       (catch clojure.lang.ExceptionInfo e (ex-data e))))

(deftest checked-target-grammar-is-closed-and-separate
  (let [args (fn [& flags] (into ["compile" selector "-o" "target/result"] flags))
        parse (fn [& flags]
                (compile-request/checked-shape!
                 (apply args flags) #(throw (ex-info "invalid" %))))
        js (parse "--target" "js-ts" "--lowering" "checked-core")
        joint (parse "--target" "silicon-i64" "--calendar" "scheduled" "--target" "js")]
    (is (= [:js-ts] (:targets js)))
    (is (nil? (:calendar js)))
    (is (= [:js-ts :silicon-i64] (:targets joint)))
    (is (= "scheduled" (:calendar joint)))
    (is (= [:silicon-i64] (:targets (parse "--calendar" "fixed" "--target" "silicon-i64"))))
    (is (not (compile-request/checked-targets? (args "--target" "js"))))
    (is (not (compile-request/checked-targets? (args "--target" "silicon-i64"))))
    (is (not (compile-request/checked-targets? (args "--target" "c" "--lowering" "verified-mir"))))
    (doseq [flags [["--target" "js" "--target" "js-ts" "--lowering" "checked-core"]
                   ["--target" "silicon-i64" "--lowering" "checked-core"]
                   ["--target" "silicon-i64" "--calendar" "auto"]
                   ["--target" "silicon-i64" "--calendar" "scheduled" "--calendar" "fixed"]
                   ["--target" "js" "--target" "c" "--calendar" "scheduled"]
                   ["--target" "js" "--calendar" "fixed"]
                   ["--target" "silicon-i64" "--calendar" "fixed" "--lowering" "runtime-derived"]
                   ["--target" "silicon-i64" "--calendar" "fixed" "--target" "silicon-i64"]
                   ["--target" "jvm" "--lowering" "checked-core"]
                   ["--target" "js" "--lowering" "checked-core" "--destination" "other.edn"]
                   ["--target" "js" "--lowering" "checked-core" "--output" "target/other"]
                   ["--target" "js" "--lowering" "checked-core" "--"]
                   ["--target" "js" "--lowering" "checked-core" "extra"]]]
      (is (seq (:missing-fields (refusal #(apply parse flags)))) (str flags)))
    (with-redefs [silicon/available? (constantly false)]
      (is (= [:js-ts] (targets/supported-targets)))
      (is (not (str/includes? (targets/help-text) "silicon-i64"))))
    (with-redefs [silicon/available? (constantly true)]
      (is (str/includes? (targets/help-text) "silicon-i64")))))

(deftest checked-target-refusals-before-compilation
  (testing "The owner check is explicit, closed and independent of target selection."
    (with-redefs [backend/check-owner-source! (fn [_] (throw (AssertionError. "read before parsing")))]
      (doseq [tail [["--checked-js-owner"] [selector "--checked-js-owner" "--checked-js-owner"]
                    [selector "--checked-js-owner=yes"] [selector "--checked-js-owner" "--destination" "d"]
                    [selector "--target" "js" "--checked-js-owner"]]]
        (is (= :checked-js-owner-path
               (:missing-fact (refusal #(dispatch/dispatch! (constantly nil) (into ["check"] tail)))))))))
  (let [path (str "target/checked-refusal-" (java.util.UUID/randomUUID))
        options {:source-path selector :targets [:js-ts :silicon-i64]
                 :calendar "scheduled" :output-path path}]
    (is (= "U08-REQUEST" (:id (refusal #(targets/compile-source! [:source-path selector])))))
    (let [counted (atom 0)
          using-comparator (into (sorted-map-by (fn [a b] (swap! counted inc) (compare a b))) options)]
      (reset! counted 0)
      (is (= "C11-MODULE" (:id (refusal #(targets/compile-source! using-comparator)))))
      (is (zero? @counted)))
    (with-redefs [application/prepare-checked-core-targets
                  (fn [_] (throw (AssertionError. "invalid request reached source construction")))
                  silicon/register!
                  (fn [_] (throw (ex-info "driver absent" {:id "U08-SILICON"
                                                            :missing-fact :registered-silicon-i64})))]
      (doseq [[k value] [[:calendar nil] [:calendar "scheduled-or-fixed"] [:targets [:jvm]]
                         [:targets [:silicon-i64 :js-ts]] [:targets [:js-ts :js-ts]]
                         [:targets [:js-ts]] [:targets []] [:receipt {:status :passed}]
                         [:authority :installed]]]
        (is (= "U08-REQUEST" (:id (refusal #(targets/compile-source! (assoc options k value)))))))
      (is (= "C14-INPUT" (:id (refusal #(targets/compile-source!
                                           (assoc options :output-path "target/../outside"))))))
      (let [failure (refusal #(targets/compile-source! options))]
        (is (= "U08-SILICON" (:id failure)))
        (is (= selector (get-in failure [:source-span :source])))
        (is (= 1 (get-in failure [:source-span :start :line]))))
      (is (not (.exists (java.io.File. path)))))))

(deftest target-artifact-uc01-carriers
  (let [value {"b" [nil false true {} [] "000" "-9223372036854775808" "9007199254740993"]
               "a" {"k" "a\u0000\t\n\"\\\ud83c\udf09"}}
        raw (uc01/canonical-bytes value)]
    (is (= value (uc01/decode-canonical raw)))
    (is (java.util.Arrays/equals ^bytes raw ^bytes (uc01/canonical-bytes (uc01/decode-canonical raw))))
    (doseq [seed [{} [] nil false {"\ue000" "BMP" "\ud800\udc00" "supplementary"}]
            n [47 48 49 128]]
      (let [nested (nth (iterate vector seed) n)]
        (is (= nested (uc01/decode-canonical (uc01/canonical-bytes nested))))))
    (let [depth 12000
          open (apply str (repeat depth "[{\"k\":"))
          close (apply str (repeat depth "}]"))
          result (uc01/decode-canonical (uc01/utf8-bytes (str open "false" close)))]
      (is (false? (nth (iterate #(get-in % [0 "k"]) result) depth)))
      (is (some? (refusal #(uc01/decode-canonical (uc01/utf8-bytes (str open "null")))))))
    (doseq [text ["" " " "{} " "{}{}" "0" "-1" "1e2" "nil" "[true,]" "[,]" "[null"
                  "[false,null,1]" "{\"z\":true,\"b\":false}" "{\"a\":null,\"a\":false}"
                  "{\"a\": true}" "{foo:true}" "\"\\n\"" "\"\\u0061\"" "\"\\ud800\""
                  "{\"a\":true,}" "{\"\":false,\"\":null}" "[{}{}]" "[null}" "\"x\ny\""
                  "{\"\\u001A\":false}" "{\"a\":1}" "\"\\u007f\"" "\"\\u0020\""
                  "{\"\ud800\udc00\":false,\"\ue000\":null}"]]
      (is (some? (refusal #(uc01/decode-canonical (uc01/utf8-bytes text)))) text))
    (is (some? (refusal #(uc01/decode-canonical (byte-array [(unchecked-byte 0xff)])))))))

(deftest checked-target-publication-is-atomic-on-late-refusal
  (let [path (str "target/checked-late-" (java.util.UUID/randomUUID))
        directory (.toPath (java.io.File. path))
        output (str path "/one")
        options {:source-path selector :targets [:js-ts] :calendar nil :output-path output}
        original backend/recheck-checked-module!
        entered (atom 0)]
    (try
      (with-redefs [silicon/register! (fn [_] (throw (AssertionError. "JS relied on Silicon")))
                    backend/recheck-checked-module!
                    (fn [job module]
                      (swap! entered inc)
                      (is (not (.exists (java.io.File. output))))
                      (original job module)
                      (throw (ex-info "Test refusal after staging" {:id "late-refusal"})))]
        (is (= "late-refusal" (:id (refusal #(targets/compile-source! options)))))
        (is (= 1 @entered))
        (is (empty? (seq (.listFiles (.toFile directory))))))
      (finally (js/delete-tree! directory)))))

;; A public transport fixture. Only the declared port layout is a target
;; constant. These synthetic identities and zero words test the compiler's
;; checks without reproducing a board, assembler or private test product.
(def ^:private selector-ports
  {"id" "silicon.inet-i64-uma64.port-adapter.0"
   "argumentOrder" (mapv (fn [n type offset width]
                           {"bindingId" (str "b" n) "position" n "selectorOffset" offset
                            "selectorWidth" width "slot" n "type" type})
                         ["0" "1" "2"] ["Bool" "I64" "I64"] ["2" "3" "3"] ["1" "0" "0"])
   "rawBankOrder" "one-word-per-argument-in-declaration-order"
   "rawWordEncoding" {"Bool" {"false" "1" "true" "2"}
                      "I64" {"formula" "18446744073709551616+n" "wordWidth" "128"
                             "minimum" "-9223372036854775808" "maximum" "9223372036854775807"}}
   "selectorLayout" {"argumentKinds" ["Bool"] "prefix" [false true] "suffix" [true]}})

(defn- image-fixture [packet calendar]
  (let [digest #(uc01/sha256 (uc01/canonical-bytes %))
        conf {"profile" "silicon.inet-i64-uma64.0" "machine" "uniform-silicon-inet-i64-uma64-128b-v0"
              "calendar" calendar "descriptor" (digest "descriptor")}
        registration (assoc conf "configurationDigest" (digest conf)
                            "interchangeLock" (digest "lock") "registry" (digest "registry"))
        hash (uc01/sha256 (byte-array (* 16 63)))]
    {"kind" "uniform.selector.static-image/0.1.0" "registration" registration
     "authority" "none" "admitted" false "installed" false "installable" false
     "romHex" (apply str (repeat (* 32 63) "0"))
     "manifest"
     (merge (packet "integrity")
            {"kind" "uniform.selector.install-subject/0.1.0" "authority" "none" "deployment" false
             "entry" "e0" "target" "silicon-i64" "schema" "0.1.0" "edition" "uniform.foundation.0"
             "coreFeatures" (get-in packet ["core" "requiredFeatures"]) "requiredFeatures" []
             "packageDigest" (digest packet) "sourceDigest" (get-in packet ["provenance" "sources" 0 "digest"])
             "requestId" (uc01/identity "request" (get-in packet ["requests" 1]))
             "fragment" "scalar-select.0" "registry" "0.2.0" "registryId" export/registry-digest
             "registryDigest" (registration "registry") "interchangeLock" (registration "interchangeLock")
             "configurationIdentity" (digest conf) "configuration" conf "portLayout" selector-ports
             "requirements" {"romWords" "63" "depth" "2" "stackWords" "16" "coldCallHeapWords" "12"}
             "format" "uniform-h-rom-le128/0.1" "imageLength" "63" "imageRawDigest" hash
             "segments" [{"kind" "rom" "base" "0" "length" "63" "wordBits" "128" "digest" hash}]})}))

(defn- with-image-transport [packet mutate replay run]
  (let [calendars ["scheduled" "fixed"]
        images (zipmap calendars (map #(image-fixture packet %) calendars))
        host (fn [cal] {:calendar cal :registration (get-in images [cal "registration"])})
        pins (into {} (for [cal calendars]
                        [cal (uc01/sha256 (uc01/canonical-bytes (:registration (host cal))))]))
        read-file #(Files/readAllBytes (.toPath (java.io.File. ^String %)))
        events (atom [])
        invoke (fn [{:keys [calendar]} op [pkg src claim]]
                 (swap! events conj op)
                 (is (= packet (uc01/decode-canonical (read-file pkg))))
                 (is (= (get-in packet ["provenance" "sources" 0 "digest"]) (uc01/sha256 (read-file src))))
                 (let [image (mutate (images calendar))]
                   (case op
                     "--build" (uc01/canonical-bytes image)
                     "--verify" (do (is (= image (uc01/decode-canonical (read-file claim))))
                                    (uc01/canonical-bytes (replay image))))))]
    (with-redefs-fn {#'silicon/register! host
                     (ns-resolve 'uniform.compiler.silicon-target 'registrations) pins
                     (ns-resolve 'uniform.compiler.silicon-target 'run-driver!) invoke}
      #(run events))))

(deftest silicon-images-require-the-selected-request-calendar-and-fresh-replay
  (let [job (:job (application/prepare-checked-core-targets selector))
        {:keys [package package-bytes source-bytes]} (application/checked-core-artifacts job)
        forwarded (application/forward-checked-core-silicon job)
        substitute (uc01/identity "request" (get-in package ["requests" 0]))
        scratch #(Files/createTempDirectory "selector-wire-" (make-array FileAttribute 0))
        mismatch #(assoc % "installed" true)
        exercise
        (fn [calendar mutate replay expected]
          (let [dir (scratch)]
            (try
              (doseq [[file raw] [["checked-core.uc01" package-bytes] ["source.uform" source-bytes]]]
                (Files/write (.resolve dir ^String file) ^bytes raw (make-array java.nio.file.OpenOption 0)))
              (with-image-transport package mutate replay
                (fn [events]
                  (let [build #(silicon/build! (silicon/register! calendar) package forwarded dir)]
                    (if expected
                      (let [failure (refusal build)]
                        (is (= ["U08-SILICON" expected] ((juxt :id :missing-fact) failure))))
                      (let [product (build)]
                        (is (= (* 63 16) (alength ^bytes (:rom product))))
                        (is (= (image-fixture package calendar) (uc01/decode-canonical (:bytes product))))))
                    (is (= (if (or (nil? expected) (= :independent-image-replay expected))
                             ["--build" "--verify"] ["--build"]) @events)))))
              (finally (js/delete-tree! dir)))))]
    (doseq [cal ["scheduled" "fixed"]]
      (testing cal
        (exercise cal identity identity nil)
        (doseq [[path value reason]
                [[["manifest" "requestId"] substitute :source-core-and-silicon-request]
                 [["manifest" "configurationIdentity"] substitute :single-context-calendar-and-abi]
                 [["manifest" "configuration" "calendar"] (if (= cal "fixed") "scheduled" "fixed")
                  :single-context-calendar-and-abi]
                 [["manifest" "portLayout" "argumentOrder" 1 "slot"] "2" :single-context-calendar-and-abi]
                 [["manifest" "imageLength"] "262145" :resource-bounds]
                 [["manifest" "requirements" "stackWords"] "8" :image-segment-and-resources]
                 [["manifest" "segments" 0 "length"] "62" :image-segment-and-resources]
                 [["manifest" "imageRawDigest"] substitute :image-segment-and-resources]
                 [["romHex"] "00" :le128-rom]
                 [["romHex"] (apply str (repeat (* 32 63) "1")) :image-segment-and-resources]]]
          (testing (pr-str path)
            (exercise cal #(assoc-in % path value) identity reason)))
        (exercise cal identity mismatch :independent-image-replay)))
    ;; Cross the actual joint driver boundary after JS has been staged.
    ;; No directory or sibling product may become visible on disagreement.
    (let [path (str "target/checked-replay-" (java.util.UUID/randomUUID))
          directory (.toPath (java.io.File. path))]
      (try
        (with-image-transport package identity mismatch
          (fn [events]
            (let [failure (refusal #(targets/compile-source!
                                     {:source-path selector :targets [:js-ts :silicon-i64]
                                      :calendar "fixed" :output-path (str path "/joint")}))]
              (is (= ["U08-SILICON" :independent-image-replay]
                     ((juxt :id :missing-fact) failure)))
              (is (= ["--build" "--verify"] @events))
              (is (empty? (seq (.listFiles (.toFile directory))))))))
        (finally (js/delete-tree! directory))))))
