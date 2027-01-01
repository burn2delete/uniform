(ns uniform.compiler.application
  "Current source to freshly checked Core and verified scalar MIR.

   The compiler runs on the Clojure seed host. Source policy is declared by the
   source and its target is preserved separately from that host dependency."
  (:require [uniform.bootstrap :as bootstrap]
            [uniform.compiler.checked-core-export :as checked-core-export]
            [uniform.compiler.selector-evidence :as selector-evidence]
            [uniform.reader.conditionals :as reader]))

(defn with-destinations
  "Run a build on one source using an ordered vector of locked R2 destinations.
   The first entry is primary. Recheck all portable configurations before
   returning or publishing the product. Compiler sources retain their own target."
  [source-path descriptors build!]
  (reader/with-build source-path descriptors :reproducible build!))

(defn current-source-to-verified-mir
  "Compile an actual .uform source file under an explicit source policy.

   Policy must contain exactly :profile, :target, :effects, :capabilities and
   :safety, matching the source declaration. This entrypoint supports the
   hosted/safe JVM or canonical :js-ts scalar functions with checked I64 addition, Bool branches,
   eager local bindings and nonrecursive fixed-arity direct calls.
   It returns source-bound checked Core, verified MIR, actual verifier reports
   and current owner identities. Owned diagnostics are thrown on rejection.
   Caller-supplied Core, MIR, verifier reports or authority are not accepted."
  [source-path policy]
  (bootstrap/p15-s23-current-source-to-verified-mir source-path policy))

(defn authorize-source-target
  "Check one requested target against the source-owned scalar-select policy.

   This source-only policy boundary accepts one request per call and returns
   an admission record. It does not construct or relabel Checked Core, MIR,
   executable code, a program image, or runtime authority."
  [source-path requested-target]
  (bootstrap/authorize-source-target source-path requested-target))

(defn export-checked-core
  "Export a freshly checked scalar-select.0 source file. Returns the unsigned
   UC01 :package, exact :bytes, :digest, two :request-ids, and a local
   :producer record and :producer-id. Only :bytes are the interchange file.
   Neither the file nor the record authorizes execution."
  [source-path]
  (bootstrap/export-selector-checked-core source-path))

(defn verify-checked-core-export!
  "Check an export against a fresh build from source. Refuse stale or modified
   packages, source or producer evidence. This is an offline replay."
  [source-path candidate]
  (bootstrap/verify-selector-checked-core! source-path candidate))

(defn validate-checked-core-evidence
  "Validate sidecar bytes and all local producer-to-Core joins without source
   replay. The result says only that this supplied sidecar matches this
   supplied producer record. It checks the record identity, package bytes
   and both request commitments."
  [candidate evidence]
  (bootstrap/validate-selector-checked-core-evidence-envelope! candidate)
  (selector-evidence/validate-evidence-join candidate evidence))

(defn validate-checked-core-preauthorization
  "Recompute an unsigned private plan and both exact request preimages. This
   validates local consistency only and carries no target authority."
  [candidate evidence plan]
  (bootstrap/validate-selector-checked-core-evidence-envelope! candidate)
  (selector-evidence/validate-preauthorization-plan candidate evidence plan))

(defn export-checked-core-evidence
  "Export the unchanged UC01 selector package with a separately encoded,
   private evidence-join sidecar. The source-only export performs fresh C6-C10
   replay before the sidecar is built. Neither artifact grants authority."
  [source-path]
  (let [candidate (export-checked-core source-path)
        evidence (selector-evidence/create-evidence-join candidate)
        preauthorization (selector-evidence/create-preauthorization-plan candidate evidence)]
    (validate-checked-core-preauthorization candidate evidence preauthorization)
    {:checked-core candidate :evidence evidence :preauthorization preauthorization
     :authority :none}))

(defn verify-checked-core-evidence!
  "Freshly replay a supplied package, sidecar and unsigned preauthorization
   plan. This performs the high-cost source check once."
  [source-path candidate evidence plan]
  (let [verified (verify-checked-core-export! source-path candidate)]
    (when-not (= :passed (:status verified))
      (throw (ex-info "Checked Core evidence source replay did not pass"
                      {:id "U05-SOURCE-REPLAY"})))
    (let [plan-result (validate-checked-core-preauthorization candidate evidence plan)]
      (assoc plan-result :source-freshness :passed
             :evidence-join-digest (:digest evidence)
             :evidence-join-id (:report-id evidence)))))

(defn verify-checked-core-entry
  "Validate one explicit scalar entry request against a decoded Checked Core
   package, independently of the source exporter and its local producer
   receipt. The request names module, export, entry, target, profile and the
   ordered parameter/result types. This consumer check returns graph facts
   and carries no execution authority. A caller that retains the original
   bytes should use the three-argument form to bind validation to the exact
   canonical byte sequence."
  ([package request]
   (checked-core-export/validate-entry-request package request))
  ([package-bytes package request]
   (checked-core-export/validate-entry-request package-bytes package request)))

(defn current-source-to-js-module
  "Compile hosted/safe :js-ts source and atomically publish a standalone module.

   The two-argument entrypoint discovers policy during the first authoritative
   Reader/module ingress. The three-argument entrypoint accepts an explicit
   matching five-key source policy. Both use the same constructor and genuine
   source replay; no preliminary product is supplied as accepted IR. Options contain
   exactly :output-path, :target (:js-ts or the :js emission alias), :runtime
   :node20, :language :es2022 and :module-format :esm. The output directory must
   be fresh. I64 uses checked BigInt and Bool uses boolean. No accepted IR,
   verifier reports, compiler bindings or authority tokens are caller inputs."
  ([source-path options]
   ((requiring-resolve 'uniform.backend.js-checked-mir/compile-source!) source-path options))
  ([source-path policy options]
   ((requiring-resolve 'uniform.backend.js-checked-mir/compile-source!) source-path policy options)))
