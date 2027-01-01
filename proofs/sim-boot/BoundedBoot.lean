import RetiredBoot
import RetryTrace

/-! Ordered command projection while memory undergoes internal retries.
One protected snapshot per entry. No service or fault pin is added to
the P7 command. Publication here means returning a scalar word, not
performing a device action. -/
namespace SimBoot.Lowering
open UniformECC UniformECC.Retire

structure Call where
  tree : Tree
  pins : Plan Pins
  faults : Nat → Nat → Fault
  sends : List Cut
  clears : List Cut

def Call.expected (c : Call) := (c.tree.eval c.pins.reference).word

/-- The prefix of retry attempts may include lost replies, late
duplicates and staged cancellations. Each list ends with delivery. -/
def exchange (epoch serial : Nat) (c : Call) : Option (Nat × Nat) := do
  let q : Request Unit := ⟨epoch,serial+1,()⟩
  let issue := authorize c.tree c.pins c.faults
  let x := attempts issue q ⟨serial,epoch,serial,none,true⟩ c.sends
  let word ← x.2.2
  let s := acks x.2.1 q c.clears
  if s.live && s.pending.isNone && s.heap == s.high then
    some (s.high,word)
  else none

theorem delivered_once (epoch serial : Nat) (c : Call) (room : serial < limit)
    (good : c.pins.valid c.faults 0) :
    exchange epoch serial c = some (serial+1,c.expected) := by
  have ok : authorize c.tree c.pins c.faults serial () = some (serial+1,c.expected) := by
    rw [authorize,(exact_result c.tree c.pins c.faults good).1]
    rfl
  obtain ⟨_,reply,cleared,_⟩ := complete (authorize c.tree c.pins c.faults)
    ⟨epoch,serial+1,()⟩ ⟨serial,epoch,serial,none,true⟩ rfl rfl rfl room rfl ok c.sends c.clears
  simp [exchange,reply,cleared]

def commands (epoch serial : Nat) : List Call → List Nat
  | [] => []
  | c :: cs =>
    match exchange epoch serial c with
    | none => []
    | some (next,word) => word :: commands epoch next cs

theorem ordered (epoch serial : Nat) (calls : List Call)
    (room : serial+calls.length ≤ limit)
    (good : ∀ c ∈ calls, c.pins.valid c.faults 0) :
    commands epoch serial calls = calls.map Call.expected := by
  induction calls generalizing serial with
  | nil => rfl
  | cons c cs ih =>
    simp only [List.length_cons] at room
    rw [commands,delivered_once epoch serial c (by omega) (good c (by simp))]
    simp only [List.map_cons,List.cons.injEq,true_and]
    exact ih _ (by omega) (fun x h => good x (by simp [h]))

/-- A fatal read at this entry cannot select a command, even on retry.
Suppress the entire remaining suffix until a separate cold launch. -/
theorem no_suffix (epoch serial : Nat) (c : Call) (rest : List Call)
    (bad : ¬ c.pins.valid c.faults 0) :
    commands epoch serial (c::rest) = [] := by
  let issue := authorize c.tree c.pins c.faults
  let q : Request Unit := ⟨epoch,serial+1,()⟩
  have absent (n : Nat) : issue n () = none := by
    simp [issue,authorize,withheld c.tree c.pins c.faults bad]
  have missing (cuts : List Cut) (s : State Nat Unit Nat) (free : s.pending = none) :
      (attempts issue q s cuts).2.2 = none := by
    induction cuts generalizing s with
    | nil =>
      simp only [attempts,submit,q,free,absent]
      repeat' first | rfl | split
    | cons cut cuts ih =>
      rw [attempts]
      apply ih
      simp only [submit,q,free,absent]
      repeat' first | exact free | rfl | split
  rw [commands]
  have closed : exchange epoch serial c = none := by
    simp only [exchange]
    rw [missing c.sends ⟨serial,epoch,serial,none,true⟩ rfl]
    rfl
  rw [closed]

end SimBoot.Lowering
