(ns uniform.reader.compiler-source-test
  "Compile an in-memory variation of a real Uniform compiler module.
   No pinned compiler owner or authenticated macro authority is replaced."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as b]
            [uniform.reader.conditionals :as reader]))

(def ^:private path "language/compiler/src/uniform/compiler/c4_macro_expansion_engine.uform")

(defn- execute [plan result]
  (b/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-stage2-compiler-source-test :compiler-artifact-plan? true}
   plan 'c4-package-macro-result [result]))

(deftest uniform-compiler-source-can-select-before-stage2-lowering
  (let [source (slurp path :encoding "UTF-8")
        conditional
        (str (str/replace source ":macro-result result"
                          (str ":macro-result #?([:jvm/v21 _] result "
                               ":jvm (if true result nil) :default (missing/owner))"))
             "\n#?@(:jvm [] :default [(defn hidden [] (unavailable/handler))])\n")
        emitter (:emitter (b/c-backend-stage2-plan-emitter-source-rule! path :jvm))
        descriptor (edn/read-string (slurp "examples/reader-conditionals/jvm.edn"))
        build (fn [v]
                (reader/with-build path [(assoc-in descriptor [:platforms :jvm] v)]
                  :reproducible
                  #(b/p15-s23-stage2-compiler-artifact-plan emitter path conditional)))
        manual (b/p15-s23-stage2-compiler-artifact-plan emitter path source)
        legacy (build "11")
        modern (build "21")
        later (build "23")
        repeated (build "21.0")
        sample {:artifact :uniform/sh05-macro-template-result
                :schema-version 1 :status :accepted :expansion-template {}
                :digest-requests [] :diagnostics [] :bounds {} :containment {}
                :execution-boundary {}}
        compatible (execute modern sample)]
    (is (nil? (:reader-selection manual)))
    (is (= "21" (get-in modern [:reader-selection :descriptor :platforms :jvm])))
    (is (= [0 0] (mapv :index (get-in modern [:reader-selection :decisions]))))
    (is (= (get-in later [:source :sha256]) (get-in modern [:reader-selection :source-hash])))
    (is (= (:plan-id modern) (:plan-id repeated)))
    (is (not= (:plan-id modern) (:plan-id later)))
    (is (not (contains? (:functions legacy) 'hidden)))
    (is (not= (:functions legacy) (:functions modern)))
    (is (= (:functions manual) (:functions modern) (:functions later)))
    (is (not (re-find #"hidden|unavailable|missing/owner|#\?" (pr-str (:functions modern)))))
    (is (= (execute manual sample) compatible (execute legacy sample)))
    (is (= :compatible (:status compatible)))
    (is (= sample (:macro-result compatible)))
    (is (false? (:authentication-credit? compatible)))
    (is (= (execute manual nil) (execute modern nil) (execute legacy nil)))
    (is (= :rejected (:status (execute modern nil))))))
