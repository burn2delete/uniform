(defn
 sh05-macro-execute!
 [source-path binding function arguments]
 (uniform.macro/execute-plan!
  source-path
  binding
  function
  arguments
  ^{:line 112, :column 65}
  (macro-stage-operations)))

(defn
 sh05-resolve-request-preimage!
 [source-path request resolved-digests]
 (uniform.macro/resolve-digest-preimage!
  source-path
  request
  resolved-digests
  ^{:line 112, :column 65}
  (macro-stage-operations)))

(defn
 sh05-macro-resolve-digests!
 [source-path digest-requests]
 (uniform.macro/resolve-digests!
  source-path
  digest-requests
  ^{:line 112, :column 65}
  (macro-stage-operations)))

(defn
 sh05-deep-merge
 [left right]
 (uniform.macro/merge-request
  left
  right
  ^{:line 148, :column 101}
  (macro-stage-operations)))

(defn sh05-defn-form? [form] (uniform.macro/defn-form? form))

(defn sh05-defmacro-form? [form] (uniform.macro/defmacro-form? form))

(defn
 sh05-semantic-component-id
 [call-site-syntax-id role value]
 (uniform.macro/semantic-component-id
  call-site-syntax-id
  role
  value
  ^{:line 148, :column 101}
  (macro-stage-operations)))

(defn
 sh05-default-macro-request
 ([source-path c3-artifact module syntax form]
  (uniform.macro/request
   source-path
   c3-artifact
   module
   syntax
   form
   ^{:line 148, :column 101}
   (macro-stage-operations)))
 ([source-path c3-artifact module syntax form _invocation binding]
  (uniform.macro/request
   source-path
   c3-artifact
   module
   syntax
   form
   ^{:line 148, :column 101}
   (macro-stage-operations)
   (when (= :development-unadmitted (:revision-status binding))
     {:macro-version
      (get-in binding [:public-function-hashes 'sh05-expand-macro-template]),
      :source-byte-count (:source-byte-count binding)}))))

(defn
 sh05-macro-raise-rejection!
 [source-path raw resolved-digests]
 (uniform.macro/raise-rejection!
  source-path
  raw
  resolved-digests
  ^{:line 112, :column 65}
  (macro-stage-operations)))
