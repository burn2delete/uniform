(ns uniform.reader.conditionals.differential
  "Development comparison of the Stage2 selector with the executable R2
   reference. Invoke explicitly with a trusted uniform-specs checkout."
  (:require [clojure.java.io :as io]
            [uniform.reader.selectors :as selectors])
  (:import [java.util Random]))

(defn- cases [seed]
  (let [rng (Random. (long seed))
        draw #(.nextInt rng (int %))
        pick #(nth % (draw (count %)))
        version #(pick ["0" "000.00" "1" "17" "17.00" "17.002" "018" "020.009"
                        "20.10" "20.10.0.0" "21" "21.0001" "21.1" "22"
                        "100.2.3.000" "18446744073709551616.01"])
        version-or-nil #(when-not (zero? (draw 4)) (version))]
    (letfn [(atom-selector []
              (let [platform (pick [:jvm :js-ts :node :macos :linux :x86-64
                                    :arm64 :uniform :jvm :jvm :node])
                    exact (keyword (name platform) (str "v" (version)))]
                (case (draw 4)
                  0 [exact '_]
                  1 exact
                  platform)))
            (conjunction [] (vec (repeatedly (inc (draw 3)) atom-selector)))
            (choice []
              (case (draw 10)
                0 (pick '[:unknown :default :jvm/version :node/v0. :foo/v-4 :jvm/v2.#
                          :jvm/v :wasm :uniform-board [] [:unknown :default] [:default]
                          [:macos [:linux]] [[:jvm/v2 _] [:node]] [:jvm _] [:node/v2.x _]
                          [:macos [[:node]]] [:linux [:jvm/v17 _] [:jvm]] [:linux :linux]
                          [[:jvm] [:jvm]] [[:macos] [:node/v_]] [[:jvm :unknown] [:node]]
                          [[:jvm/v2.x _] :linux] [:jvm/v2.x [:node]] [:_] [[:wasm :jvm]]])
                1 :default
                2 (vec (repeatedly (inc (draw 3)) conjunction))
                (3 4) (conjunction)
                (atom-selector)))
            (destination []
              (let [js? (zero? (draw 2))
                    target (if js? :js-ts :jvm)]
                {:target target :registry "uniform.platforms/1" :schema-version 1 :locked? true
                 :platforms (cond-> {target (version-or-nil)
                                     (pick [:macos :linux]) (version-or-nil)
                                     (pick [:x86-64 :arm64]) nil}
                              js? (assoc :node (version-or-nil))
                              (zero? (draw 5)) (assoc :uniform (version-or-nil)))}))]
      (repeatedly
       (fn []
         (let [descriptor (destination)
               branches (mapv (fn [idx]
                                {:selector (choice)
                                 :span {:start (* 2 idx) :end (inc (* 2 idx))}})
                              (range (inc (draw 7))))]
           [descriptor branches]))))))

(defn- observation [result]
  (select-keys result
               (cond
                 (= :accepted (:status result)) [:status :index :selector :descriptor]
                 (= "RC-MISSING-VERSION" (:id result))
                 [:status :id :index :platform :source-span :selector :descriptor]
                 :else [:status :id :index])))

(defn- compare-case! [reference registry seed index [descriptor branches]]
  (let [args [branches descriptor registry]
        expected (observation (apply reference args))
        actual (observation (selectors/invoke! 'rc-select-branches args))
        prepared (selectors/invoke! 'rc-prepare-choices [[[:candidate branches]] descriptor registry])
        batched (if (= :accepted (:status prepared))
                  (get-in prepared [:choices :candidate])
                  (when (= :candidate (:form-id prepared)) prepared))]
    (when-not (= expected actual (observation batched))
      (throw (ex-info "Stage2 and reference selection disagree"
                      {:seed seed :index index :descriptor descriptor :branches branches
                       :expected expected :actual actual :batched (observation batched)})))
    (or (:id expected) :selected)))

(defn -main [& args]
  (try
    (let [[root seed samples] args
          seed (if seed (Long/parseLong seed) 190029)
          samples (if samples (Long/parseLong samples) 5000)]
      (when-not (and (<= 1 (count args) 3) (pos? samples))
        (throw (ex-info "Supply a trusted uniform-specs path and optional seed and positive count" {})))
      (let [shared (io/file root "reader-conditionals")]
        (when-not (= (slurp (io/file shared "registry.edn") :encoding "UTF-8")
                     (slurp "contracts/reader-platforms.edn" :encoding "UTF-8"))
          (throw (ex-info "The selector registries differ" {})))
        (load-file (.getCanonicalPath (io/file shared "reference/reader_conditionals.clj")))
        (let [reference (ns-resolve 'uniform.reader-conditionals.reference 'rc-select-branches)
              registry (selectors/registry)
              outcomes (frequencies
                        (map-indexed (partial compare-case! reference registry seed)
                                     (take samples (cases seed))))]
          (prn {:seed seed :samples samples :outcomes outcomes :status :passed}))))
    (finally
      (shutdown-agents))))
