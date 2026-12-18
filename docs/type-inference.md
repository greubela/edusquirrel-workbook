# Type inference on the neutral layer (design)

Status: **design approved** (T1 to T5 agreed); all steps of the [plan](#plan) implemented. Decisions are marked **(T?)** and listed at the end.

Untyped sources (Python without annotations, Snap's variables) must get types before a typed target (Java, Snap's meta
information) can be written, and before binding can tell a conversion of a value to its own type, a whole division or a
variable that changes its type. Today two inferences do this with overlapping rules. This design gives them one place,
one rule set and one way to report what they cannot decide. It builds on [programming conversions](programming-conversions.md)
(converter kinds, `BeExpression` as the single source of truth) and [messages](messages.md) (diagnostics and
consequences, D5, D7).

## Today (before step 1)

| Where | What it types | Runs on |
| --- | --- | --- |
| [`ParsedTypeInference`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/binding/ParsedTypeInference.scala) | Unannotated parameters (from arguments and from uses as typed arguments or arithmetic operands), return types (agreed returned values, else `AnyValue`), fields assigned from parameters. Module variables and locals only as evidence. | The joined `NeutralProgram` of all parts in `ParsedProgramBuilder.bindParts`, for every language, Snap included; rounds until nothing changes, then a fallback round. |
| `SnapVariableTypes` (removed in step 4) with [`SnapValueTypes`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapValueTypes.scala) | Project variables the meta information leaves untyped, from assigned values: numbers make `Numeric`, only truth values `Boolean`, only text `Text`. | Inside Snap's lowering (`SnapToNeutral`): the whole project is lowered again up to four more times (`TypingPasses`), as a value that reads a variable typed in one pass is typed in the next. |
| [`SnapTypeConstraints`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapTypeConstraints.scala) | Checks: a declared `int` takes only whole numbers; a script variable needs one type. | After lowering (`SnapFrontend.lower`); a violation throws, so the whole conversion fails, unplaced and in English. |
| Binder (`ParsedProgramBuilder.assigned`, `SymbolTable.assignVariable`) | A local's type is its first assignment's static `BeExpression` type; a later value of another type becomes `BeExpressionUnsupported("Changing the variable type has no shared form.")`. | Binding, per statement. |

Consumers: the Java writer (`int`/`double`/…, `Object` for `AnyValue`), the Python writer's annotations
(`BeToPython`), Snap's meta information (`BeToSnap.metaInformation`), binding patterns that need types
(`whole-literal-to-decimal-literal`, `conversion-to-own-type-left-out`, `JavaWholeDivision`).

Problems:

1. **Rules exist twice** (against the one-place rule): operator classes (arithmetic, logic), a literal's type, a library
   function's result type, `NeutralType` ↔ `BeDataType` (`SnapValueTypes.neutral` and `ParsedProgramBuilder.dataType`,
   listed as copied blocks in `docs/agentproject/toter-code/kopierte-bloecke.txt`), and "agreeing" evidence.
