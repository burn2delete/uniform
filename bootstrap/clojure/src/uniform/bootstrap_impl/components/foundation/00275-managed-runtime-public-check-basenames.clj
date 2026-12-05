

(def managed-runtime-public-check-basenames
  #{"runtime-managed-host.uform"
    "runtime-r4-host.uform"
    "runtime-r4-null.uform"
    "runtime-r4-exception.uform"
    "runtime-r4-reflection.uform"
    "runtime-r4-collection.uform"
    "runtime-r4-resource.uform"
    "runtime-r4-sourcemap.uform"
    "runtime-r4-profile.uform"
    "runtime-r4-manifest.uform"})

(defn check-artifact-module-name
  [artifact]
  (or (get-in artifact [:module :module])
      (get-in artifact [:module-artifact :module])
      (get-in artifact [:namespace-analysis :namespace])
      (get-in artifact [:namespace-table 0 :name])))