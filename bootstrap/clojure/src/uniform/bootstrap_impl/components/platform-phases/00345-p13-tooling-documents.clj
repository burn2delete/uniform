

(def p13-tooling-documents
  uniform.tooling/native-documents)

(def p13-tooling-phase-governing-documents
  uniform.tooling/native-governing-documents)

(def p13-tooling-diagnostics-by-document
  uniform.tooling/native-diagnostics-by-document)

(def p13-tooling-rejected-diagnostics
  uniform.tooling/native-rejected-diagnostics)

(def p13-tooling-rejected-fixture-names
  uniform.tooling/native-rejected-fixture-names)

(def p13-tooling-diagnostic-ids
  (uniform.tooling/native-diagnostic-ids p13-tooling-diagnostics-by-document p13-tooling-documents))

(def p13-tooling-override-diagnostics
  (uniform.tooling/native-override-diagnostics p13-tooling-diagnostic-ids))

(def p13-tooling-artifact-keys
  uniform.tooling/native-artifact-keys)

(def p13-tooling-document-summaries
  uniform.tooling/native-document-summaries)

(defn p13-document-number
  [document]
  (uniform.tooling/native-document-number document))

(defn p13-task-id
  [document]
  (uniform.tooling/native-task-id {:document-number (fn [] p13-document-number)} document))

(defn p13-tooling-source-overrides
  [module]
  (uniform.tooling/native-source-overrides module))

(defn p13-tooling-diagnostic-document
  [diagnostic-id]
  (uniform.tooling/native-diagnostic-document {:diagnostics-by-document (fn [] p13-tooling-diagnostics-by-document) :documents (fn [] p13-tooling-documents)} diagnostic-id))

(defn p13-tooling-fail!
  [id source-path subject extra]
  (uniform.tooling/native-fail! {:transport-fail (fn [] fail!) :task-id (fn [] p13-task-id) :diagnostic-document (fn [] p13-tooling-diagnostic-document) :source-span (fn [] source-span)} id source-path subject extra))

(defn p13-tooling-validate-source-overrides!
  [source-path overrides]
  (uniform.tooling/native-validate-source-overrides! {:diagnostic-document (fn [] p13-tooling-diagnostic-document) :fail (fn [] p13-tooling-fail!) :override-diagnostics (fn [] p13-tooling-override-diagnostics)} source-path overrides))