import Std

namespace Uniform.ReaderConditionals.MatrixCorrespondence

universe u v w

variable {Target : Type u} {Configuration : Type v} {Signature : Type w}
variable [DecidableEq Target]

/-- The production loop replaces the selected target's representative and
    retains every other target representative. -/
def replaceTarget (targetOf : Configuration → Target)
    (representatives : List Configuration) (candidate : Configuration) :
    List Configuration :=
  representatives.map fun representative =>
    if targetOf representative = targetOf candidate then candidate else representative

theorem candidate_mem_replaceTarget
    (targetOf : Configuration → Target)
    (representatives : List Configuration) (candidate : Configuration)
    (hasRepresentative : ∃ representative ∈ representatives,
      targetOf representative = targetOf candidate) :
    candidate ∈ replaceTarget targetOf representatives candidate := by
  obtain ⟨representative, inRepresentatives, sameTarget⟩ := hasRepresentative
  unfold replaceTarget
  apply List.mem_map.mpr
  exact ⟨representative, inRepresentatives, by simp [sameTarget]⟩

/-- If the base target comparison succeeds and every non-representative row
    succeeds after replacing its target's representative, every row has the
    same signature as the base result. The hypotheses are the exact finite
    loop obligations emitted by `portable-evidence!`. -/
theorem representative_replacement_sound
    (equivalent : Signature → Signature → Prop)
    (targetOf : Configuration → Target)
    (signatureOf : Configuration → Signature)
    (compare : List Configuration → Option Signature)
    (compare_sound : ∀ candidates expected,
      compare candidates = some expected →
        ∀ candidate ∈ candidates, equivalent (signatureOf candidate) expected)
    (rows representatives extras : List Configuration)
    (baseline : Signature)
    (baseAccepted : compare representatives = some baseline)
    (replacementsAccepted : ∀ candidate ∈ extras,
      compare (replaceTarget targetOf representatives candidate) = some baseline)
    (rowsCovered : ∀ candidate ∈ rows,
      candidate ∈ representatives ∨ candidate ∈ extras)
    (representativesCoverExtras : ∀ candidate ∈ extras,
      ∃ representative ∈ representatives,
        targetOf representative = targetOf candidate) :
    ∀ candidate ∈ rows, equivalent (signatureOf candidate) baseline := by
  intro candidate inRows
  rcases rowsCovered candidate inRows with inRepresentatives | inExtras
  · exact compare_sound representatives baseline baseAccepted candidate inRepresentatives
  · have replacementAccepted := replacementsAccepted candidate inExtras
    have inReplacement := candidate_mem_replaceTarget targetOf representatives candidate
      (representativesCoverExtras candidate inExtras)
    exact compare_sound (replaceTarget targetOf representatives candidate) baseline
      replacementAccepted candidate inReplacement

end Uniform.ReaderConditionals.MatrixCorrespondence
