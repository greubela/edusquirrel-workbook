# Type inference on the neutral layer

Untyped sources (Python without annotations, Snap's variables) must get types before a typed target (Java, Snap's meta
information) can be written, and before binding can tell a conversion of a value to its own type, a whole division or a
variable that changes its type. One inference does this, with one rule set and one way to report what it cannot decide.
It builds on [programming conversions](programming-conversions.md) (converter kinds, `BeExpression` as the single source
of truth) and [messages](messages.md) (diagnostics and consequences).

## Rules

- **One inference**, [`ParsedTypeInference`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/binding/ParsedTypeInference.scala),
  run once per program on the joined `NeutralProgram` of all parts (`ParsedProgramBuilder.bindParts`, after the shared
  reading patterns, before binding), for every language. It types parameters, results, module variables and locals
  (`withVariableTypes`); fields take the type of the parameter they are assigned from. An attribute that starts as `None`
  (`self.next = None`) takes the type of the objects, texts or collections assigned to it anywhere in the program, never of
  numbers or booleans, which Java cannot leave empty.
- **One evidence core.** [`TypeEvidence`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/binding/TypeEvidence.scala)
  holds literal, operator and library types, agreeing and widening, and the one `NeutralType` ↔ `BeDataType` mapping.
  Add no second copy of these rules elsewhere.
- **Declared types are fixed.** The source's annotations, Java's declarations and Snap's meta information are kept and
  checked, never changed.
- **The same rules for every language.** A language's peculiarities are said by its lowering (what its nodes mean),
  not by switches in the inference.
- **Every outcome that matters is a message**: a contradiction is a located error, a fallback is a consequence of
  writing a typed target.
- The binder keeps `BeExpression`'s static types as the truth it checks against; it does not infer.

## How it infers

**Evidence.** For each untyped symbol (keyed by scope and name; overloads by arity) the inference collects typed evidence
with its origin (`SourceSpan` of the neutral statement):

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

**Inheritance.** Objects of several classes agree on the nearest superclass they share (`[Cat(), Dog()]` is a list of
`Animal`s). A method and the methods overriding it agree on one type for each parameter and the result, as a call reaches
any of them (`ParsedTypeInference.overriddenAlike`).

**Numbers.** One rule for every language: whole literals and integer-preserving operations are `Integer`, true division
and decimals `Numeric`, mixing widens. There is no Snap policy and no separate "any number" type: Snap's lowering says
what its blocks mean (Snap's division is a true division). So a counter converts to Java `int` from Python and Snap
alike, and `x = 0` then `x = x + 0.5` is a `double`.

**Results** go into the neutral tree as type hints, so binding, writers and patterns see one answer.

## Messages

| Outcome | Kind | Where it shows |
| --- | --- | --- |
| Evidence contradicts a declared type (`int` given `0.5`) | Error, `Unsupported` (`UnsupportedReason.WholeNumberVariable`), at the evidence's place | Text underline; switches blocked; Run stops when reached |
| A variable takes values of different types (`x = 1`, then `x = "a"`) | Error, `Unsupported` (`UnsupportedReason.VariableTypeChanged`), located | as above |
| A symbol falls back to `AnyValue` | No diagnostic of the source (untyped is fine in Python and Snap) | Consequence of switching to Java, as a writing change: "Parameter `a` hat keinen eindeutigen Typ; Java schreibt `Object`" (`java-untyped-as-object`, `JavaWritingPatterns.UntypedAsObject`) |
| Inferred types that settle | Nothing | — |

The editor contract is unaffected ([editor architecture](editor-architecture.md)): diagnostics reach the editors through
`ProgramAnalysis.diagnostics`, consequences through `ConversionAnalysis.targets`, both computed in the worker.

**Java ↔ Python.** Java → Python keeps every type as an annotation. Python → Java uses the inference. Mixed programs infer
over all parts together, so a Java caller types a Python function's parameters.

## Snap lowers as written

Snap's lowering reads no inferred types, so the one inference decides, and a project is lowered once:

| Where | How it is lowered |
| --- | --- |
| Project variables | untyped, typed by the inference |
| Script variables (`SnapDefinitionLowering.body`) | declared untyped where Snap binds them first |
| Declarations (`S.Declare` of `script variables`, program variables without a value) | `S.Declare` takes an optional type; none means "typed by the inference" |
| Starting value of a variable read before it is set | the neutral `E.TypeDefault`, which binding resolves to the default of the variable's inferred type (`0`, `""`, `False`, `[]`) |
| `join` (`SnapBlockLowering.joined`) | always `str(item)`; binding leaves out `str` of a text (`conversion-to-own-type-left-out`), not reported for Snap, whose `join` writes back alike |
| A reporter's result without a declared type | the inference's result type |
| [`SnapTypeConstraints`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapTypeConstraints.scala) | only the declared-`int` check, which needs Snap's whole-number knowledge (`checked` makes a breaking assignment of a custom block an unsupported part); a variable whose values disagree is reported by binding |

`SnapUnsupported` reads only the meta information's declared types; list variables take their declared types. A static
class field without a declared type takes the type of its first value, as a field does in binding.

## Open

Showing inferred types in the editor (hover, inlay hints) is possible from the same result.
