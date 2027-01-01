(ns uniform.reader.runtime-js-test
  "Runtime-derived JS integration for current R2 selections and the R1 routes."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap]
            [uniform.cli.dispatch :as dispatch]
            [uniform.reader.conditionals :as reader])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private r2-source
  (str "(ns runtime.reader.js-r2 (:profile :hosted) (:target :js-ts) "
       "(:exports [main]) (:effects #{}) "
       "(:capabilities #{}) (:safety :safe))\n"
       "(defn main [] #?(:js-ts 7 :default (unavailable/operation)))\n"))

(def ^:private legacy-source
  (str "(ns runtime.reader.js-legacy (:profile :hosted) (:target :js-ts) "
       "(:exports [main]) (:effects #{}) "
       "(:capabilities #{}) (:safety :safe))\n"
       "(defn main [] 7)\n"))

(defn- with-source [text f]
  (let [path (Files/createTempFile
              "uniform-runtime-js-reader-" ".uform"
              (make-array FileAttribute 0))]
    (try
      (Files/write path (.getBytes ^String text StandardCharsets/UTF_8)
                   (make-array java.nio.file.OpenOption 0))
      (f (.getCanonicalPath (.toFile path)))
      (finally (Files/deleteIfExists path)))))

(defn- compile-js [path text options]
  (reader/with-destination
    (reader/local-destination :js-ts)
    #(bootstrap/js-ts-backend-source-artifact
      path text (merge {:target :js-ts} options))))

(defn- rejected [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo error (ex-data error))))

