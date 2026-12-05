

(defn b11-document-validate-source-overrides!
  [source-path overrides]
  (uniform.backend.query/validate-source-overrides!
   source-path overrides
   {:override-diagnostics (fn [] b11-document-override-diagnostics)
    :failure-operation (fn [] b11-document-fail!)}))

(def b11-document-sql-statement
  uniform.backend.query/sql-statement)

(def b11-document-migration-sql
  uniform.backend.query/migration-sql)

(def b11-document-result-adapter-fixture
  uniform.backend.query/result-adapter-fixture)

(defn b11-document-sql-structurally-valid?
  [text]
  (uniform.backend.query/sql-structurally-valid? text))

(defn b11-document-result-adapter-structurally-valid?
  [text]
  (uniform.backend.query/result-adapter-structurally-valid? text))

(defn b11-document-diagnostic-stream
  [source-path input-id]
  (uniform.backend.query/diagnostic-stream
   source-path input-id
   {:source-span (fn [path index] (source-span path index))
    :diagnostic-ids (fn [] b11-document-diagnostic-ids)
    :query-id (fn [id] (b11-document-query-id id))
    :missing-policy (fn [id] (b11-document-missing-policy id))}))
