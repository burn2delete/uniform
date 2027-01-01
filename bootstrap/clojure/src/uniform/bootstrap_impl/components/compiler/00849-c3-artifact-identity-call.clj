

(defn- c3-artifact-identity-call
  [operation & args]
  (if *c3-artifact-identity-leaf-call?*
    (apply operation args)
    (binding [*c3-artifact-identity-leaf-call?* true]
      (c3-artifact-identity/with-operations
       (c3-artifact-identity-ops)
       #(apply operation args)))))

(defn- c3-neutralize-selection [view]
  (if-let [receipt (:reader-selection view)]
    (let [strip-path #(update % :span c2-path-neutral-span)
          selection (-> receipt
                        (dissoc :identity)
                        (update :decisions (partial mapv strip-path)))
          selection-id (reader-canonical-hash
                        {:domain :uniform/c2-reader-selection-receipt-v1
                         :receipt selection})
          full-id (:source-artifact-id receipt)]
      ;; The nested evidence retains its actual path for replay. Identity
      ;; binds the verified product and a path-independent receipt.
      (-> view
          (dissoc :full-c2-artifact :unselected-products :selected-products)
          (assoc :reader-selection (assoc selection :identity selection-id)
                 :full-c2-artifact-id full-id
                 :artifact-id (reader-canonical-hash
                               {:domain :uniform/c2-reader-active-view-v1
                                :source-artifact-id full-id
                                :reader-selection-id selection-id}))
          (update :parsed-records (partial mapv strip-path))))
    view))

(defn c3-path-neutral-reader-artifact-view
  [c2-view]
  (c3-artifact-identity-call
   c3-artifact-identity/c3-path-neutral-reader-artifact-view
   (c3-neutralize-selection c2-view)))

(defn c3-path-neutral-syntax-object
  [syntax]
  (c3-artifact-identity-call
   c3-artifact-identity/c3-path-neutral-syntax-object syntax))

(defn c3-uniform-syntax-boundary-identity-view
  [boundary]
  (c3-artifact-identity-call
   c3-artifact-identity/c3-uniform-syntax-boundary-identity-view boundary))

(defn c3-artifact-identity-input
  [artifact]
  (c3-artifact-identity-call
   c3-artifact-identity/c3-artifact-identity-input artifact))

(defn c3-artifact-id
  [artifact]
  (c3-artifact-identity-call c3-artifact-identity/c3-artifact-id artifact))
