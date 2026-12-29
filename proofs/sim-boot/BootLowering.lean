import BootSpec

/- A model of the finite, call-free projection used by uniform.compiler.sim-boot.
   Only nonnegative I64 equality and two Boolean inputs reach the branches. -/
namespace SimBoot.Lowering

inductive Port where
  | pc | octet | epoch | generation | eventEpoch | eventGeneration
  deriving Repr

def Port.read (p : Pins) : Port → Nat
  | .pc => p.pc
  | .octet => p.octet
  | .epoch => p.epoch
  | .generation => p.generation
  | .eventEpoch => p.eventEpoch
  | .eventGeneration => p.eventGeneration

def Port.name : Port → String
  | .pc => "pc"
  | .octet => "octet"
  | .epoch => "epoch"
  | .generation => "generation"
  | .eventEpoch => "eventEpoch"
  | .eventGeneration => "eventGeneration"

inductive Operand where
  | port (x : Port)
  | lit (n : Nat)
  deriving Repr

def Operand.read (p : Pins) : Operand → Nat
  | .port x => x.read p
  | .lit n => n

def Operand.render : Operand → String
  | .port x => x.name
  | .lit n => toString n

inductive Guard where
  | ready | pending
  | eq (x y : Operand)
  deriving Repr

def Guard.test (p : Pins) : Guard → Bool
  | .ready => p.ready
  | .pending => p.pending
  | .eq x y => x.read p == y.read p

def Guard.render : Guard → String
  | .ready => "ready"
  | .pending => "pending"
  | .eq x y => "(= " ++ x.render ++ " " ++ y.render ++ ")"

inductive Tree where
  | branch (g : Guard) (yes no : Tree)
  | send
  | command (c : Command)
  deriving Repr

def Tree.eval (p : Pins) : Tree → Command
  | .branch g l r => if g.test p then l.eval p else r.eval p
  | .send => .write p.octet
  | .command c => c

def Tree.tests : Tree → Nat
  | .branch _ l r => 1 + max l.tests r.tests
  | _ => 0

def Tree.visited (p : Pins) : Tree → Nat
  | .branch g l r => 1 + if g.test p then l.visited p else r.visited p
  | _ => 0

theorem branch_bound (t : Tree) (p : Pins) : t.visited p ≤ t.tests := by
  induction t with
  | branch g l r hl hr =>
    simp only [Tree.visited, Tree.tests]
    split <;> omega
  | _ => exact Nat.le_refl 0

/-- Scalar projection, with no device instructions or implicit effects. -/
inductive Scalar where
  | ite (g : Guard) (yes no : Scalar)
  | result (x : Operand)

def Scalar.run (p : Pins) : Scalar → Nat
  | .ite g l r => if g.test p then l.run p else r.run p
  | .result x => x.read p

def Scalar.render : Scalar → String
  | .ite g l r => "(if " ++ g.render ++ " " ++ l.render ++ " " ++ r.render ++ ")"
  | .result x => x.render

def Tree.lower : Tree → Scalar
  | .branch g l r => .ite g l.lower r.lower
  | .send => .result (.port .octet)
  | .command c => .result (.lit c.word)

theorem lower_correct (t : Tree) (p : Pins) :
    t.lower.run p = (t.eval p).word := by
  induction t with
  | branch g l r hl hr =>
    simp only [Tree.lower, Tree.eval, Scalar.run, hl, hr]
    split <;> rfl
  | _ => rfl

theorem round_trip (t : Tree) (p : Pins) (ok : (t.eval p).valid) :
    decodeWord (t.lower.run p) = some (t.eval p) := by
  rw [lower_correct, decode_word _ ok]

end SimBoot.Lowering
