(ns uniform.reader.conditionals.matrix-bridge
  "Collect checked portable applications without interposing on the compiler.
   Each destination becomes primary once. All requests check the full matrix."
  (:require [clojure.java.io :as io]
            [uniform.bootstrap :as bootstrap]
            [uniform.cli.destination :as destination]
            [uniform.compiler.application :as application]
            [uniform.compiler.portability :as portability]
            [uniform.digest :as digest]
            [uniform.reader.conditionals :as reader]
            [uniform.reader.conditionals.proof-bridge :as bridge]))

(defn- check! [ok reason]
  (when-not ok
    (throw (ex-info "Portable application does not match the matrix replay" {:reason reason}))))

(defn- descriptor [value]
  (bridge/descriptor-json value (:registry value)))

(defn- names [items]
  (mapv #(subs (str %) 1) (sort-by str items)))

(defn- exports [signatures]
  (mapv (fn [{:keys [name parameter-types result-type arity latent-effects throws capabilities]}]
          (check! (and (symbol? name) (vector? parameter-types) (every? keyword? parameter-types)
                       (keyword? result-type) (= arity (count parameter-types))
                       (every? #(and (set? %) (every? keyword? %)) [latent-effects throws capabilities]))
                  :scalar-export-shape)
          {:name (str name) :parameterTypes parameter-types :resultType result-type
           :arity arity :latentEffects (names latent-effects)
           :throws (names throws) :capabilities (names capabilities)})
        signatures))

(defn- compare-applications [targets apps]
  (let [result (portability/compare-portable-checked-applications targets apps)]
    (check! (= :accepted (:status result)) :checked-application-comparison)
    {:passed true :exports (exports (:public-api-signatures result))}))

(defn- application-id [path product]
  (bootstrap/p15-s23-c6c10-canonical-digest
   path {:domain :uniform/compiler-application-v1 :artifact (dissoc product :artifact-id)}))

(defn- observation [product]
  (let [selection (:reader-selection product)
        path (get-in product [:source :path])]
    (check! (= (:artifact-id product) (application-id path product)) :public-application-id)
    {:descriptor (:descriptor selection)
     :source-hash (:source-hash selection)
     :checked-core-id (get-in product [:checked-core :artifact-id])
     :application-id (application-id path (dissoc product :portable-api))
     :decisions (mapv #(select-keys % [:form-id :index :inserted]) (:decisions selection))}))

(defn- checked-row [product]
  (let [{:keys [source source-target reader-selection mir-module]} product
        singleton (compare-applications #{source-target} {source-target product})]
    (check! (and (= source-target (get-in reader-selection [:descriptor :target]))
                 (= (:source-hash reader-selection) (:content-hash source))
                 (= :r2 (:reader-revision reader-selection))
                 (= (:owner-identities reader-selection) (reader/identities)))
            :selection-binding)
    {:descriptor (descriptor (:descriptor reader-selection))
     :sourceIdentity (bootstrap/p15-s23-c6c10-canonical-digest source)
     :sourceHash (:content-hash source)
     :moduleId (str (:module-id mir-module))
     :declaredTargets (names (:declared-targets reader-selection))
     :portable (:portable? reader-selection)
     :checked (:passed singleton)
     :exports (:exports singleton)
     :privateImplementationId (get-in product [:checked-core :artifact-id])}))

(defn- comparisons [targets products]
  (let [representatives (reduce (fn [m product] (assoc m (:source-target product) product))
                                {} (rseq products))
        extras (remove #(identical? % (representatives (:source-target %))) products)]
    (into [(compare-applications targets representatives)]
          (map #(compare-applications targets (assoc representatives (:source-target %) %)))
          extras)))

(defn- rotate [items i]
  (into (subvec items i) (subvec items 0 i)))

(defn checked-input!
  "Invoke only the public, current-source application constructor. Neither
   saved applications nor external proof inputs are accepted."
  [source-path lock-path verify-selection!]
  (let [path (.getCanonicalPath (io/file source-path))
        source-hash (fn [] (str "sha256:" (digest/sha256-hex (slurp path :encoding "UTF-8"))))
        before (source-hash)
        matrix (application/with-destinations path (destination/read-descriptors! lock-path)
                 reader/destinations)
        products (mapv (fn [i]
                         (let [request (rotate matrix i)]
                           (println "Checking primary destination" (inc i) "of" (count matrix))
                           (flush)
                           (let [product (application/with-destinations path request
                                           #(bootstrap/p15-s23-current-source-to-verified-mir path))]
                             (check! (= (observation product)
                                        (first (get-in product [:portable-api :configurations])))
                                     :primary-binding)
                             product)))
                       (range (count matrix)))
        evidence (mapv #(first (get-in % [:portable-api :configurations])) products)
        primary (first products)
        report (:portable-api primary)
        declared (get-in primary [:reader-selection :declared-targets])]
    (check! (and (= before (source-hash)) (every? #(= before (:source-hash %)) evidence))
            :frozen-source)
    (check! (= matrix (mapv :descriptor evidence)) :requested-configuration-order)
    (doseq [[i product] (map-indexed vector products)]
      (let [observed (:portable-api product)]
        (check! (and (= :uniform/portable-api-check (:artifact observed))
                     (= 1 (:schema-version observed)) (= :passed (:status observed))
                     (= declared (:declared-targets observed))
                     (= (rotate evidence i) (:configurations observed))
                     (= (:public-api-signatures report) (:public-api-signatures observed)))
                :independent-application-replay)
        (verify-selection! path (rotate matrix i) (:reader-selection product))))
    {:declaredTargets (names declared)
     :destinations (mapv descriptor matrix)
     :configurations (mapv checked-row products)
     :result {:passed (= :passed (:status report)) :exports (exports (:public-api-signatures report))}
     :comparisons (comparisons declared products)}))
