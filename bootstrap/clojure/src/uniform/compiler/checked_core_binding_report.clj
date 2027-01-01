(ns uniform.compiler.checked-core-binding-report
  "Build the S02 lexical source bridge for the U02 scalar Checked Core study.

   Producer coordinates come only from the fresh C5 resolver records and the
   checked-core-identity producer table. Portable bN/nN names are checked as
   destinations; they are never used to create producer identities."
  (:require [clojure.string :as str]
            [uniform.compiler.checked-core-identity :as checked-core-identity]
            [uniform.compiler.uc01 :as uc01]))

(def ^:private report-kind "uniform.export.bindings.0")
(def ^:private tables-kind "uniform.u02.scalar-producer-tables.0")

(defn- reject! [reason data]
  (throw (ex-info (str "Checked Core binding report " (name reason))
                  (assoc data :id (str "U03-BINDING-" (str/upper-case (name reason)))))))

(defn- require! [condition reason data]
  (when-not condition (reject! reason data)))

(defn- digest? [value]
  (uc01/digest-string? value))

(defn- type-name [value where]
  (let [name (cond
               (string? value) value
               (keyword? value) (name value)
               (symbol? value) (name value)
               :else nil)]
    (require! (contains? #{"Bool" "I64"} name) :scalar-type
              {:where where :value value})
    name))

(defn- symbol-name [value where]
  (require! (and (symbol? value) (nil? (namespace value))) :unqualified-name
            {:where where :value value})
  (name value))

(defn- same! [left right reason data]
  (require! (= left right) reason (assoc data :expected left :actual right)))

(defn- source-bytes [source]
  (let [text (:text source)]
    (require! (string? text) :source-text {:type (some-> text class str)})
    (uc01/utf8-bytes text)))

(defn- verify-source-link! [source resolved checked-core verification]
  (let [digest (:digest source)
        parent-digest (get-in checked-core [:parents :source])
        c5-digest (:sh06-artifact-id resolved)
        projection-digest (:sh06-semantic-projection-id resolved)
        report-id (:id verification)
        source-hash (uc01/sha256 (source-bytes source))]
    (require! (and (digest? digest) (= digest source-hash)
                   (= digest parent-digest) (= digest (:source-content-hash resolved)))
              :source-digest
              {:source digest :computed source-hash :checked-parent parent-digest
               :resolved (:source-content-hash resolved)})
    (require! (and (digest? c5-digest) (= c5-digest (get-in checked-core [:parents :c5])))
              :c5-parent {:resolved c5-digest :checked-parent (get-in checked-core [:parents :c5])})
    (require! (and (digest? projection-digest)
                   (= projection-digest (get-in checked-core [:parents :resolution])))
              :resolution-parent
              {:resolved projection-digest :checked-parent (get-in checked-core [:parents :resolution])})
    (require! (and (= :uniform/checked-core-selector (:kind checked-core))
                   (digest? (:artifact-id checked-core)))
              :checked-core-artifact {:kind (:kind checked-core) :artifact (:artifact-id checked-core)})
    (require! (and (= :passed (:status verification)) (digest? report-id)
                   (= :uniform-source (:semantic-authority verification))
                   (= [:fresh-template-replay :exact-digest-request-replay
                       :bounded-pure-c6-c10-scope]
                      (:checks verification)))
              :verified-producer-report {:verification (select-keys verification
                                                                    [:id :status :checks :semantic-authority])})
    {:source-digest digest :c5-artifact c5-digest
     :producer-core (:artifact-id checked-core) :producer-report report-id}))

(defn- occurrence-coordinate! [resolved facts where]
  (let [form (:form facts)
        syntax (:syntax facts)
        coordinate (get (:coordinates resolved) form)]
    (require! (and coordinate (= syntax (:projected-syntax-id coordinate))
                   (some? (:projected-form-id coordinate))
                   (string? (str form)))
              :source-coordinate
              {:where where :form form :syntax syntax :coordinate coordinate})
    {:form-id form :syntax-id syntax :span (:span facts)}))

(defn- expression-op [expression]
  (or (:op expression) (:tag expression)))

(defn- source-evidence [resolved source checked]
  (let [parameters
        (mapv (fn [index [source-parameter checked-parameter]]
                (let [site [:parameter index]
                      checked-facts (:facts checked-parameter)
                      type (type-name (get-in checked-parameter [:facts :type]) site)]
                  (same! (:name source-parameter) (symbol-name (:name checked-parameter) site)
                         :parameter-name {:where site})
                  (same! (:type source-parameter) type :parameter-type {:where site})
                  (same! (:span source-parameter) (:span checked-facts) :parameter-span {:where site})
                  (same! index (:ordinal checked-parameter) :parameter-ordinal {:where site})
                  (require! (digest? (:binding checked-parameter)) :parameter-c5-binding
                            {:where site :binding (:binding checked-parameter)})
                  (occurrence-coordinate! resolved checked-facts site)
                  {:role "param" :name (:name source-parameter) :type type
                   :span (:span source-parameter) :ordinal index
                   :binding-id (:binding checked-parameter)
                   :syntax-id (:syntax checked-facts) :form-id (:form checked-facts)
                   :owner-form-id nil
                   :checked checked-parameter}))
              (range) (map vector (:parameters source) (:parameters checked)))
        local-binders (volatile! [])
        local-uses (volatile! [])
        expression-pairs (volatile! [])
        next-ordinal (volatile! (count parameters))]
    (letfn [(walk [source-expression checked-expression path]
              (require! (and (map? source-expression) (map? checked-expression))
                        :expression-shape {:where path})
              (let [tag (:tag source-expression)
                    facts (:facts checked-expression)]
                (same! tag (expression-op checked-expression) :expression-operation {:where path})
                (require! (map? facts) :missing-checked-facts {:where path})
                (same! (:span source-expression) (:span facts) :source-span {:where path})
                (same! (:type source-expression) (type-name (:type facts) path)
                       :source-type {:where path})
                (occurrence-coordinate! resolved facts path)
                (vswap! expression-pairs conj [source-expression checked-expression])
                (case tag
                  :literal
                  (same! (:value source-expression) (:value checked-expression)
                         :source-literal {:where path})

                  :local
                  (let [order (count @local-uses)]
                    (same! (:name source-expression) (symbol-name (:name checked-expression) path)
                           :source-local-name {:where path})
                    (same! (:ordinal source-expression) (:ordinal checked-expression)
                           :source-local-ordinal {:where path})
                    (require! (digest? (:use checked-expression)) :c5-local-use
                              {:where path :use (:use checked-expression)})
                    (vswap! local-uses conj
                            {:name (:name source-expression) :type (:type source-expression)
                             :span (:span source-expression) :ordinal (:ordinal source-expression)
                             :binding-id (:use checked-expression) :syntax-id (:syntax facts)
                             :form-id (:form facts) :source-order order
                             :checked checked-expression}))
                  :if (do (walk (:test source-expression) (:test checked-expression) (conj path :test))
                          (walk (:then source-expression) (:then checked-expression) (conj path :then))
                          (walk (:else source-expression) (:else checked-expression) (conj path :else)))
                  :let (do
                         (require! (and (vector? (:bindings source-expression))
                                        (vector? (:bindings checked-expression))
                                        (= (count (:bindings source-expression))
                                           (count (:bindings checked-expression))))
                                   :let-binding-count
                                   {:where path :source (count (:bindings source-expression))
                                    :checked (count (:bindings checked-expression))})
                         (doseq [[index [source-binding checked-binding]]
                                 (map-indexed vector (map vector (:bindings source-expression)
                                                          (:bindings checked-expression)))]
                           (let [ordinal @next-ordinal
                                 facts (:facts checked-binding)
                                 type (type-name (get-in checked-binding [:facts :type])
                                                 (conj path :binding index))
                                 _ (same! ordinal (:ordinal checked-binding) :let-ordinal
                                          {:where (conj path :binding index)})
                                 _ (same! (:name source-binding)
                                          (symbol-name (:name checked-binding)
                                                       (conj path :binding index))
                                          :source-binding-name {:where (conj path :binding index)})
                                 _ (same! (:type source-binding) type :source-binding-type
                                          {:where (conj path :binding index)})
                                 _ (same! (:span source-binding) (:span facts)
                                          :source-binding-span {:where (conj path :binding index)})
                                 _ (require! (digest? (:binding checked-binding)) :c5-binding
                                             {:where (conj path :binding index)
                                              :binding (:binding checked-binding)})
                                 _ (occurrence-coordinate! resolved facts
                                                           (conj path :binding index))]
                             (vswap! next-ordinal inc)
                             (vswap! local-binders conj
                                     {:role "let" :name (:name source-binding) :type type
                                      :span (:span source-binding) :ordinal ordinal
                                      :binding-id (:binding checked-binding)
                                      :syntax-id (:syntax facts) :form-id (:form facts)
                                      :owner-form-id (get-in checked-expression [:facts :form])
                                      :checked checked-binding})
                             (walk (:init source-binding) (:init checked-binding)
                                   (conj path :binding index :init))))
                         (walk (:body source-expression) (:body checked-expression)
                               (conj path :body)))
                  (reject! :unsupported-expression {:where path :tag tag}))))]
      (walk (:body source) (:body checked) [:body]))
    {:binders (into parameters @local-binders)
     :locals @local-uses
     :expression-pairs @expression-pairs}))

(defn- c5-definition [resolved binder]
  (let [records (:bindings resolved)
        matches (keep-indexed
                 (fn [index row]
                   (when (and (= (:syntax-id binder) (:definition-syntax-id row))
                              (= (:binding-id binder) (:binding-id row)))
                     {:row row :index index}))
                 records)]
    (require! (= 1 (count matches)) :c5-definition-match
              {:syntax-id (:syntax-id binder) :binding-id (:binding-id binder)
               :match-count (count matches)})
    (let [{:keys [row index]} (first matches)]
      (require! (and (= (str (:name binder)) (str (:name row)))
                     (= :lexical (:binding-class row)) (= :local (:kind row))
                     (= :lexical (:visibility row))
                     (= 'convergence.scalar (:namespace row))
                     (= #{:core} (set (:profile-set row)))
                     (= #{:policy/scalar-select.0} (set (:target-set row)))
                     (= :safe (:safety row))
                     (empty? (:effects row)) (empty? (:capabilities row)))
                :c5-lexical-definition
                {:syntax-id (:syntax-id binder)
                 :binding (select-keys row [:name :kind :namespace :binding-class :visibility
                                            :profile-set :target-set :safety :effects :capabilities])})
      {:binding-id (:binding-id binder) :ordinal (str index)
       :syntax-id (:definition-syntax-id row) :form-id (:form-id binder)
       :span (:span binder) :name (:name binder) :type (:type binder)
       :role (:role binder)})))

(defn- c5-use [resolved projection local]
  (let [matches (filterv #(= (:syntax-id local) (get % "syntaxId")) (get projection "rows"))]
    (require! (= 1 (count matches)) :c5-use-match
              {:syntax-id (:syntax-id local) :binding-id (:binding-id local)
               :match-count (count matches)})
    (let [projected (first matches)
          symbol-index (get projected "index")
          index (try (Integer/parseInt symbol-index) (catch Exception _ -1))
          row (when (<= 0 index) (nth (:resolutions resolved) index nil))
          coordinate (get (:coordinates resolved) (:form-id local))]
      (require! (and (string? symbol-index)
                     (re-matches #"(?:0|[1-9][0-9]*)" symbol-index)
                     row
                     (map? coordinate)
                     (digest? (:projected-form-id coordinate))
                     (= (:syntax-id local) (:projected-syntax-id coordinate))
                     (= (:syntax-id local) (:reference-syntax-id row))
                     (= (:syntax-id local) (get projected "syntaxId"))
                     (= (:binding-id local) (:binding-id row))
                     (= (str (:binding-id local)) (get projected "bindingId"))
                     (= (str (:name local)) (get projected "symbol"))
                     (= (str (:name local)) (str (:symbol row)))
                     (= :expression (:position row))
                     (= "expression" (get projected "position"))
                     (= :local-lexical-binding (:resolution-order row))
                     (= "local-lexical-binding" (get projected "resolutionOrder")))
                :c5-symbol-index {:index symbol-index
                                  :row (select-keys row [:reference-syntax-id :symbol
                                                         :position :resolution-order :binding-id])
                                  :coordinate coordinate})
      {:binding-id (:binding-id local) :syntax-id (:reference-syntax-id row)
       :symbol-index symbol-index :form-id (:form-id local)
       :span (:span local) :type (:type local)
       :source-order (str (:source-order local))})))

(defn- package-origin [package site span where]
  (let [origins (get-in package ["provenance" "origins"])
        matches (filterv (fn [origin]
                           (and (= site (get origin "site"))
                                (= (str (first span)) (get origin "start"))
                                (= (str (second span)) (get origin "end"))))
                         origins)]
    (require! (= 1 (count matches)) :portable-origin
              {:where where :site site :span span :matches (count matches)})
    (get (first matches) "id")))

(defn- producer-entry! [entry class producer-class index source-fact where]
  (require! (and (map? entry) (= class (:class entry))
                 (= producer-class (:producer-class entry))
                 (= index (:producer-index entry))
                 (digest? (:node entry)) (digest? (:origin entry))
                 (= source-fact (:source-fact entry)))
            :producer-identity-entry
            {:where where :expected-class class :producer-class producer-class
             :producer-index index
             :actual (select-keys entry [:class :producer-class :producer-index :node :origin])})
  entry)

(defn- binding-tables
  [resolved checked-core package identities views link occurrences]
  (let [{:keys [source-digest c5-artifact producer-core producer-report]} link
        resolution-projection (:resolution-index-projection views)
        {:keys [binders locals expression-pairs]} occurrences
        _ (require! (and (map? package) (= "uniform.checked-core" (get package "kind"))
                         (= "0.1.0" (get package "schema"))
                         (vector? identities))
                    :export-envelope {:kind (get package "kind") :schema (get package "schema")})
        core-id (get-in package ["integrity" "coreId"])
        package-source-id (get-in package ["integrity" "sourceId"])
        provenance-id (get-in package ["integrity" "provenanceId"])
        _ (require! (and (digest? core-id) (digest? package-source-id)
                         (digest? provenance-id))
                    :portable-identities {:core-id core-id :source-id package-source-id
                                          :source-digest source-digest :provenance-id provenance-id})
        package-bindings (get-in package ["core" "bindings"])
        package-nodes (get-in package ["core" "nodes"])
        expression-nodes (mapv first expression-pairs)
        checked-expression-nodes (mapv second expression-pairs)
        let-sites
        (into {}
              (keep-indexed (fn [index checked-node]
                              (when (= :let (expression-op checked-node))
                                [(get-in checked-node [:facts :form])
                                 (get (nth package-nodes index nil) "id")]))
                            checked-expression-nodes))
        _ (require! (and (vector? package-bindings) (= (count binders) (count package-bindings))
                         (vector? package-nodes) (= (count expression-nodes) (count package-nodes))
                         (= (count expression-nodes) (count checked-expression-nodes)))
                    :portable-shape {:binders (count binders) :package-bindings (count package-bindings)
                                     :nodes (count expression-nodes) :checked-nodes (count checked-expression-nodes)
                                     :package-nodes (count package-nodes)})
        binder-identities (filterv #(= "binder" (:class %)) identities)
        site-identities (filterv #(= "site" (:class %)) identities)
        function-identities (filterv #(= "function" (:class %)) identities)
        _ (require! (and (= 1 (count function-identities))
                         (= 0 (:producer-index (first function-identities)))
                         (= (select-keys (:function checked-core) [:form :syntax :span])
                            (:source-fact (first function-identities)))
                         (= (count binders) (count binder-identities))
                         (= (count expression-nodes) (count site-identities)))
                    :producer-shape {:functions (count function-identities)
                                     :binders (count binders) :binder-identities (count binder-identities)
                                     :sites (count expression-nodes) :site-identities (count site-identities)})
        binding-rows
        (mapv
         (fn [index binder entry portable]
           (let [subject (get portable "id")
                 type (:type binder)
                 _ (same! (str "b" index) subject :canonical-binding-order {:index index})
                 _ (producer-entry! entry "binder" "binding" index
                                    (get-in binder [:checked :facts]) [:binding index])
                 _ (require! (= type (get portable "type")) :binding-type {:subject subject})
                 _ (require! (= (:role binder) (get portable "role")) :binding-role {:subject subject})
                 expected-site (if (= "param" (:role binder)) "r0"
                                 (get let-sites (:owner-form-id binder)))
                 _ (require! (and expected-site (= expected-site (get portable "site")))
                             :binding-site {:subject subject :expected expected-site
                                            :actual (get portable "site")})
                 _ (require! (and (= "copy" (get portable "mode"))
                                  (= "l0" (get portable "lifetime")))
                             :binding-ownership {:subject subject
                                                 :mode (get portable "mode")
                                                 :lifetime (get portable "lifetime")})
                 _ (require! (= (:name binder) (get (first (filter #(= subject (get % "site"))
                                                                   (get-in package ["provenance" "origins"])))
                                                    "spelling"))
                             :binding-spelling {:subject subject :name (:name binder)})
                 origin (package-origin package subject (:span binder) [:binding index])
                 c5 (c5-definition resolved binder)]
             {:canonical-binding subject :defining-site (get portable "site")
              :origin origin :type type :role (get portable "role")
              :mode (get portable "mode") :lifetime (get portable "lifetime")
              :parameter-ordinal (when (= "param" (get portable "role"))
                                   (str (:ordinal binder)))
              :producer-binding c5
              :producer-definition {:node (:node entry) :index (str index)
                                    :binding-id (:binding-id binder) :form-id (:form-id binder)
                                    :syntax-id (:syntax-id binder) :span (:span binder)
                                    :type type :role (:role binder)
                                    :producer-origin (:origin entry)}}))
         (range) binders binder-identities package-bindings)
        expression-rows
        (mapv
         (fn [index source-node checked-node entry portable]
           (let [subject (get portable "id")
                 checked-fact (:facts checked-node)
                 source-span (:span source-node)
                 origin (package-origin package subject source-span [:site index])
                 _ (same! (str "n" index) subject :canonical-node-order {:index index})
                 _ (producer-entry! entry "site" "expression" index checked-fact
                                    [:site index])
                 _ (require! (= (name (:tag source-node)) (get portable "tag"))
                             :site-tag {:subject subject :expected (:tag source-node)
                                        :actual (get portable "tag")})
                 _ (require! (= (:type source-node) (get portable "type"))
                             :site-type {:subject subject :expected (:type source-node)
                                         :actual (get portable "type")})]
             {:canonical-node subject :origin origin :source-span source-span
              :producer-node (:node entry) :producer-index (str (:producer-index entry))
              :producer-origin (:origin entry) :fact checked-node
              :record portable :source-node source-node}))
         (range) expression-nodes checked-expression-nodes site-identities package-nodes)
        local-expression-rows (filterv #(= "local" (get-in % [:record "tag"])) expression-rows)
        _ (require! (= (count locals) (count local-expression-rows)) :local-use-count
                    {:source-count (count locals) :checked-count (count local-expression-rows)})
        use-rows
        (mapv (fn [[local-index row]]
                (let [order local-index
                      source-node (:source-node row)
                      checked-fact (:facts (:fact row))
                      checked-node (:fact row)
                      binding-id (:use checked-node)
                      local (nth locals order)
                      _ (same! checked-node (:checked local) :local-use-order {:index order})
                      c5 (c5-use resolved resolution-projection local)
                      portable-binding (get-in row [:record "data" "binding"])
                      ordinal (:ordinal source-node)
                      expected-binding (when (and (integer? ordinal) (<= 0 ordinal)
                                                  (< ordinal (count binding-rows)))
                                         (nth binding-rows ordinal))]
                  (require! (and (= binding-id (:binding-id c5))
                                 (= binding-id (get-in checked-node [:use]))
                                 expected-binding
                                 (= portable-binding (:canonical-binding expected-binding))
                                 (= binding-id (get-in expected-binding [:producer-binding :binding-id])))
                            :use-binding {:node (:canonical-node row) :binding binding-id
                                          :portable portable-binding :ordinal ordinal})
                  {:canonical-node (:canonical-node row) :origin (:origin row)
                   :producer-use c5
                   :producer-read {:node (:producer-node row) :index (:producer-index row)
                                   :binding-id binding-id :syntax-id (:syntax checked-fact)
                                   :form-id (:form checked-fact) :span (:span source-node)
                                   :type (:type source-node)
                                   :producer-origin (:producer-origin row)}
                   :source-order (str order) :binding-id binding-id}))
              (map-indexed vector local-expression-rows))
        uses-by-binding (group-by :binding-id use-rows)
        _ (doseq [[index binder] (map-indexed vector binders)]
            (let [producer-id (:binding-id binder)
                  associated (get uses-by-binding producer-id)]
              (when (seq associated)
                (require! (= [(:binding-id binder)]
                             (vec (distinct (map #(get-in % [:producer-read :binding-id]) associated))))
                          :use-closure {:index index}))))]
    {:kind tables-kind
     :source-digest source-digest :source-id package-source-id
     :core-id core-id :provenance-id provenance-id
     :producer-core producer-core :producer-report producer-report :c5-artifact c5-artifact
     :resolution-index-projection resolution-projection
     :resolution-index-projection-id (:resolution-index-projection-id views)
     :subject-index-projection (:subject-index-projection views)
     :subject-index-projection-id (:subject-index-projection-id views)
     :lexical-definitions (mapv :producer-binding binding-rows)
     :resolved-uses (mapv :producer-use use-rows)
     :bindings binding-rows
     :locals use-rows}))

(defn producer-tables
  "Validate fresh source/C5/C6 facts and form the typed producer coordinate
   vector consumed by the S02 BindingReport projector. `identities` is the
   U03 producer-owned identity table, in its declared deterministic order."
  [source resolved checked-core verification package identities]
  (let [link (verify-source-link! source resolved checked-core verification)
        producer {:checked-core checked-core :verification verification
                  :resolved resolved :source source}
        recomputed-identities (checked-core-identity/producer-identities producer)
        views (checked-core-identity/producer-views producer recomputed-identities)
        function (:function checked-core)
        source-parameters (:parameters source)
        checked-parameters (:parameters function)]
    (require! (= identities recomputed-identities) :identity-table-replay
              {:provided-count (count identities)
               :recomputed-count (count recomputed-identities)})
    (require! (and (= 'choose (:name function))
                   (= (:function-span source) (:span function))
                   (= (:digest source) (get-in checked-core [:parents :source])))
              :function-source {:source-span (:function-span source)
                                :checked-span (:span function)})
    (require! (= (count source-parameters) (count checked-parameters))
              :parameter-count {:source (count source-parameters)
                                :checked (count checked-parameters)})
    (binding-tables resolved checked-core package identities views link
                    (source-evidence resolved source function))))

(defn- checked-occurrences [function]
  ;; U05 checks local records without the source file. Read the C6
  ;; occurrence coordinates after identity and payload validation. Only
  ;; producer-tables compares these against the independent reader tree.
  (letfn [(header [row]
            {:type (type-name (get-in row [:facts :type]) :occurrence)
             :span (get-in row [:facts :span])})
          (binder [row]
            (cond-> (assoc (header row) :name (symbol-name (:name row) :binder))
              (:init row) (assoc :init (expression (:init row)))))
          (expression [row]
            (let [tag (expression-op row)
                  site (assoc (header row) :tag tag)]
              (case tag
                :literal (assoc site :value (:value row))
                :local (assoc site :name (symbol-name (:name row) :local) :ordinal (:ordinal row))
                :if (assoc site :test (expression (:test row))
                           :then (expression (:then row)) :else (expression (:else row)))
                :let (assoc site :bindings (mapv binder (:bindings row))
                            :body (expression (:body row)))
                (reject! :unsupported-expression {:tag tag}))))]
    {:parameters (mapv binder (:parameters function)) :body (expression (:body function))}))

(defn verify-local-tables!
  "Reconstruct U05's complete binding tables from the checked tree and
   resolver using the same coordinate joins as the fresh producer. This
   makes no statement about source freshness."
  [package producer]
  (let [views (checked-core-identity/verify-local-projection! package producer)
        checked (:checked-core producer)
        resolved (get-in producer [:parent-projection :resolved])
        function (:function checked)
        link {:source-digest (get-in checked [:parents :source])
              :c5-artifact (:sh06-artifact-id resolved)
              :producer-core (:artifact-id checked)
              :producer-report (get-in producer [:verification :id])}
        occurrences (source-evidence resolved (checked-occurrences function) function)
        expected (binding-tables resolved checked package (:producer-identities producer)
                                 views link occurrences)]
    (require! (= expected (:binding-producer-tables producer)) :local-tables {})
    true))

(defn project
  "Return a canonical wire BindingReport and its exact bytes/digest.

   This report is a finite producer/source association. It is not a compiler
   correctness proof and does not change the UC01 artifact bytes."
  [tables package]
  (require! (= tables-kind (:kind tables)) :producer-table-kind {:kind (:kind tables)})
  (require! (and (= (:core-id tables) (get-in package ["integrity" "coreId"]))
                 (= (:source-id tables) (get-in package ["integrity" "sourceId"]))
                 (= (:provenance-id tables) (get-in package ["integrity" "provenanceId"])))
            :portable-identity-mismatch {})
  (let [uses-by-binding (group-by :binding-id (:locals tables))
        report
        {"bindingJoins"
         (mapv
          (fn [binding]
            (let [producer-binding (:producer-binding binding)
                  producer-definition (:producer-definition binding)
                  uses (get uses-by-binding (:binding-id producer-binding) [])]
              {"canonicalBinding" (:canonical-binding binding)
               "definingSite" (:defining-site binding)
               "lifetime" (:lifetime binding)
               "mode" (:mode binding)
               "origin" (:origin binding)
               "parameterOrdinal" (:parameter-ordinal binding)
               "producerBinding" {"artifact" (:resolution-index-projection-id tables)
                                   "class" "lexical-definition"
                                   "key" {"bindingId" (:binding-id producer-binding)
                                          "ordinal" (:ordinal producer-binding)}
                                   "stage" "C5"}
               "producerDefinition" {"artifact" (:subject-index-projection-id tables)
                                      "class" "binding"
                                      "key" {"index" (:index producer-definition)
                                             "node" (:node producer-definition)}
                                      "stage" "C6"}
               "role" (:role binding)
               "type" (:type binding)
               "uses" (mapv (fn [use]
                              {"canonicalNode" (:canonical-node use)
                               "origin" (:origin use)
                               "producerRead" {"artifact" (:subject-index-projection-id tables)
                                               "class" "local"
                                               "key" {"index" (get-in use [:producer-read :index])
                                                      "node" (get-in use [:producer-read :node])}
                                               "stage" "C6"}
                               "producerUse" {"artifact" (:resolution-index-projection-id tables)
                                              "class" "resolved-use"
                                              "key" {"symbolIndex" (get-in use [:producer-use :symbol-index])
                                                     "syntaxId" (get-in use [:producer-use :syntax-id])}
                                              "stage" "C5"}
                               "sourceOrder" (:source-order use)}) uses)}))
          (:bindings tables))
         "coreId" (:core-id tables)
         "kind" report-kind
         "producerCore" (:producer-core tables)
         "producerReport" (:producer-report tables)
         "provenanceId" (:provenance-id tables)
         "sourceId" (:source-id tables)}
        reads (sort-by #(parse-long (get % "sourceOrder"))
                       (mapcat #(get % "uses") (get report "bindingJoins")))
        expected (filter #(= "local" (get % "tag")) (get-in package ["core" "nodes"]))
        _ (require! (and (= (count expected) (count reads) (count (:locals tables)))
                         (= (mapv #(get % "id") expected) (mapv #(get % "canonicalNode") reads))
                         (= (mapv str (range (count reads))) (mapv #(get % "sourceOrder") reads))
                         (every? #(digest? (get-in % ["producerRead" "key" "node"])) reads))
                    :unaccounted-read {:actual (count reads) :expected (count expected)})
        bytes (uc01/canonical-bytes report)]
    {:report report :bytes bytes :digest (uc01/sha256 bytes)}))
