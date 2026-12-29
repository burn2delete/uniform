(ns uniform.reader.selectors
  "Stage2 bridge to the Uniform-owned reader conditional and projection modules."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [uniform.bootstrap :as bootstrap]
            [uniform.c2-pass-cache :as source-cache])
  (:import [java.nio ByteBuffer]
           [java.nio.charset CodingErrorAction StandardCharsets]))

(def ^:private selector-owner
  {:key :selectors
   :path "language/compiler/src/uniform/compiler/reader_conditionals.uform"
   :module 'uniform.compiler.reader-conditionals
   :functions {'rc-registry-validate 1
               'rc-version-normalize 2
               'rc-version-compare 3
               'rc-selector-compile 2
               'rc-descriptor-validate 3
               'rc-validate-branches 3
               'rc-select-branches 3}})

(def ^:private projection-owner
  {:key :projection
   :path "language/compiler/src/uniform/compiler/reader_projection.uform"
   :module 'uniform.compiler.reader-projection
   :functions {'rc-authority 3
               'rc-project 3
               'rc-compare-apis 1}})

(def ^:private registry-relative-path
  "contracts/reader-platforms.edn")

(def ^:private owner-plan-cache (atom {}))

(defn- project-root
  []
  (let [c11-source (bootstrap/p15-s23-c11-mir-resolve-source-path)]
    (bootstrap/reader-project-root-path c11-source)))

(defn- project-path
  [relative]
  (.getCanonicalPath (io/file (project-root) relative)))

(defn- source-snapshot
  [relative]
  (source-cache/source-snapshot! (project-path relative)))

(defn- snapshot-text
  [snapshot]
  (let [decoder
        (doto (.newDecoder StandardCharsets/UTF_8)
          (.onMalformedInput CodingErrorAction/REPORT)
          (.onUnmappableCharacter CodingErrorAction/REPORT))]
    (.toString (.decode decoder (ByteBuffer/wrap (:bytes snapshot))))))

(defn- owner-plan!
  [owner]
  (let [snapshot (source-snapshot (:path owner))
        source-path (:canonical-path snapshot)
        source-hash (:bytes-hash snapshot)]
    (locking owner-plan-cache
      (let [cached (get @owner-plan-cache (:key owner))]
        (if (= source-hash (:source-hash cached))
          cached
          (let [source-text (snapshot-text snapshot)
                emitter-rule
                (bootstrap/c-backend-stage2-plan-emitter-source-rule!
                 source-path :jvm)
                emitter (:emitter emitter-rule)
                plan
                (bootstrap/p15-s23-stage2-compiler-artifact-plan
                 emitter source-path source-text)
                source-after (source-snapshot (:path owner))
                functions (:functions plan)
                expected-module (:module owner)]
            (when-not (= source-hash (:bytes-hash source-after))
              (throw
               (ex-info
                "Uniform selector owner changed while its Stage2 plan was built"
                {:id "RC-DESCRIPTOR" :owner (:key owner)
                 :expected-source-hash source-hash
                 :observed-source-hash (:bytes-hash source-after)})))
            (when-not (= expected-module (get-in plan [:module :module]))
              (throw
               (ex-info
                "Uniform reader conditional owner module identity is invalid"
                {:id "RC-DESCRIPTOR" :owner (:key owner)
                 :expected-module expected-module
                 :observed-module (get-in plan [:module :module])})))
            (let [result {:owner owner :source-hash source-hash
                          :source-path source-path :plan plan
                          :emitter-rule emitter-rule}]
              (swap! owner-plan-cache assoc (:key owner) result)
              result)))))))

(defn- invoke-owner!
  "Invoke one exported function in a current Uniform Stage2 module plan."
  [owner function args]
  (let [arity (get (:functions owner) function)]
    (when-not (integer? arity)
      (throw (ex-info "Uniform owner function is not in the bridge contract"
                      {:id "RC-SELECTOR" :owner (:key owner)
                       :function function})))
    (when-not (and (vector? args) (= arity (count args)))
      (throw (ex-info "Uniform owner function argument count is invalid"
                      {:id "RC-SELECTOR" :owner (:key owner)
                       :function function :expected-arity arity
                       :actual-arity (if (vector? args) (count args) nil)})))
    (let [{:keys [plan]} (owner-plan! owner)
          module (:module plan)
          function-plan (get-in plan [:functions function])
          observed-arity (:arity function-plan)
          _ (when-not (and (= (:module owner) (:module module))
                           (= :meta (:profile module))
                           (= :jvm (:target module))
                           (= #{} (:effects module))
                           (= #{} (:capabilities module))
                           (= :safe (:safety module))
                           (map? function-plan)
                           (= arity observed-arity))
              (throw
               (ex-info
                "Uniform reader owner plan does not match its bridge contract"
                {:id "RC-DESCRIPTOR" :owner (:key owner)
                 :function function :expected-arity arity
                 :observed-module (:module module)
                 :observed-profile (:profile module)
                 :observed-target (:target module)
                 :observed-effects (:effects module)
                 :observed-capabilities (:capabilities module)
                 :observed-safety (:safety module)
                 :observed-arity observed-arity})))
          result
          (bootstrap/p15-s23-stage2-runtime-execute-function
           {:engine :uniform-reader-conditional-stage2
            :compiler-artifact-plan? true
            :owner (:module owner)}
           plan function args)]
      result)))

(defn invoke!
  "Call a Uniform reader conditional function through the Stage2 seed runtime."
  [function args]
  (invoke-owner! selector-owner function args))

(defn project!
  "Call a Uniform reader projection function through the Stage2 seed runtime."
  [function args]
  (invoke-owner! projection-owner function args))

(defn identities
  "Return exact byte identities for the registry and both loaded Uniform owners."
  []
  (let [registry-snapshot (source-snapshot registry-relative-path)
        selector-plan (owner-plan! selector-owner)
        projection-plan (owner-plan! projection-owner)]
    {:registry-id (:bytes-hash registry-snapshot)
     :selectors-id (:source-hash selector-plan)
     :projection-id (:source-hash projection-plan)}))

(defn registry
  "Read the checked-in platform registry and validate it with Uniform semantics."
  []
  (let [snapshot (source-snapshot registry-relative-path)
        value (edn/read-string (snapshot-text snapshot))
        validation (invoke! 'rc-registry-validate [value])]
    (when-not (= :accepted (:status validation))
      (throw
       (ex-info "Uniform platform registry validation failed"
                {:id (or (:id validation) "RC-DESCRIPTOR")
                 :source-path (:canonical-path snapshot)
                 :registry-id (:bytes-hash snapshot)
                 :validation validation})))
    value))
