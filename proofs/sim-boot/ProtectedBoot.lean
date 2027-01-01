import BootLowering
import ProtectedRows

/-! Publication after a sequence of protected metadata reads. A failed
read must have no command representation, even if zero is a valid write.
No command, branch or port is added to the boot language. -/
namespace SimBoot.Lowering

open UniformECC

def publish (t : Tree) (snapshot : Plan Pins) (fs : Nat → Nat → Fault) : Option Nat :=
  (snapshot.run fs 0).map t.lower.run

theorem exact_result (t : Tree) (snapshot : Plan Pins) (fs : Nat → Nat → Fault)
    (ok : snapshot.valid fs 0) :
    publish t snapshot fs = some (t.eval snapshot.reference).word ∧
    t.visited snapshot.reference ≤ t.tests := by
  constructor
  · rw [publish,snapshot.succeeds fs 0 ok,Option.map_some,lower_correct]
  · exact branch_bound _ _

theorem delivered (t : Tree) (snapshot : Plan Pins) (fs : Nat → Nat → Fault)
    (ok : snapshot.valid fs 0) (legal : (t.eval snapshot.reference).valid) :
    (publish t snapshot fs).bind decodeWord = some (t.eval snapshot.reference) := by
  rw [(exact_result t snapshot fs ok).1]
  exact decode_word _ legal

theorem withheld (t : Tree) (snapshot : Plan Pins) (fs : Nat → Nat → Fault)
    (stop : ¬snapshot.valid fs 0) : publish t snapshot fs = none := by
  simp [publish,snapshot.aborts fs 0 stop]

end SimBoot.Lowering
