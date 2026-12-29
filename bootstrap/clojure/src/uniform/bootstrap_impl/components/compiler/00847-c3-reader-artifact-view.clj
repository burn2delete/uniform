(defn-
 c3-current-reader-identity-view
 [source-path c2-artifact]
 (uniform.syntax/current-reader-identity-view
  source-path
  c2-artifact
  (syntax-stage-reader-view-operations)))
(defn-
 c3-current-reader-revision-authentic?
 ([c2-artifact boundary]
  (c3-current-reader-revision-authentic? c2-artifact boundary nil))
 ([c2-artifact boundary invocation]
  (uniform.syntax/current-reader-revision-authentic?
   ;; Rebuild SH04's binding from the very view that supplied the syntax.
   ;; Its SH03 envelope authenticates the full, independently verified input.
   c2-artifact
   boundary
   invocation
   (syntax-stage-reader-view-operations))))
(defn
 c3-reader-artifact-view
 ([c2-artifact] (c3-reader-artifact-view c2-artifact nil))
 ([c2-artifact invocation]
  (let [full-c2-artifact (or (:full-c2-artifact c2-artifact) c2-artifact)
        base (uniform.syntax/reader-artifact-view
              full-c2-artifact
              invocation
              (syntax-stage-reader-view-operations))]
    (if (identical? full-c2-artifact c2-artifact)
      base
      (merge base
             (select-keys c2-artifact
                          [:kind :artifact-id :full-c2-artifact
                           :reader-selection :unselected-products
                           :selected-products :form-tree
                           :top-level-form-ids :parsed-records
                           :parsed-semantic-values
                           :syntax-seed-stream :reader-source-map
                           :source-overrides :module]))))))

(declare c3-path-neutral-reader-artifact-view
         c3-path-neutral-syntax-object
         c3-uniform-syntax-boundary-identity-view
         c3-artifact-identity-input
         c3-artifact-id)

(defn- c3-artifact-identity-ops
  []
  {:c2-token-hash-input c2-token-hash-input
   :c2-form-hash-input c2-form-hash-input
   :c2-syntax-seed-hash-input c2-syntax-seed-hash-input
   :c2-extension-hash-input c2-extension-hash-input
   :c2-path-neutral-span c2-path-neutral-span
   :c3-path-neutral-origin c3-path-neutral-origin
   :reader-canonical-hash reader-canonical-hash
   :c3-path-neutral-reader-artifact-view c3-path-neutral-reader-artifact-view
   :c3-path-neutral-syntax-object c3-path-neutral-syntax-object
   :c3-uniform-syntax-boundary-identity-view
   c3-uniform-syntax-boundary-identity-view
   :c3-artifact-identity-input c3-artifact-identity-input
   :c3-artifact-id c3-artifact-id})
