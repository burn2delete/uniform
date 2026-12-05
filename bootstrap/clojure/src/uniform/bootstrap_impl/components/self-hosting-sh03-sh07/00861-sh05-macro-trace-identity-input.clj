

(defn
 sh05-macro-trace-identity-input
 [trace]
 (uniform.macro/trace-identity-input
  trace
  ^{:line 148, :column 101}
  (macro-stage-operations)))

(defn
 sh05-macro-trace-id
 [source-path trace]
 (uniform.macro/trace-id
  source-path
  trace
  ^{:line 148, :column 101}
  (macro-stage-operations)))

(defn
 sh05-macro-envelope-summary
 [artifact]
 (uniform.macro/envelope-summary
  artifact
  ^{:line 148, :column 101}
  (macro-stage-operations)))

(defn
 sh05-macro-uniform-verifier-report
 ([source-path boundary]
  (uniform.macro/replay-report
   source-path
   boundary
   ^{:line 148, :column 101}
   (macro-stage-operations)))
 ([source-path boundary invocation]
  (uniform.macro/replay-report
   source-path
   boundary
   invocation
   ^{:line 148, :column 101}
   (macro-stage-operations)))
 ([source-path boundary invocation source-mode]
  (uniform.macro/replay-report
   source-path
   boundary
   invocation
   source-mode
   ^{:line 148, :column 101}
   (macro-stage-operations))))
