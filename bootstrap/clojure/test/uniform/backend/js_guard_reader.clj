(ns uniform.backend.js-guard-reader
  "C2 inputs for the isolated B6 seed test. Read the real token and form
  products without loading the full compiler or inferring order from data."
  (:require [clojure.edn]
            [clojure.string]
            [uniform.c2-artifact-identity.canonical :as canonical]
            [uniform.digest :as digest]
            [uniform.reader :as reader]
            [uniform.reader-host-oracle :as host]
            [uniform.reader-primitives :as primitives]
            [uniform.source-span :as source-span]))

;; Ports used by the three shared fragments below. The host oracle reads
;; only the reader table. Program expressions go through the C2 form builder.
(alias 'str 'clojure.string)
(alias 'edn 'clojure.edn)
(def stage1-reader-source-path "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
(def read-source-form-records-host-oracle host/read-source-form-records-host-oracle)
(defn stage1-reader-owned-source-file [path]
  (when-not (= stage1-reader-source-path path)
    (throw (ex-info "Unexpected B6 reader table path" {:path path})))
  path)
(defn stage1-reader-fail! [& args] (throw (ex-info "B6 seed reader failed" {:args args})))
(def stage1-reader-pipeline-fail! stage1-reader-fail!)
(def sha256-hex digest/sha256-hex)
(def line-start-indices source-span/line-start-indices)
(def line-terminator-char? source-span/line-terminator-char?)
(def form-kind primitives/form-kind)
(def utf8-byte-count source-span/utf8-byte-count)
(def standard-byte-count utf8-byte-count)
(def standard-span-byte-count source-span/utf8-byte-count)
(def standard-indexed-location source-span/indexed-source-location)
(def ^:dynamic *ordered-ascii-locations* nil)

(defn reader-canonical-hash [value]
  (letfn [(normalize [x] (canonical/reader-canonical-value normalize x))]
    (canonical/reader-canonical-hash digest/sha256-hex normalize value)))

(defn stage1-reader-token-index [tokens]
  (into {} (map (juxt #(or (:token-id %) (keyword (str "tok-" (:index %)))) identity)) tokens))

(declare stage1-reader-table stage1-reader-token-stream stage1-reader-products-from-token-stream)

(load "/uniform/bootstrap_impl/components/bootstrap-p15/00363-stage1-reader-table-form"
      "/uniform/bootstrap_impl/semantic_mid/007-stage1-reader-token-stream"
      "/uniform/bootstrap_impl/semantic_mid/014-stage1-reader-products-from-token-stream")

(defn read-source-form-records [path text]
  (reader/with-stage0-host-numeric-literals
   (fn []
     (let [table (stage1-reader-table)
           tokens (stage1-reader-token-stream path text table)
           result (stage1-reader-products-from-token-stream path text table tokens)
           by-id (into {} (map (juxt :form-id identity)) (:form-tree result))]
       (mapv (fn [id] {:form (reader/rehydrate-ordered-form-tree by-id id)})
             (:root-form-ids result))))))
