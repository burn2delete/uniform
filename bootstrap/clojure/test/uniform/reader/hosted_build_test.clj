(ns uniform.reader.hosted-build-test
  (:require [clojure.edn :as edn]
            [clojure.string :as string]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as b]
            [uniform.bootstrap.collection-order :as order]
            [uniform.reader.conditionals :as rc]
            [uniform.source-input :as input]))

(def root "examples/reader-conditionals/")
(def jvm-path (str root "version.uform"))
(defn- destination [name]
  (edn/read-string (slurp (str root name ".edn"))))
(defn- jvm [version]
  (assoc-in (destination "jvm") [:platforms :jvm] version))

(defn- plan [source descriptor]
  (rc/with-build jvm-path [descriptor] :reproducible
    #(let [expanded (b/macro-source-artifact jvm-path source)
           module (assoc (:module expanded) :forms (:expanded-forms expanded))]
       (b/stage0-compiled-core-plan jvm-path source module))))

(defn- diagnostic [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo failure (:id (ex-data failure)))))

(deftest invocation-local-cache-binds-active-destination
  (let [source (slurp jvm-path)
        events (atom [])
        results
        (binding [order/*cache-event* #(swap! events conj %)]
          (input/with-context
            (fn []
              (b/with-stage0-plan-cache
                #(mapv (fn [v] (plan source (jvm v)))
                       ["21" "21.0" "22" "23" "21"])))))
        [cold warm exact same-arm again] results]
    (is (= [:miss :hit :miss :miss :hit] (mapv :status @events)))
    (is (identical? cold warm))
    (is (identical? warm again))
    (is (= ["modern\n" "modern\n" "exact\n" "modern\n" "modern\n"]
           (mapv b/execute-stage0-compiled-plan results)))
    (is (= (jvm "22") (get-in exact [:reader-selection :descriptor])))
    (is (= 3 (count (set (map :request-id results)))))
    (is (not= (:plan-id cold) (:plan-id same-arm)))
    (is (= (:functions cold) (:functions same-arm)))
    (is (not (string/includes? (pr-str (:functions cold)) "legacy")))))

(deftest hosted-c-cross-selection-stops-at-source
  (let [path (str root "hosted-c.uform")
        source (slurp path)
        c (destination "c")
        cross (assoc c :platforms {:c nil :linux nil :arm64 nil})
        build (fn [descriptor]
                (rc/with-build path [descriptor] :reproducible
                  #(b/c-backend-source-artifact path source {:target :c})))
        manual-source (str (subs source 0 (.indexOf source "#?")) "\"hosted-c\"))\n")
        manual (rc/with-build path [c] :reproducible
                 #(b/c-backend-source-artifact path manual-source {:target :c}))
        other (build cross)
        primary (build c)
        host (:platforms (rc/local-destination :jvm))
        unavailable (if (contains? host :linux) :macos :linux)
        incompatible (assoc-in c [:platforms unavailable] nil)]
    (is (= c (get-in primary [:manifest :reader-selection :descriptor])))
    (is (= (:c-source manual) (:c-source primary)))
    (is (nil? (get-in manual [:manifest :reader-selection])))
    (is (= cross (get-in other [:provenance :reader-selection :descriptor])))
    (is (not= (:artifact-id primary) (:artifact-id other)))
    (is (string/includes? (:c-source primary) "hosted-c"))
    (is (not (string/includes? (:c-source primary) "linux-arm64")))
    (is (string/includes? (:c-source other) "linux-arm64"))
    (is (not (re-find #"unavailable|#\?|:default|:arm64" (:c-source other))))
    (is (= "B1-TARGET-UNSUPPORTED"
           (diagnostic #(b/parse-module path (b/read-forms path manual-source)))))
    ;; The linker constraint applies to explicit destinations even when an
    ;; equivalent hand-selected source has no reader receipt.
    (doseq [program [source manual-source]]
      (is (= "RC-UNSUPPORTED"
             (diagnostic (fn []
                           (rc/with-build path [incompatible] :reproducible
                             #(b/c-backend-source-artifact path program
                                                          {:target :c :compile? true})))))))))
