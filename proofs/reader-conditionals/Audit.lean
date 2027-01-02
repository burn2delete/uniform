import Lean
import Implementation

open Lean in
run_cmd do
  let env ← getEnv
  let allowed := [``propext, ``Classical.choice, ``Quot.sound]
  let mut required := [
    ``Uniform.ReaderConditionals.Grammar.changed_is_miss,
    ``Uniform.ReaderConditionals.Grammar.identity_change_is_miss,
    ``Uniform.ReaderConditionals.Grammar.unstable_is_discarded,
    ``Uniform.ReaderConditionals.Grammar.hit_checks_validation,
    ``Uniform.ReaderConditionals.Grammar.bypass_discards,
    ``Uniform.ReaderConditionals.Grammar.failure_discards,
    ``Uniform.ReaderConditionals.Grammar.reuses_exact_extraction,
    ``Uniform.ReaderConditionals.Grammar.step_eq_fresh,
    ``Uniform.ReaderConditionals.Grammar.step_preserves,
    ``Uniform.ReaderConditionals.Grammar.trace_eq_fresh,
    ``Uniform.ReaderConditionals.Grammar.separate_invocations,
    ``Uniform.ReaderConditionals.Receipt.verifyReceipt_sound,
    ``Uniform.ReaderConditionals.Receipt.accepted_tree_matches_model_eq,
    ``Uniform.ReaderConditionals.Receipt.authorityReceiptMatches_sound,
    ``Uniform.ReaderConditionals.Receipt.verifyAcceptedInput_sound,
    ``Uniform.ReaderConditionals.Receipt.acceptedInputModel_admitted,
    ``Uniform.ReaderConditionals.Receipt.verified_receipt_has_valid_destination,
    ``Uniform.ReaderConditionals.Receipt.verified_receipt_preserves_manual_authority,
    ``Uniform.ReaderConditionals.Receipt.verified_receipt_matches_manual_compilation,
    ``Uniform.ReaderConditionals.Receipt.verifyAcceptedInput_agreement,
    ``Uniform.ReaderConditionals.Receipt.receiptMatches_unique,
    ``Uniform.ReaderConditionals.Receipt.verifyActiveC2Diagnostic_sound,
    ``Uniform.ReaderConditionals.Receipt.noMatchContext_sound,
    ``Uniform.ReaderConditionals.Receipt.missingVersionContext_sound,
    ``Uniform.ReaderConditionals.Receipt.verifyRejectedReceipt_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.candidate_mem_replaceTarget,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.representative_replacement_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.productionMatrixCheck_flag,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.modelCompare_some_iff,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.productionMatrixCheck_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.verifyJson_accepted,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.verifyJson_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.productionMatrixCheck_indexed,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.verifyJson_indexed_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.modelCompare_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.productionReplacementSequenceSound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.replacementChecks_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.splitRepresentatives_partition,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.splitExtras_have_representative,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.productionMatrixCheck_replacements_sound,
    ``Uniform.ReaderConditionals.MatrixCorrespondence.Runner.verifyJson_replacements_sound,
    ``Uniform.ReaderConditionals.VersionRefinement.normalizePart_value,
    ``Uniform.ReaderConditionals.VersionRefinement.normalizePart_canonical,
    ``Uniform.ReaderConditionals.VersionRefinement.compareDigitsLex_value,
    ``Uniform.ReaderConditionals.VersionRefinement.compareDecimalPart_value,
    ``Uniform.ReaderConditionals.VersionRefinement.comparePartsPadded_normalize,
    ``Uniform.ReaderConditionals.VersionRefinement.normalizeComponents_value,
    ``Uniform.ReaderConditionals.VersionRefinement.compareComponent_normalized,
    ``Uniform.ReaderConditionals.VersionRefinement.compareDecoded_value,
    ``Uniform.ReaderConditionals.VersionRefinement.compareNormalizedComponents_refines_Version,
    ``Uniform.ReaderConditionals.VersionRefinement.decodeDigit_value,
    ``Uniform.ReaderConditionals.VersionRefinement.decodePart_value,
    ``Uniform.ReaderConditionals.VersionRefinement.decodeVersion_value,
    ``Uniform.ReaderConditionals.VersionRefinement.parseVersionName_decimal,
    ``Uniform.ReaderConditionals.VersionRefinement.compareDecimalVersions_refines_parser,
    ``Uniform.ReaderConditionals.ApiIndex.buildIndex_represents,
    ``Uniform.ReaderConditionals.ApiIndex.buildIndex_rejects_duplicate_keys,
    ``Uniform.ReaderConditionals.ApiIndex.buildIndex_implies_publicApiWellFormed,
    ``Uniform.ReaderConditionals.ApiIndex.indexedTablesEquivalent_implies_publicApiEquivalent,
    ``Uniform.ReaderConditionals.ApiIndex.buildIndex_exists_iff_publicApiWellFormed,
    ``Uniform.ReaderConditionals.ApiIndex.indexedTablesEquivalent_iff_publicApiEquivalent,
    ``Uniform.ReaderConditionals.ApiIndex.compareIndexedExports_iff,
    ``Uniform.ReaderConditionals.ApiIndex.indexed_set_order_is_publicly_equivalent,
    ``Uniform.ReaderConditionals.ApiIndex.duplicate_name_arity_index_is_rejected,
    ``Uniform.ReaderConditionals.VersionReceipt.accepted_sound,
    ``Uniform.ReaderConditionals.VersionReceipt.rejection_iff]
  let requiredCount := required.length
  let audited := [`Receipt, `Grammar, `ReplacementSound, `ApiIndex, `MatrixReceipt,
    `VersionRefinement, `VersionReceipt, `Implementation]
  let mut modules := 0
  let mut count := 0
  let mut used := #[]
  for name in env.header.moduleNames, data in env.header.moduleData do
    unless audited.contains name do continue
    modules := modules + 1
    for info in data.constants do
      count := count + 1
      if info.isTheorem then required := required.erase info.name
      for dependency in ← collectAxioms info.name do
        unless allowed.contains dependency do
          throwError m!"unapproved assumption {dependency} in {info.name}"
        if !used.contains dependency then used := used.push dependency
  unless modules == audited.length do throwError m!"missing implementation module in {audited}"
  unless required.isEmpty do throwError m!"missing implementation theorems {required}"
  IO.println s!"AUDIT {modules} modules, {requiredCount} required theorems, {count} declarations"
  IO.println s!"AXIOMS {String.intercalate " " ((used.map toString).qsort (· < ·)).toList}"
