/- Invocation-local grammar reuse for the hosted compatibility reader.

The snapshot is resolved and reread before each step. Policy names the
default loader, decoder, reader and validator. An interposed or authenticated
read supplies its own result via bypass. Neither a program nor a receipt
occurs in the state. Extraction is deterministic only for eligible snapshots.
The correspondence runner and loader tests check the concrete premises. -/

namespace Uniform.ReaderConditionals.Grammar

structure Snapshot where
  logical : String
  canonical : String
  bytes : List UInt8
  policy : Nat
  deriving DecidableEq

variable {Table Error Input Observation : Type}

structure Entry (Table : Type) where
  source : Snapshot
  table : Table

abbrev Slot (Table : Type) := Option (Entry Table)

inductive Request (Error Table : Type) where
  | owned (source : Snapshot)
  | unavailable (error : Error)
  | bypass (result : Except Error Table)

structure Owner (Error Table : Type) where
  extract : Snapshot → Except Error Table
  validate : Snapshot → Table → Option Error
  stable : Snapshot → Table → Bool

def Valid (o : Owner Error Table) : Slot Table → Prop
  | none => True
  | some e => o.extract e.source = .ok e.table ∧
              o.validate e.source e.table = none ∧ o.stable e.source e.table = true

def load (o : Owner Error Table) (slot : Slot Table) (s : Snapshot) : Except Error Table :=
  match slot with
  | none => o.extract s
  | some e => if e.source = s then .ok e.table else o.extract s

def checked (o : Owner Error Table) (s : Snapshot) :
    Except Error Table → Except Error Table × Slot Table
  | .error error => (.error error, none)
  | .ok t =>
    match o.validate s t with
    | some error => (.error error, none)
    | none => (.ok t, if o.stable s t then some ⟨s, t⟩ else none)

def step (o : Owner Error Table) (slot : Slot Table) :
    Request Error Table → Except Error Table × Slot Table
  | .unavailable e => (.error e, none)
  | .bypass r => (r, none)
  | .owned s => checked o s (load o slot s)

theorem changed_is_miss (o : Owner Error Table) (e : Entry Table) (s : Snapshot)
    (changed : e.source ≠ s) : load o (some e) s = o.extract s := by
  simp [load, changed]

theorem identity_change_is_miss (o : Owner Error Table) (e : Entry Table) (s : Snapshot)
    (changed : e.source.logical ≠ s.logical ∨ e.source.canonical ≠ s.canonical ∨
               e.source.bytes ≠ s.bytes ∨ e.source.policy ≠ s.policy) :
    load o (some e) s = o.extract s := by
  apply changed_is_miss
  intro h
  simp [h] at changed

theorem unstable_is_discarded (o : Owner Error Table) (s : Snapshot) (t : Table)
    (h : o.stable s t = false) : (checked o s (.ok t)).2 = none := by
  cases v : o.validate s t <;> simp [checked, v, h]

theorem hit_checks_validation (o : Owner Error Table) (e : Entry Table) :
    step o (some e) (.owned e.source) = checked o e.source (.ok e.table) := by
  simp [step, load]

theorem bypass_discards (o : Owner Error Table) (slot : Slot Table) (r : Except Error Table) :
    step o slot (.bypass r) = (r, none) := rfl

theorem failure_discards (o : Owner Error Table) (slot : Slot Table) (q : Request Error Table)
    (err : Error) (h : (step o slot q).1 = .error err) : (step o slot q).2 = none := by
  cases q with
  | unavailable | bypass => rfl
  | owned s =>
    cases ex : load o slot s with
    | error => simp [step, ex, checked]
    | ok t =>
      cases v : o.validate s t with
      | some => simp [step, ex, checked, v]
      | none => simp [step, ex, checked, v] at h

theorem reuses_exact_extraction (o : Owner Error Table) (slot : Slot Table) (s : Snapshot)
    (ok : Valid o slot) : load o slot s = o.extract s := by
  cases slot with
  | none => rfl
  | some e =>
    by_cases eq : e.source = s
    · subst s
      simp [load, ok.1]
    · exact changed_is_miss o e s eq

theorem step_eq_fresh (o : Owner Error Table) (slot : Slot Table)
    (q : Request Error Table) (ok : Valid o slot) : step o slot q = step o none q := by
  cases q with
  | unavailable | bypass => rfl
  | owned s =>
    rw [step, step, reuses_exact_extraction o slot s ok]
    rfl

theorem step_preserves (o : Owner Error Table) (slot : Slot Table)
    (q : Request Error Table) (ok : Valid o slot) : Valid o (step o slot q).2 := by
  rw [step_eq_fresh o slot q ok]
  cases q with
  | unavailable | bypass => trivial
  | owned s =>
    simp only [step, load]
    cases ex : o.extract s with
    | error => trivial
    | ok t =>
      cases v : o.validate s t <;> cases st : o.stable s t <;>
        simp [checked, v, st, Valid, ex]

-- Each input can have a different source, destination, owner and authority.
-- Observe the whole outcome through an arbitrary downstream reader.
def run (o : Owner Error Table) (request : Input → Request Error Table)
    (observe : Input → Except Error Table → Observation) :
    Slot Table → List Input → List Observation
  | _, [] => []
  | slot, i :: rest =>
    let next := step o slot (request i)
    observe i next.1 :: run o request observe next.2 rest

theorem trace_eq_fresh (o : Owner Error Table) (request : Input → Request Error Table)
    (observe : Input → Except Error Table → Observation) (xs : List Input)
    (slot : Slot Table) (ok : Valid o slot) :
    run o request observe slot xs =
      xs.map (fun i => observe i (step o none (request i)).1) := by
  induction xs generalizing slot with
  | nil => rfl
  | cons i rest ih =>
    rw [run, List.map_cons]
    dsimp only
    rw [ih _ (step_preserves o slot (request i) ok), step_eq_fresh o slot (request i) ok]

def invoke (o : Owner Error Table) (request : Input → Request Error Table)
    (observe : Input → Except Error Table → Observation) (xs : List Input) :=
  run o request observe none xs

theorem separate_invocations (o : Owner Error Table) (request : Input → Request Error Table)
    (observe : Input → Except Error Table → Observation) (xs ys : List Input) :
    invoke o request observe (xs ++ ys) =
      invoke o request observe xs ++ invoke o request observe ys := by
  simp only [invoke, trace_eq_fresh o request observe _ none (by trivial), List.map_append]

end Uniform.ReaderConditionals.Grammar
