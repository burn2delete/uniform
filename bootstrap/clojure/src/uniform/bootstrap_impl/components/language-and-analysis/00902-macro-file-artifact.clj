

(defn macro-file-artifact
  [path]
  (macro-source-artifact path (read-uniform-source-text path)))