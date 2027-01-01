import ProtectedBoot
import Retirement

/-! A single invocation owns its sequence until the caller accepts its
lowered word. A replay of the internal result must never be interpreted
as another command. The counter observes authorizations, not device I/O. -/
namespace SimBoot.Lowering
open UniformECC UniformECC.Retire

def authorize (t : Tree) (pins : Plan Pins) (fs : Nat → Nat → Fault)
    (issued : Nat) (_ : Unit) :=
  (publish t pins fs).map fun word => (issued+1,word)

theorem lost_reply (t : Tree) (pins : Plan Pins) (fs : Nat → Nat → Fault)
    (ok : pins.valid fs 0) (issued epoch serial : Nat) (fits : serial < limit)
    (later : Nat → Unit → Option (Nat × Nat)) :
    let s : State Nat Unit Nat := ⟨issued,epoch,serial,none,true⟩
    let r : Request Unit := ⟨epoch,serial+1,()⟩
    let original := submit (authorize t pins fs) s r .lost
    let again := submit later original.state r .delivered
    let done := acknowledge again.state r .delivered
    original.commit = some r.number ∧ original.reply = none ∧
    again.commit = none ∧ again.reply = some (t.eval pins.reference).word ∧
    done.state.heap = issued+1 ∧
    (submit later done.state r .delivered).reply = none ∧
    t.visited pins.reference ≤ t.tests := by
  obtain ⟨out,bound⟩ := exact_result t pins fs ok
  have h : authorize t pins fs issued () = some (issued+1,(t.eval pins.reference).word) := by
    rw [authorize,out]
    rfl
  obtain ⟨a,b,c,d,e⟩ := recover (authorize t pins fs)
    ⟨issued,epoch,serial,none,true⟩ ⟨epoch,serial+1,()⟩ rfl rfl rfl fits rfl h later
  refine ⟨a,b,congrArg Result.commit c,congrArg Result.reply c,?_,?_,bound⟩
  · exact congrArg State.heap d
  · exact congrArg Result.reply (e .delivered)

theorem fatal_snapshot (t : Tree) (pins : Plan Pins) (fs : Nat → Nat → Fault)
    (bad : ¬pins.valid fs 0) (issued epoch serial : Nat) (fits : serial < limit) :
    let s : State Nat Unit Nat := ⟨issued,epoch,serial,none,true⟩
    submit (authorize t pins fs) s ⟨epoch,serial+1,()⟩ .delivered = withdraw s := by
  refine failed (authorize t pins fs) ⟨issued,epoch,serial,none,true⟩
    ⟨epoch,serial+1,()⟩ rfl rfl rfl fits rfl ?_
  simp [authorize,withheld t pins fs bad]

end SimBoot.Lowering
