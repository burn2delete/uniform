import Lean
import Receipt

open Lean in
run_cmd do
  let env ← getEnv
  let allowed := [``propext, ``Classical.choice, ``Quot.sound]
  let mut required := [
    ``Uniform.ReaderConditionals.Receipt.verifyReceipt_sound,
    ``Uniform.ReaderConditionals.Receipt.accepted_tree_matches_model_eq,
    ``Uniform.ReaderConditionals.Receipt.authorityReceiptMatches_sound,
    ``Uniform.ReaderConditionals.Receipt.verifyAcceptedInput_sound,
    ``Uniform.ReaderConditionals.Receipt.verified_receipt_matches_manual_compilation,
    ``Uniform.ReaderConditionals.Receipt.verifyAcceptedInput_agreement,
    ``Uniform.ReaderConditionals.Receipt.receiptMatches_unique,
    ``Uniform.ReaderConditionals.Receipt.verifyActiveC2Diagnostic_sound,
    ``Uniform.ReaderConditionals.Receipt.noMatchContext_sound,
    ``Uniform.ReaderConditionals.Receipt.missingVersionContext_sound,
    ``Uniform.ReaderConditionals.Receipt.verifyRejectedReceipt_sound]
  let mut count := 0
  let mut used := #[]
  for name in env.header.moduleNames, data in env.header.moduleData do
    unless name == `Receipt do continue
    for info in data.constants do
      count := count + 1
      if info.isTheorem then required := required.erase info.name
      for dependency in ← collectAxioms info.name do
        unless allowed.contains dependency do
          throwError m!"unapproved assumption {dependency} in {info.name}"
        if !used.contains dependency then used := used.push dependency
  unless required.isEmpty do throwError m!"missing receipt theorems {required}"
  IO.println s!"AUDIT Receipt {count} declarations"
  IO.println s!"AXIOMS {String.intercalate " " ((used.map toString).qsort (· < ·)).toList}"
