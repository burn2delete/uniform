(ns uniform.source-unit
  "Stage 0 source-unit extension metadata.

  This leaf owns only the canonical source-extension policy and the
  extension-derived provenance kind. Project-relative paths, source identity,
  reader options, and source-unit artifacts remain with the reader/source-unit
  pass until their wider artifact-identity dependencies are extracted.")

(def ^:private namespace-contract
  {:namespace 'uniform.source-unit
   :contract-boundary :stage0-canonical-source-extension-metadata
   :public-api
   {'canonical-source-extensions
    {:kind :constant
     :returns :set-of-source-extensions}
    'uniform-source-extension
    {:arglists '([path])
     :returns :extension-or-nil}
    'uniform-source?
    {:arglists '([path])
     :returns :boolean}
    'uniform-source-kind
    {:arglists '([path])
     :returns :source-kind}}
   :artifact-inputs [:supplied-source-path]
   :artifact-outputs [:source-extension :source-kind]
   :ownership
   {:owns [:canonical-extension-policy
           :extension-derived-source-kind
           :actual-path-extension-provenance]
    :does-not-own [:project-relative-path
                   :source-unit-identity
                   :reader-options
                   :source-bytes
                   :source-content-hash
                   :source-unit-artifact
                   :source-extension-diagnostics]}
   :dependency-direction
   {:requires ['clojure.core 'java.io.File]
    :forbids ['uniform.bootstrap 'uniform.diagnostics]}
   :test-owner 'uniform.source-unit-test/canonical-source-extension-policy-is-extracted
   :bootstrap-hosted? true
   :clojure-seed-boundary? true
   :self-hosted? false})

(def canonical-source-extensions #{".uform"})

(defn uniform-source-extension
  "Return the final dot extension of a supplied source path.

  The stage0 compatibility contract intentionally follows the existing
  bootstrap behavior: paths are coerced with `str`, `java.io.File` supplies
  the platform path-name semantics, a leading dot is not an extension, and
  extension matching remains case-sensitive."
  [path]
  (let [name (.getName (java.io.File. (str path)))
        dot (.lastIndexOf name ".")]
    (when (pos? dot)
      (subs name dot))))

(defn uniform-source?
  "Return true only for the canonical .uform source extension."
  [path]
  (contains? canonical-source-extensions
             (uniform-source-extension path)))

(defn uniform-source-kind
  "Return the source provenance kind associated with a supplied path.

  Unknown extensions intentionally retain the historical generic
  `:uniform-source` fallback. Callers that enforce the extension policy must
  reject the path before reading it."
  [path]
  (case (uniform-source-extension path)
    ".uform" :uniform-branded-source
    :uniform-source))