2. **The rules differ.** The same program types differently by language: `x = 0` then `x = x + 1` makes `x` an
   `Integer` in Python but `Numeric` in Snap (`SnapValueTypes.assigned`: arithmetic is a number), while Snap's new lists
   of whole literals are `Integer` lists (`SnapValueTypes.common`). Whether "every number is a number" is a type or a
   Snap policy is open (the to-do's question).
3. **Typing and lowering are tangled in Snap.** Lowering reads types (script-variable declarations, static class fields,
   `SnapUnsupported` reads text-typed variables), so inference must run inside lowering, which is why the whole project
   is lowered repeatedly.
4. **What inference cannot decide is not reported.** Conflicting evidence silently becomes `AnyValue` (Java `Object`);
   Snap's constraint violations block the conversion without place or `MessageText`, unlike every other error since
   [messages](messages.md) step 1.

## Goal

- **One inference**, run once per program on the neutral layer (after the shared reading patterns, before binding), that
  types every symbol a source leaves untyped: module variables, locals, parameters, results, fields.
- **Declared types are fixed.** The source's annotations, Java's declarations and Snap's meta information are kept and
  checked, never changed.
- **The same rules for every language.** A language's peculiarities are said by its lowering (what its nodes mean),
  not by switches in the inference.
- **Every outcome that matters is a message** in the model of [messages](messages.md): a contradiction is a located
  error, a fallback is a consequence of writing a typed target.
- The binder keeps `BeExpression`'s static types as the truth it checks against; it does not infer.

## Variants

### A: Snap calls `ParsedTypeInference` with a language policy

Snap passes a policy (arithmetic is `Numeric`, numbers widen, …) and gets project-variable types from the same object.

- \+ One object, little code moved.
- − `ParsedTypeInference` is built around function signatures; project variables, script variables and declared-type
  checks would be bolted on.
- − Every Snap difference becomes a policy flag; the policy grows with each language quirk, which is what the
  rules-in-one-place goal wants to avoid.
- − Problem 3 stays: lowering still needs types, so the repeated lowering stays.

### B: one evidence core, two drivers

A shared `TypeEvidence` object holds the rules: a literal's type, an operator's result, a library function's result,
agreeing and widening evidence, the `NeutralType` ↔ `BeDataType` mapping. `ParsedTypeInference` (signatures) and
`SnapVariableTypes` (project variables) become thin drivers that collect evidence and ask the core.

- \+ Removes the duplicated rules (problem 1) step by step, without changing results.
- \+ Small risk: each move is checked by the existing specs.
- − Two drivers stay, so problem 2 is only made visible, not solved; problems 3 and 4 stay.

### C: Snap lowers as written, one inference types everything

Snap's lowering stops inferring: a variable the meta information types is lowered with that hint, every other one is
untyped, exactly as Python's unannotated variables. The one inference (the grown `ParsedTypeInference`) then types all
untyped symbols and checks the declared ones, replacing `SnapVariableTypes`, `SnapTypeConstraints` and the
`TypingPasses` loop.

- \+ Solves all four problems: one rule set, Snap treated like Python, one pass of lowering, one place that reports.
- \+ Snap's meta information becomes what the design of [programming conversions](programming-conversions.md) says it
  is: declared types the source cannot hold, not a cache of inferred ones.
- − The neutral layer must carry module variables uniformly (Snap's project variables as Python's module assignments;
  `SnapProgramLayout` already emits `S.Declare` for them) and the inference must type locals, which the binder now does.
- − The lowering's type-dependent spots must become type-free first: script-variable declarations and static class fields
  take their hint from the inference instead of `SnapValueTypes`, and `SnapUnsupported`'s text check must not need a
  variable's inferred type (for example by deciding it after inference on the neutral layer).
- − Snap results may change where today's Snap rule and the shared rule differ (see T2).

### Recommendation

**C as the target, reached through B** (as the to-do suggests). B's core is what C's single inference uses, so no step is
thrown away; each step is a separate PR that keeps the suite green.

## Design (variant C)

**Evidence.** For each untyped symbol (keyed by scope and name; overloads by arity, as today) the inference collects
typed evidence with its origin (`SourceSpan` of the neutral statement):

| Evidence | Example |
| --- | --- |
| Assigned value | `x = 0`, `set x to 0`, a loop counter's bounds |
| Argument at a call | `draw(3)` types `draw`'s first parameter |
| Use | an operand of arithmetic, an argument of a typed or library function |
| Returned value | `return a + b` |

Expression types come from one function (`TypeEvidence.of`) over the expression's form and the symbols' current types.
Symbols depend on each other through calls and assignments, so the inference iterates over **symbols** (not over the
whole program) until no type changes, then gives every remaining untyped symbol `AnyValue`. Evidence is collected once;
each round only re-evaluates expression types.

**Agreeing.** Unknown evidence is ignored; one type wins; numbers only widen `Integer` → `Numeric`; anything else is a
conflict. A declared type is not voted on: evidence it cannot take is a contradiction.

**Numbers (T2).** One rule for every language: whole literals and integer-preserving operations are `Integer`, true
division and decimals `Numeric`, mixing widens. Snap needs no policy: its lowering already says what its blocks mean
(Snap's division is a true division), and Snap's meta information keeps a type once it is
declared.

**Results** go into the neutral tree as type hints (as today for parameters and results; new for module variables,
locals and fields), so binding, writers and patterns see one answer.

**Messages** (in [messages](messages.md)' model):

| Outcome | Kind | Where it shows |
| --- | --- | --- |
| Evidence contradicts a declared type (`int` given `0.5`) | Error, `Unsupported` with a reason `MessageText`, at the evidence's place | Text underline; switches blocked; Run stops when reached (D7) |
| A variable takes values of different types (`x = 1`, then `x = "a"`) | Error, as above (today's binder message, now located and translated) | as above |
| A symbol falls back to `AnyValue` | No diagnostic of the source (untyped is fine in Python and Snap) | Consequence of switching to Java, as a writing change (D5): "Parameter `a` hat keinen eindeutigen Typ; Java schreibt `Object`" **(T3)** |
| Inferred types that settle | Nothing | — |

**Editors.** Nothing changes in the editor contract ([editor architecture](editor-architecture.md)): the diagnostics
reach the editors through `ProgramAnalysis.diagnostics` and the consequences through `ConversionAnalysis.targets`, both
computed in the worker as today. Showing inferred types in the editor (hover, inlay hints) is possible later from the
same result and is not part of this design.

**Java ↔ Python.** Java → Python keeps every type as an annotation (unchanged). Python → Java uses the inference; with
T2 a Python counter stays `int`. Mixed programs keep inferring over all parts together (`bindParts`), so a Java caller
types a Python function's parameters.

## Plan

Each step is one PR on top of the previous one ([AGENTS.md](../AGENTS.md#pull-requests)); steps 1 and 2 change no
results.

1. **Evidence core (B).** `binding/TypeEvidence` holds literal, operator and library types, agreeing and widening, and
   the one `NeutralType` ↔ `BeDataType` mapping; `ParsedTypeInference`, `SnapValueTypes` and `ParsedProgramBuilder`
   use it. Existing specs (`ParsedTypeInferenceSpec`, Snap conversion specs) unchanged. *Implemented:*
   [`TypeEvidence`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/binding/TypeEvidence.scala).
2. **Type contradictions as messages.** `SnapTypeConstraints` and the binder's type-change check yield located
   `Unsupported` errors with `MessageText` reasons instead of an exception and an English string. *Implemented:*
   `UnsupportedReason.VariableTypeChanged` and `WholeNumberVariable`; `SnapTypeConstraints.checked` makes a breaking
   assignment of a custom block an unsupported part while lowering.
3. **One inference for all symbols.** The inference types module variables, locals and fields too and checks declared
   types; the binder only checks. Specs for each evidence kind and for Python and Java programs that type alike. *Implemented
   for module variables and locals* (`ParsedTypeInference.withVariableTypes`): `x = 0` then `x = x + 0.5` is a `double`,
   no longer an `int` cast back with `(int)`. Fields keep the type of the parameter they are assigned from; the binder's
   first-value rule only remains where values disagree, which it reports (step 2).
4. **Snap lowers without types (C).** The lowering's type-dependent spots become type-free; `SnapVariableTypes`,
   `SnapTypeConstraints` and `TypingPasses` go; Snap programs pass through step 3's inference. Snap specs adjusted
   only where T2 changes a result. *Implemented* as [detailed below](#step-4-in-detail-snap-lowers-as-written):
   `SnapTypeConstraints` keeps the declared-`int` check only.
5. **Fallback consequence (T3).** Switching to Java lists the symbols that fall back to `Object`. *Implemented:* the writing
   pattern `java-untyped-as-object` (`JavaWritingPatterns.UntypedAsObject`).

## Step 4 in detail: Snap lowers as written

Snap's lowering read types in seven places. Each is type-free now, so the one inference decides:

| Where | Before | Type-free |
| --- | --- | --- |
| Project variables (`SnapVariableTypes`, `TypingPasses` in `SnapToNeutral`) | typed from assigned values, the whole project lowered up to five times | gone: lowered untyped, typed by the inference |
| Script variables (`SnapDefinitionLowering.body`) | a third inference (numbers widen, else the first reported value), the body lowered twice | gone: declared untyped where Snap binds them first |
| Declarations (`S.Declare` of `script variables`, program variables without a value) | declared with the type found, `AnyValue` when none | `S.Declare` takes an optional type; none means "typed by the inference" |
| Starting value of a variable read before it is set | the found type's default (`0`, `""`, `False`, `[]`) | the neutral `E.TypeDefault`, which binding resolves to the default of the variable's inferred type (today's results) **(T4)** |
| `join` (`SnapBlockLowering.joined`) | `str(item)` unless the item's found type is text | always `str(item)`; binding leaves out `str` of a text (one rule, `conversion-to-own-type-left-out`), not reported for Snap, whose `join` writes back alike **(T5)** |
| A reporter's result without a declared type | the type all reported values share (Snap's rule) | the inference's result type |
| `SnapTypeConstraints` | checks declared `int`s and inferred script-variable types | keeps only the declared-`int` check, which needs Snap's whole-number knowledge; a variable whose values disagree is reported by binding (step 2) |

Unchanged: `SnapUnsupported` reads only the meta information's declared types; list variables take their declared
types. A static class field without a declared type takes the type of its first value, as a field does in binding.

Changed results besides T2: a project variable whose values disagree (a number, then a truth value) was untyped (`Any`)
and is now reported like a script variable's (step 2); a variable the inference cannot type gets the type of its first
value instead of `Any` (`a: int = 0` for a script variable read before it is set).

## Decisions

- **T1** Variant C as the target, reached through B (step 1 first). *Agreed.*
- **T2** Numbers: one rule for all languages (`Integer` while all evidence is whole, widening to `Numeric` when mixed);
  no Snap policy and no separate "any number" type. Consequence: a Snap counter without a declared type converts to
  Java `int` instead of `double`. Alternative: Snap's lowering marks its arithmetic `Numeric` (today's results, one
  documented Snap difference). *Agreed: one rule.*
- **T3** A fallback to `AnyValue` is shown only as a writing change of the switch to Java, never as a diagnostic of the
  source. Alternative: an Info diagnostic in the text as well. *Agreed: switch only.*
- **T4** A Snap variable read before it is set starts at `0`, as in Snap, whatever it is given later (a text variable
  read first converts with a type conflict, reported). Alternative: a neutral "default of its type" value, resolved at
  binding (today's results, one more neutral node). *Agreed: default of its type.*
- **T5** Snap's `join` always converts its items with `str`, and binding leaves out the conversion of a text, as for
  Python's `str(s)`. Alternative: a neutral text-join node that binding converts by type. *Agreed: `str`.*
