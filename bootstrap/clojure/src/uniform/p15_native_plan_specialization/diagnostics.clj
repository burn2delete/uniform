(ns uniform.p15-native-plan-specialization.diagnostics)

(defn fail!
  [id message source-path facts]
  (throw
   (ex-info message
            (merge {:id id
                    :diagnostic id
                    :severity :error
                    :stage :p15-native-plan-specialization
                    :source-path (or source-path "packet:unknown")
                    :target :c
                    :profile :native
                    :fallback-status :rejected
                    :public-command-route? false
                    :self-hosted? false
                    :release-ready? false
                    :compiler-authored-in-uniform? false
                    :provider-authored-in-uniform? false}
                   facts))))

(defn authentication-fail!
  [source-path message facts]
  (fail! "P15NS001" message source-path
         (merge {:diagnostic-family :authenticated-packet-context
                 :remediation :supply_exact_authenticated_stage2_packet_context}
                facts)))

(defn unsupported-fail!
  [source-path message facts]
  (fail! "P15NS002" message source-path
         (merge {:diagnostic-family :unsupported-native-plan-specialization
                 :remediation :restrict_to_public_runtime_derived_c_subset}
                facts)))

(defn helper-contract-fail!
  [source-path message facts]
  (fail! "P15GCE001" message source-path
         (merge {:diagnostic-family :uniform-c-emitter-helper-contract
                 :remediation :restore_the_pinned_uniform_c_emitter_helper}
                facts)))

(defn helper-rejected-fail!
  [source-path message facts]
  (fail! "P15GCE002" message source-path
         (merge {:diagnostic-family :uniform-c-emitter-authenticated-subset
                 :remediation :restrict_to_printable_ascii_string_println_and_str}
                facts)))