(defn- compile-locked-js! []
  ;; Observe the real CLI result before it is printed. Everything from
  ;; destination admission through the Node differential runs unmodified.
  (let [attrs (make-array FileAttribute 0)
        target (Files/createDirectories (.toPath (io/file "target")) attrs)
        root (Files/createTempDirectory target "r2-runtime-js-" attrs)
        out-dir (.resolve root "selected")
        source "examples/reader-conditionals/runtime-js.uform"
        destination "examples/reader-conditionals/node.edn"
        args ["compile" source "--target" "js" "--lowering" "runtime-derived"
              "--destination" destination "-o" (str out-dir)]
        compiled (atom nil)
        resolve-op (fn [sym]
                     (let [operation (ns-resolve 'uniform.bootstrap sym)]
                       (if (= 'p18-t04-compile-js-ts-target-file! sym)
                         (fn [& call] (reset! compiled (apply operation call)))
                         operation)))]
    (try
      (let [output (with-out-str
                     (when-not (dispatch/dispatch! resolve-op args)
                       (throw (ex-info "Expected a CLI runtime-derived JS build" {}))))
            artifact @compiled
            paths (get-in artifact [:provenance :actual-paths :outputs])
            program (:javascript paths)
            execution (shell/sh "node" program)]
        (is (seq output))
        (is (= (into ["uniform"] args) (get-in artifact [:command-boundary :compile-command])))
        (is (= ["node" program] (get-in artifact [:command-boundary :run-command])))
        (let [matrix (edn/read-string (slurp destination :encoding "UTF-8"))
              portable (:portable-api artifact)]
          (is (= (first matrix) (get-in artifact [:reader-selection :descriptor])))
          (is (= :passed (:status portable)))
          (is (= matrix (mapv :descriptor (:configurations portable))))
          (is (= portable (get-in artifact [:manifest :portable-api])
                 (get-in artifact [:provenance :portable-api])
                 (get-in artifact [:closed-plan-runtime-target-record :portable-api]))))
        (is (= 6 (count paths)))
        (is (every? #(.isFile (io/file %)) (vals paths)))
        (is (= (:javascript-source artifact) (slurp program :encoding "UTF-8")))
        (is (= 0 (:exit execution)) (:err execution))
        (is (= "" (:out execution)))
        artifact)
      (finally (bootstrap/js-ts-backend-delete-tree! root)))))

(defn- rehash-manifest [manifest]
  (let [semantic (-> manifest
                     (dissoc :manifest-hash)
                     (update :closed-plan-runtime
                             bootstrap/p15-s23-closed-runtime-target-semantic-record)
                     bootstrap/c-backend-canonical-value)]
    (assoc manifest :manifest-hash (str "sha256:" (bootstrap/sha256-hex (pr-str semantic))))))

(defn- stdout-manifest [manifest capabilities]
  (-> manifest
      (assoc :capabilities capabilities
             :effects {:declared #{:io/write} :inferred #{:io/write} :capabilities capabilities}
             :host-globals [{:module "node:process" :symbol :stdout :effect :io/write
                             :capability :io/stdout :representation :uint8array-bytes}])
      (assoc-in [:module :side-effects] true)
      rehash-manifest))

(deftest runtime-derived-js-binds-an-authenticated-current-r2-selection
  (let [packet-owner-var (ns-resolve 'uniform.bootstrap
                                     'stage2-runtime-derived-packet)
        packet-owner (var-get packet-owner-var)
        validate-var #'bootstrap/js-ts-backend-validate-current-runtime-development-manifest!
        validate (var-get validate-var)
        observed-packet (atom nil)
        effect-checks (atom [])
        artifact
        (with-redefs-fn
          {packet-owner-var
           (fn [& arguments]
             (let [packet (apply packet-owner arguments)]
               (reset! observed-packet packet)
               packet))
           validate-var
           (fn [path manifest context reference]
             (let [result (validate path manifest context reference)]
               ;; Keep the source and runtime record fixed while changing
               ;; both the rehashed manifest and its reported effects.
               (doseq [capabilities [#{} #{:io/stdout}]]
                 (let [changed (stdout-manifest manifest capabilities)
                       altered (merge context (select-keys changed [:effects :capabilities]))
                       failure (rejected #(validate path changed altered reference))]
                   (swap! effect-checks conj [(:id failure) (:missing-fact failure)])))
               result))}
          compile-locked-js!)
        packet @observed-packet
        plan (:plan packet)
        entrypoint (:entrypoint plan)
        entrypoint-instructions
        (get-in plan [:functions entrypoint :instructions])
        manifest (:manifest artifact)
        selection (:reader-selection manifest)
        provenance (:provenance artifact)
        runtime (:closed-plan-runtime-target-record artifact)]
    (is (= :uniform/js-ts-backend-artifact (:kind artifact)))
    (is (= (repeat 2 ["B6-MANIFEST" :authenticated-current-runtime-js-manifest])
           @effect-checks))
    (is (= :uniform/current-source-runtime-development-packet
           (:kind packet)))
    (is (true? (:current-runtime-development? artifact)))
    (is (= :uniform/current-runtime-development-target-record
           (:artifact runtime)))
    (is (= :r2 (:reader-revision selection)))
    (is (= :js-ts (get-in selection [:descriptor :target])))
    (is (= "20.10" (get-in selection [:descriptor :platforms :node])))
    (is (= (:plan-id plan) (:input-plan-id artifact)))
    (is (= (:plan-id plan)
           (get-in artifact
                   [:current-runtime-development-comparison-record
                    :stage2-plan-id])))
    (is (= (:reader-selection artifact)
           (get-in packet [:reader-build :reader-selection])))
    (is (= :literal (:op (first entrypoint-instructions))))
    (is (= 7 (:value (first entrypoint-instructions))))
    (is (= "" (:compiled-execution-output artifact)))
    (is (not (str/includes? (:javascript-source artifact) "#?")))
    (is (not (str/includes? (:javascript-source artifact)
                            "unavailable/operation")))
    (is (= :passed (get-in manifest [:conformance :node-check])))
    (is (= :passed (get-in manifest [:conformance :stage2-differential])))
    (is (re-matches #"v20(?:\.[0-9]+){1,2}"
                    (get-in manifest [:target :runtime-version])))
    (is (false? (:stage2-compiler-driver-used? manifest)))
    (is (false? (contains? artifact :stage2-compiler-driver-record)))
    (is (= (:reader-selection manifest)
           (:reader-selection provenance)
           (get-in runtime [:reader-selection])))
    (is (= :uniform/current-runtime-development-comparison-record
           (get-in artifact
                   [:current-runtime-development-comparison-record :artifact])))
    (is (string? (get-in provenance [:reader-selection :identity])))))

(deftest r1-stdout-manifest-needs-authority-before-runtime-replay
  ;; Exercise only manifest shape and authority. There is no runtime record.
  ;; The authorized control must reach the real record check and still fail.
  (let [digest (str "sha256:" (apply str (repeat 64 "0")))
        compiler {:artifact-hash digest :semantic-hash digest
                  :source-content-hash digest :invoked? true :generic-bridge-residual? true
                  :plan-assembly-artifact-hash digest :plan-assembly-semantic-hash digest
                  :plan-assembly-source-content-hash digest :plan-assembly-invoked? true
                  :plan-assembly-generic-bridge-residual? true
                  :plan-assembly-function bootstrap/p15-s23-stage2-compiler-artifact-plan-assembly-function}
        packet {:stage2-compiler-artifact-record compiler
                :stage2-compiler-driver-rule {:driver-rule-hash digest}
                :stage2-runtime-rule {:runtime-rule-hash digest :runtime-artifact-hash digest}
                :target-eligibility {:status :accepted :source-declared-target :js-ts
                                     :requested-target :js-ts :selection :source-and-request-agree}}
        runtime-check #'bootstrap/p15-s23-closed-runtime-target-record-authentic?
        check-record (var-get runtime-check)
        project (ns-resolve 'uniform.bootstrap 'js-ts-backend-source-input-projection)
        ;; A shape-only negative fixture. Both variants lack runtime evidence.
        manifest {:artifact :uniform/js-ts-backend-manifest :schema-version 1
                  :backend :uniform.backend/js-ts :profile :hosted
                  :target {:runtime :node20 :runtime-version "v20.10.0"
                           :ecmascript :es2022 :module-format :esm}
                  :input (project packet digest digest)
                  :module {:package-boundary :standalone}
                  :emits [:javascript :typescript-declarations :source-map
                          :package-metadata :manifest :provenance]
                  :content-hashes {:javascript digest :typescript-declarations digest
                                   :source-map digest :package-metadata digest}
                  :numeric-representation {:mode :hosted-scalar-spelling
                                           :bytes :utf8 :lossy-number-lowering? false}
                  :nullish-policy :no-host-nullish-inputs
                  :exception-policy :no-host-exception-boundary-in-slice
                  :typescript-compiler {:available? false :required? false :reason :tsc-not-installed}
                  :conformance {:node-check :passed :stage2-differential :passed
                                :stdout-byte-exact? true :source-map :partial
                                :source-map-coverage :source-unit-only
                                :per-form-origin-preserved? false :b6-conforming? false}
                  :safety {:mode :safe :unsafe-islands [] :status :preserved}
                  :clojure-seed-boundary? true :self-hosted? false :release-grade? false
                  :closed-plan-runtime nil :diagnostics []}]
    (doseq [capabilities [#{} #{:io/stdout}]]
      (let [checked (atom 0)
            variant (stdout-manifest manifest capabilities)
            error (rejected #(with-redefs-fn
                               {runtime-check (fn [& args]
                                                (swap! checked inc)
                                                (apply check-record args))}
                               (fn []
                                 (bootstrap/js-ts-backend-validate-manifest!
                                  "manifest-control.uform" variant nil))))]
        (is (= "B6-MANIFEST" (:id error)) (pr-str error))
        (is (true? (:input-valid? error)))
        (is (true? (:manifest-hash-valid? error)))
        (is (= (count capabilities) @checked) (pr-str capabilities))))))

(deftest runtime-derived-js-keeps-r1-on-the-pinned-packet-request
  (with-source
    legacy-source
    (fn [path]
      (let [packet-var (ns-resolve 'uniform.bootstrap
                                   'stage2-runtime-derived-packet)
            packet-call (atom nil)
            sentinel {:test-intercept :pinned-packet-owner-called}
            intercepted
            (fn [& arguments]
              (reset! packet-call arguments)
              (throw (ex-info "intercepted legacy packet owner" sentinel)))
            error
            (rejected
             #(with-redefs-fn
                {packet-var intercepted}
                (fn [] (compile-js path legacy-source {}))))
            arguments @packet-call
            options (nth arguments 3 nil)]
        (is (= sentinel error) (pr-str error))
        (is (= path (first arguments)))
        (is (= legacy-source (second arguments)))
        (is (= :js-ts (nth arguments 2 nil)))
        (is (fn? (:validate-plan! options)))
        (is (not (contains? options :current-runtime-development?)))))))

(deftest node-target-validates-long-versions-without-recursing-per-component
  (let [host {:target :js-ts}
        version (str "20" (apply str (repeat 8192 ".1")))
        valid? #(reader/node20-destination? (assoc-in host [:platforms :node] %))]
    (is (valid? "20"))
    (is (valid? "20.10"))
    (is (valid? version))
    (is (not (valid? (str version "."))))
    (is (not (valid? "20..1")))
    (is (not (valid? nil)))
    (is (not (reader/node20-destination? {:target :jvm :platforms {:node "20"}})))))

(deftest runtime-derived-js-rejects-r2-destination-outside-node-20
  (with-source
    r2-source
    (fn [path]
      (let [destination (assoc-in (reader/local-destination :js-ts)
                                  [:platforms :node] "21")
            error
            (rejected
             #(reader/with-destination
                destination
                (fn []
                  (bootstrap/js-ts-backend-source-artifact
                   path r2-source
                   {:target :js-ts :output-path (str path ".out") :emit? true}))))]
        (is (= "B6-TARGET" (:id error)) (pr-str error))
        (is (= :node20-reader-destination (:missing-fact error)))
        (is (not (.exists (java.io.File. (str path ".out")))))))))

(deftest runtime-derived-js-rejects-a-substituted-reader-receipt
  (with-source
    r2-source
    (fn [path]
      (let [original @#'bootstrap/stage2-runtime-derived-packet
            altered
            (fn [& arguments]
              (assoc-in (apply original arguments)
                        [:reader-build :reader-selection :descriptor
                         :platforms :node]
                        "21"))
            error
            (rejected
             #(with-redefs [bootstrap/stage2-runtime-derived-packet altered]
                (compile-js path r2-source {})))]
        (is (= "C14-INPUT" (:id error)) (pr-str error))
        (is (= :authenticated-current-reader-runtime-packet
               (:missing-fact error)))))))

(deftest ordinary-r1-current-reader-view-remains-unselected
  (with-source
    legacy-source
    (fn [path]
      (let [product
            (bootstrap/compiler-c2-reader-file-artifact-current path)]
        (is (nil? (:reader-selection product)))
        (is (seq (:form-tree product)))
        (is (string? (get-in product [:source-unit-record :bytes-hash])))))))

(deftest ordinary-r1-analyzer-requests-the-pinned-reader-owner
  (with-source
    legacy-source
    (fn [path]
      (let [owner-var (ns-resolve 'uniform.bootstrap
                                  'read-file-with-reader-owner!)
            calls (atom [])
            sentinel {:test-intercept :pinned-reader-owner-called}
            intercepted-owner
            (fn [source-path requested-reader-source-path]
              (swap! calls conj [source-path requested-reader-source-path])
              (throw (ex-info "intercepted R1 reader owner" sentinel)))
            error
            (with-redefs-fn
              {owner-var intercepted-owner}
              #(rejected (fn [] (bootstrap/check-file-artifact path))))]
        (is (= [[path nil]] @calls))
        (is (= sentinel error) (pr-str error))))))
