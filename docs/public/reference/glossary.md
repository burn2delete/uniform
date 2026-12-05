# Gravity Glossary

These distinctions are central to reading and writing Gravity programs.

## Profile

A compile-time contract for legal forms, effects, capabilities, memory
behavior, runtime assumptions, unsafe rules, and target lowerings.

Examples include `:core`, `:hosted`, `:native`, `:kernel`, `:distributed`,
`:ai`, and `:meta`.

A profile is not a target.

## Target

The artifact family or backend environment requested from legal source, such
as JVM, JavaScript, Wasm, C, LLVM, HDL, a workflow graph, or an AI manifest.

A target decides where code is emitted. It cannot legalize behavior rejected
by the active profile.

## Backend

A compiler component that lowers verified MIR or a domain IR into a target
artifact.

A backend is not a runtime.

## Runtime

Execution support selected for a profile/target pair. Gravity defines several
runtime families, including no-runtime artifacts, minimal native support,
managed-host integration, distributed execution, AI execution, and
interactive tooling.

## Effect

A semantic action visible to analysis and policy, such as output, filesystem
access, networking, allocation, raw memory, a model call, or a tool call.

An effect says what code does. It does not grant authority.

## Capability

Authority granted to perform an effect in a package, build, deployment,
runtime, or tool context.

Code may declare an effect and still be rejected because the required
capability is missing.

## Safety Mode

A namespace, package, function, or artifact policy such as `:safe`,
`:safe-optimized`, or `:audited-unsafe`.

Safe means the operation does not rely on undefined behavior under Gravity's
safety model. It does not mean that application logic is correct.

## Unsafe Island

An explicit region whose reason, preconditions, postconditions, effects,
capabilities, invariants, ownership, review state, and safe boundary are
recorded in an audit artifact.

Unsafe behavior is allowed only when it is visible and contained by the owning
contract.

## Artifact

A typed output with identity and provenance, such as a binary, module, schema,
workflow graph, proof certificate, diagnostic bundle, benchmark report, SBOM,
or documentation bundle.

An artifact is more than the file that stores it.

## Provenance

Links explaining which source, compiler, package graph, profile, target,
effects, capabilities, policies, and compiler passes produced an artifact.

## Syntax Object

A source form plus its location, namespace context, metadata, hygiene context,
compile phase, profile context, and generated-origin chain.

Macros transform syntax objects rather than performing text substitution.

## Gravity MIR

Gravity's target-independent, typed, effect-annotated, profile-valid
intermediate representation for optimization, verification, and lowering.

## Domain IR

A specialized representation anchored to typed core or MIR, such as EFIR,
schema IR, workflow IR, AI IR, query IR, hardware IR, or GPU IR.

## Bootstrap-Hosted

A command or artifact that still depends on the seed implementation boundary.
The current public `gravity` command reports this state explicitly.

Bootstrap-hosted is not the same as self-hosted or seedless.
