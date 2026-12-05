(doseq [temporary '[__uniform_bootstrap_closed_core_literal_quote_and_local
                    __uniform_bootstrap_closed_core_builtin_call
                    __uniform_bootstrap_closed_core_println_effect
                    __uniform_bootstrap_closed_core_sequence_and_control]]
  (ns-unmap (the-ns 'uniform.bootstrap) temporary))
