(ns uniform.compiler.checked-targets
  "Opt-in development publication for one checked selector and its explicit
   target projections. No caller-supplied producer, evidence, MIR or image."
  (:require [clojure.java.io :as io]
            [uniform.backend.js :as js]
            [uniform.backend.js-checked-mir :as backend]
            [uniform.bootstrap :as bootstrap]
            [uniform.cli.compile-request :as request]
            [uniform.compiler.application :as app]
            [uniform.compiler.silicon-target :as silicon]
            [uniform.compiler.uc01 :as uc01]
            [uniform.reader.conditionals :as reader])
  (:import [java.nio.file Files Path LinkOption OpenOption StandardOpenOption
            StandardCopyOption CopyOption]
           [java.nio.file.attribute FileAttribute]
           [java.util Arrays]))

(defn supported-targets []
  (cond-> [:js-ts] (silicon/available?) (conj :silicon-i64)))

(defn help-text []
  (str "Checked Core development targets (unsigned, fresh directory only)\n"
       "  uniform compile <file.uform> --target js|js-ts --lowering checked-core -o <directory>\n"
       (when (some #{:silicon-i64} (supported-targets))
         (str "  uniform compile <file.uform> [--target js] --target silicon-i64\n"
              "    --calendar scheduled|fixed -o <directory>\n"))))

(def ^:private no-links (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
(def ^:private attrs (make-array FileAttribute 0))
(def ^:private create (into-array OpenOption [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE]))

(defn- require! [condition id fact]
  (when-not condition
    (throw (ex-info "Checked target construction refused" {:id id :missing-fact fact}))))

(defn- destination! [output]
  (require! (and (request/output-path-allowed? output)
                 (bootstrap/c-backend-output-path-allowed? output))
            "C14-INPUT" :output-path-containment)
  (let [root (.toPath (.getCanonicalFile (io/file ".")))
        path (.normalize (.resolve root ^String output))
        parent (.getParent path)]
    (require! (and (.startsWith path root) (not= root path)
                   (= path (.toPath (.getCanonicalFile (.toFile path))))
                   (or (= root parent) (.startsWith path (.resolve root "target")))
                   (Files/notExists path no-links))
              "C14-INPUT" :fresh-output-directory)
    path))

(defn- stage! [^Path dir filename ^bytes raw]
  (Files/write (.resolve dir ^String filename) raw create))

(defn- read-exact! [^Path path expected length]
  (require! (and (Files/isRegularFile path no-links)
                 (integer? length) (<= 0 length (dec Integer/MAX_VALUE))
                 (= length (Files/size path)))
            "U08-BYTES" :regular-staged-file)
  (with-open [in (Files/newInputStream path (into-array OpenOption [LinkOption/NOFOLLOW_LINKS]))]
    (let [raw (.readNBytes in (inc length))]
      (require! (and (= length (alength raw)) (= expected (uc01/sha256 raw)))
                "U08-BYTES" :exact-staged-file)
      raw)))

(defn- file-record [^bytes raw]
  {"digest" (uc01/sha256 raw) "length" (str (alength raw))})

(defn- publish! [^Path path output artifacts recheck!]
  (let [parent (Files/createDirectories (.getParent path) attrs)
        _ (require! (= path (destination! output)) "C14-INPUT" :stable-output-directory)
        stage (Files/createTempDirectory parent ".uniform-checked-" attrs)]
    (try
      (doseq [[file raw] artifacts]
        (stage! stage file raw))
      (recheck!)
      (doseq [[file raw] artifacts]
        (let [staged (read-exact! (.resolve stage ^String file) (uc01/sha256 raw) (alength ^bytes raw))]
          (require! (Arrays/equals ^bytes raw ^bytes staged) "U08-BYTES" :staged-byte-equality)))
      (with-open [items (Files/list stage)]
        (require! (= (count artifacts) (.count items)) "U08-BYTES" :closed-artifact-directory))
      (require! (= path (destination! output)) "C14-INPUT" :stable-output-directory)
      (Files/move stage path (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE]))
      (finally (js/delete-tree! stage)))))

(defn- base-row [packet plan n]
  (let [request (get-in packet ["requests" n])
        joined (get-in plan ["requests" n])
        id (uc01/identity "request" request)
        evidence-id (uc01/identity "request" joined)]
    (require! (and (= (get request "target") (get joined "target"))
                   (= evidence-id (get-in plan ["requestIds" n])))
              "U08-REQUEST" :target-request-pair)
    {"target" (get request "target") "entry" (get request "entry")
     "profile" (get request "profile") "packageRequestId" id
     "evidenceRequestId" evidence-id "authority" "none"}))

(defn- js-product [job packet plan ^Path scratch]
  (let [out (str (.resolve scratch "js"))
        module (app/checked-core-to-js-module!
                job {:output-path out :target :js-ts :runtime :node20
                     :language :es2022 :module-format :esm})
        m (:manifest module)
        commitments (:commitments m)
        receipt (:receipt commitments)
        base (base-row packet plan 0)
        expected (js/output-paths out)
        inventory (:artifact-inventory module)
        files (into {} (for [[kind path] expected]
                         (let [record (get inventory kind)
                               filename (.getName (io/file path))]
                           (require! (= filename (:file record)) "U06-OUTPUT" :known-output-name)
                           [filename (read-exact! (.toPath (io/file path)) (:sha256 record)
                                                  (:byte-count record))])))]
    (require! (and (= (set (keys expected)) (set (keys inventory)))
                   (= ["js-ts" "js.checked.0"] (mapv base ["target" "profile"])
                      (mapv receipt ["target" "profile"]))
                   (= (get base "packageRequestId") (get receipt "packageRequestId"))
                   (= (get base "evidenceRequestId") (get receipt "evidenceRequestId"))
                   (= (get-in packet ["integrity" "coreId"]) (get receipt "coreId"))
                   (= (get-in plan ["integrity" "evidenceId"]) (get receipt "evidenceId"))
                   (= (:receipt-id commitments) (uc01/identity "uniform.checked-core.js-c11-receipt" receipt))
                   (= :none (:authority m)) (= :core (:profile m))
                   (= {:c14 :passed :b1 :passed :b6 :passed}
                      (update-vals (:target-verification m) :status)))
              "U06-RECEIPT" :verified-js-request)
    {:files files :module module
     :row (assoc base "manifestId" (:artifact-id m) "receiptId" (:receipt-id commitments)
                 "profileDigest" "sha256:f89aa73c66c88946fbea711e9f061493eb3ffba43661257575d1a19d58d1345d"
                 "adapter" (:adapter m) "moduleDigest" (get-in inventory [:javascript :sha256])
                 "manifestDigest" (get-in inventory [:manifest :sha256])
                 "sourceMapDigest" (get-in inventory [:source-map :sha256]))}))

(defn- silicon-product [host job packet plan ^Path scratch package-bytes]
  (let [base (base-row packet plan 1)
        forwarded (app/forward-checked-core-silicon job)]
    (require! (and (Arrays/equals ^bytes package-bytes ^bytes (:bytes forwarded))
                   (= (get base "packageRequestId") (:package-request-id forwarded))
                   (= (get base "evidenceRequestId") (:evidence-request-id forwarded)))
              "U08-REQUEST" :independent-silicon-request)
    (let [{:keys [bytes rom manifest]} (silicon/build! host packet forwarded scratch)]
      {:files {"silicon.uc01" bytes "program.rom" rom}
       :row (assoc base "calendar" (:calendar host)
                   "registrationDigest" (uc01/sha256 (uc01/canonical-bytes (:registration host)))
                   "configuration" {"digest" (get manifest "configurationIdentity")}
                   "assemblyDigest" (get manifest "comparisonDigest")
                   "imageDigest" (get manifest "imageRawDigest")
                   "manifestDigest" (uc01/sha256 (uc01/canonical-bytes manifest))
                   "staticProductDigest" (uc01/sha256 bytes))})))

(defn- build! [path {:keys [source-path targets calendar output-path]} ^Path scratch]
  (let [host (when calendar (silicon/register! calendar))
        job (:job (app/prepare-checked-core-targets source-path))
        {:keys [package package-bytes package-id source-bytes join-bytes join-id plan plan-id plan-bytes]}
        (app/checked-core-artifacts job)
        shared {"checked-core.uc01" package-bytes "source.uform" source-bytes
                "evidence.uc01" join-bytes "requests.uc01" plan-bytes}
        _ (doseq [file ["source.uform" "checked-core.uc01"]] (stage! scratch file (get shared file)))
        js (when (some #{:js-ts} targets) (js-product job package plan scratch))
        h (when host (silicon-product host job package plan scratch package-bytes))
        files (merge shared (:files js) (:files h))
        rows (vec (keep :row [js h]))
        result {"kind" "uniform.compiler.checked-targets/0.1.0" "authority" "none"
                "admitted" false "installed" false "deployment" false
                "packageDigest" package-id "integrity" (get package "integrity")
                "evidenceJoinId" join-id "planId" plan-id "planIntegrity" (get plan "integrity")
                "files" (update-vals files file-record) "targets" rows}
        id (uc01/identity "uniform.checked-targets" result)
        all (assoc files "targets.uc01" (uc01/canonical-bytes {"resultId" id "result" result}))]
    (require! (= (mapv name targets) (mapv #(get % "target") rows)) "U08-REQUEST" :exact-targets)
    (publish! path output-path all
              (fn []
                (when host
                  (require! (= host (silicon/register! calendar)) "U08-SILICON" :stable-registration))
                (if js
                  (backend/recheck-checked-module! job (:module js))
                  (app/recheck-checked-core-inputs! job))))
    {:status :emitted :authority :none :targets targets :calendar calendar
     :output-path output-path :result-id id :package-id package-id
     :core-id (get-in package ["integrity" "coreId"])}))

(defn- compile-checked! [{:keys [source-path targets calendar output-path] :as options}]
  (try
    (require! (and (= #{:source-path :targets :calendar :output-path} (set (keys options)))
                   (string? source-path) (nil? (reader/destination-for source-path))
                   (vector? targets)
                   (if (= targets [:js-ts])
                     (nil? calendar)
                     (and (contains? #{[:silicon-i64] [:js-ts :silicon-i64]} targets)
                          (contains? #{"scheduled" "fixed"} calendar))))
              "U08-REQUEST" :explicit-targets)
    (let [path (destination! output-path)
          scratch (Files/createTempDirectory "uniform-targets-" attrs)]
      (try (build! path options scratch)
           (finally (js/delete-tree! scratch))))
    (catch Exception e
      (let [data (ex-data e)
            span (merge {:start {:line 1 :column 1 :byte 0 :column-unit :unicode-scalar}}
                        (:source-span data)
                        {:source (if (string? source-path) source-path "compile")})]
        (throw (ex-info "Checked target construction failed"
                        (merge {:id "U08-BUILD" :stage :target-selection :missing-fact :target-artifact}
                               (select-keys data [:id :stage :missing-fact :target :underlying-diagnostic
                                                  :expected-type :actual-type :reason])
                               {:source-span span :fallback-status :rejected}) e))))))

(defn compile-source!
  "One fresh source construction. Only requested, independently checked
   products survive a single final directory rename."
  [options]
  ;; Destructuring would already perform lookups on the caller's map.
  (bootstrap/p15-s23-c11-mir-require-trusted-carrier!
   "compile" :checked-target-options options :reject)
  (when-not (map? options)
    (throw (ex-info "Expected checked target options" {:id "U08-REQUEST" :missing-fact :options-map})))
  (compile-checked! options))
