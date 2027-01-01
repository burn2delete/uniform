(defn p15-s23-closed-runtime-packet-authentic?
  "Authenticate a packet against source bytes supplied by its trusted caller.\n\n  Packet-local hashes only prove internal consistency, so the one-argument\n  form fails closed.  The context form independently recompiles the trusted\n  source with the pinned Uniform emitter and reloads the pinned Uniform runtime\n  before it validates identities or performs the verification replay."
  ([packet] false)
  ([packet context]
    (try
      (let [state (hash-map 'packet packet 'context context)
            state (__uniform_bootstrap_packet_authentic_bounded_ingress_phase_01 state)
            state (__uniform_bootstrap_packet_authentic_bounded_ingress_phase_02
                    state)]
        (if-not (__uniform_bootstrap_packet_authentic_trusted_rebuild_preflight state)
          false
          (let [state state
                state (__uniform_bootstrap_packet_authentic_trusted_rebuild_phase_01
                        state)]
            (if-not (__uniform_bootstrap_packet_authentic_source_and_rule_trust state)
              false
              (let [state state
                    state (__uniform_bootstrap_packet_authentic_verification_replay_phase_01
                            state)]
                (and
                  (__uniform_bootstrap_packet_authentic_schema_hash_cross_links_01
                    state)))))))
      (catch StackOverflowError _ false)
      (catch Exception _ false))))

(defn- rebuild-current-runtime-development-packet
  "Rebuild under the caller's destination and support matrix. A supplied
   packet or manifest never determines the replay request."
  [source-path source-text target]
  (let [validate-plan!
        (fn [candidate]
          (case target
            :c (do
                 (c-backend-validate-plan! source-path target candidate)
                 (c-backend-validate-runtime-plan! source-path target candidate))
            :js-ts (js-ts-backend-validate-plan! source-path candidate)
            :jvm (jvm-backend-validate-plan! source-path candidate)))]
    (reader-conditionals/with-fresh-receipts
      #(stage2-runtime-derived-current-runtime-development-packet
        source-path source-text target {:validate-plan! validate-plan!}))))

(defn current-runtime-development-packet-authenticated-reference
  "Return an independently rebuilt current-source packet only when it exactly
  matches the supplied packet. The returned packet can serve as an internal
  reference for the remainder of this compilation invocation."
  [packet context]
  (try
    (and
     (= :passed (:status (p15-s23-trusted-carrier-validation
                          context :default-only)))
     (= :passed (:status (p15-s23-trusted-carrier-validation
                          packet :default-only)))
     (map? context)
     (= #{:source-path :source-text :source-content-hash :requested-target}
        (set (keys context)))
     (string? (:source-path context))
     (string? (:source-text context))
     (contains? current-runtime-development-targets (:requested-target context))
     (= :valid (:status (p15-s23-closed-core-utf8-count (:source-text context))))
     (= (:source-content-hash context)
        (str "sha256:" (sha256-hex (:source-text context))))
     (map? packet)
     (= :uniform/current-source-runtime-development-packet (:kind packet))
     (= :complete (:status packet))
     (= :development-unadmitted (:revision-status packet))
     (= :not-checked (:effects packet))
     (true? (:clojure-seed-boundary? packet))
     (false? (:self-hosted? packet))
     (let [source-path (:source-path context)
           source-text (:source-text context)
           target (:requested-target context)
           rebuilt (rebuild-current-runtime-development-packet
                    source-path source-text target)]
       (when (= (c-backend-canonical-value packet)
                (c-backend-canonical-value rebuilt))
         rebuilt)))
    (catch StackOverflowError _ nil)
    (catch Exception _ nil)))

(defn current-runtime-development-packet-authentic?
  "Independently rebuild and replay a current-source development
  packet. This schema is separate from the historical P15 reference packet."
  [packet context]
  (boolean
   (current-runtime-development-packet-authenticated-reference
    packet context)))
