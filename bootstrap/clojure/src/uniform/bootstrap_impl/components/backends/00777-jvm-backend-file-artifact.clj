

(defn jvm-backend-file-artifact
  ([path] (jvm-backend-file-artifact path {}))
  ([path options]
   (jvm-backend-source-artifact
    path (read-uniform-source-text path) options)))