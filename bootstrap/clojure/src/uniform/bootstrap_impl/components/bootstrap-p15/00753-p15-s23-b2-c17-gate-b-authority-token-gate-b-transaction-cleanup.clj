(doseq [temporary '[__uniform_bootstrap_gate_b_transaction_phase_01
                    __uniform_bootstrap_gate_b_transaction_phase_02
                    __uniform_bootstrap_gate_b_transaction_phase_03
                    __uniform_bootstrap_gate_b_transaction_validation
                    __uniform_bootstrap_gate_b_transaction_result]]
  (ns-unmap (the-ns 'uniform.bootstrap) temporary))
