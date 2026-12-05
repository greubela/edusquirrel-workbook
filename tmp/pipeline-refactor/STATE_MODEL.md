# Programming state model (D10)

User request 2026-12-05: separate what *is* a programming state from what can only be *converted* into one, keep states
as close to their text as possible, serialize libraries by name, and hold legacy and temporary editor data as
`PseudoProgrammingState` only. Binding once agreed; [GOALS.md](GOALS.md) D10 points here.

## Types (core, `workbook/interactions/programming/state/ProgrammingState.scala`)

```scala
// Can be converted, is not a state yet. Converting is a pipeline (vm/conversion), never editor logic.
sealed trait ConvertibleToProgrammingState {
  def associatedLanguages: Set[ProgrammingLanguage]
  def availableDependencies: Set[BeDependency]
  final def convertToLanguage(language, dependencies = availableDependencies): PipelineResult[ProgrammingState]
}
object ConvertibleToProgrammingState {
  trait RawText extends ConvertibleToProgrammingState                // RawProgram, TextBasedProgramModule (vm/conversion/project)
  trait LegacyProgrammingState extends ConvertibleToProgrammingState // GdpDeployedData.DeployedAnswer (DEPLOYED_FOR_GDP_DO_NOT_CHANGE)
  trait CodeEditorState extends ConvertibleToProgrammingState        // CodeComponentEditorState (moved to core vm/editing/commits)
}

sealed trait ProgrammingState {
  def associatedLanguages: Set[ProgrammingLanguage]
  def associatedLanguage: ProgrammingLanguage      // the language its editor shows it in (first module's, Snap, Eva)
  def availableDependencies: Set[BeDependency]
  def updateDependencies(change: Set[BeDependency] => Set[BeDependency]): ProgrammingState
}
final case class ProgrammingStateTextBased(modules: Vector[TextBasedProgramModule], availableDependencies: Set[BeDependency])
final case class ProgrammingStateSnapStructured(model: SnapScalaModel.Document, metaInformation: SnapStateMetaInformation)
final case class ProgrammingStateBeExpression(expression: BeExpression, availableDependencies: Set[BeDependency])
final case class PseudoProgrammingState(convertible: ConvertibleToProgrammingState, hash: String)
```

- `ModuleId` is `ModuleIdPathBased(path)` or `ModuleIdUuidBased(uuid)` (user, 2026-12-05; mixing allowed; an editor names a
  new module after its class, a UUID only without one; a rename of the class renames a derived path).
- `TextBasedProgramModule(id: ModuleId, format: ModuleFormat, text)` is the former `RawModule` (any kind or encoding).
  `atomarModules` (from the sketch; an earlier version of this file wrongly called it unnecessary) splits a Java or
  Python module into its atomic modules: one per top-level class (with the package, all imports and the comments
  directly before it, named after the class), and one of its global code under the module's id; each class's text
  stays as written (`AtomarModules`, the one splitter of text as written, which the BlueJ layout uses too). `RawProgram(modules,
  dependencies)` stays the pipeline's Layer 0 (imports, archives, several languages) and is `RawText` too.
- A text-based state's modules are Java or Python source modules (unique ids, at least one; languages may be mixed;
  the reading pipeline merges them). Its parsed forms, owners and conversions are caches derived from the text (D9),
  never persisted. The structure editors edit one module at a time (`CodeComponentEditorState.focus`, its drafts keyed in
  that module), the class diagram shows all modules' classes.
- Deviation from the sketch: modules are a `Vector` (the written order is the reading order and keeps fingerprints
  stable); `convertible` exists only on `PseudoProgrammingState` (other states would need an artificial one).

## Old → new

| Old | New |
| --- | --- |
| `ProgrammingStateInternalRepresentation(raw: RawProgram)` | `ProgrammingStateTextBased(modules, availableDependencies)`; `raw` derived |
| `ProgrammingStateSnapScalaModel` | `ProgrammingStateSnapStructured` (keeps `SnapStateMetaInformation`, D9 exception) |
| `ProgrammingLanguageState` | removed |
| `RawModule` | `TextBasedProgramModule` |
| `CodeComponentEditorState` (client) | core `vm/editing/commits/CodeComponentEditorState`, a `CodeEditorState` |
| GdP answer converted silently on read | `PseudoProgrammingState(DeployedAnswer, deployedReference)` |
| `AnswerChangedEvent.gdpDeployedReference` for programs | the Pseudo's `hash` is its fingerprint; kept for other formats only |
| `withDependencies`, `dependingOn` | `updateDependencies` |

## Converters (hard rule unchanged, raw → state generalised)

1. **Convertible → state**: `ProgrammingStateConverter.convert(convertible, language, dependencies)`, a pipeline
   (`ConvertibleReading`) with steps per kind: `convertible-raw-text` (a `RawText`'s modules read by converter 1 for their language,
   `readState`; every `SourceKind`, the project import included (user, 2026-12-05): Java and Python modules stay text, several of a language
   too (user, 2026-12-05), an `.evacode` module is its serialized state, `.jsh` and Snap among modules become the shared
   tree with a notice), `convertible-gdp-deployed` (a deployed answer's plain text or tree, then the same reading), `convertible-editor-commit` (an
   editor state's drafts committed by `ProgramCommits.forced`; drafts that cannot commit are dropped with a warning;
   rewrites are its diagnostics), then converter 2+3 when `language` differs. Its result `ConvertedState` holds the
   state and the dependencies the conversion yields: those added (e.g. a verbatim `Turtle` class), the known libraries
   the program calls without depending on them, and its unknown dependency. `ProgrammingState.fromRaw(text, language,
   dependencies)` stays the shorthand for a text's module (one implementation: `readState`).
2. State → `ProgrammingStateBeExpression`: unchanged; a Pseudo state reads its conversion to its own language.
3. `ProgrammingStateBeExpression` → state: unchanged (`ProgrammingStateTextBased.of`, `ProgrammingStateSnapStructured.of`).

## Serialization (explicit literals; `$type` + `value`)

```json
{"$type":"TextBased","value":{"modules":[{"id":{"$type":"PathBased","path":"main.py"},"kind":"python-module","text":"forward(10)"}],
  "dependencies":["Turtle","System"]}}
{"$type":"SnapStructured","value":{"model":…,"metaInformation":{…,"availableDependencies":["Turtle"]}}}
{"$type":"Expression","value":{"expression":…,"availableDependencies":[]}}
{"$type":"Pseudo","value":{"hash":"<that version's reference>","convertible":{"$type":"GdpDeployedAnswer","value":
  {"source":{"$type":"Text","text":"class Main {…}","language":"Java"},"dependencies":["Turtle"],"hash":"<same>"}}}}
{"$type":"Pseudo","value":{"hash":"<sha-256>","convertible":{"$type":"CodeComponentEditorState","value":
  {"fullProgram":<TextBased value>,"focus":<ModuleId>,"currentlyShowing":<StructurePath>,"uncommittedChanges":[[<StructurePath>,"text"]]}}}}
```

- Dependencies: a registry library (`KnownDependencies`, by its explicit key) is written as its name; any other
  definition (teacher-defined in an exercise) in full, as the tree codec writes a `BeDependency`. A name that is not
  in the registry is malformed data: the record is discarded at the storage boundary.
- Only `GdpDeployedAnswer` and `CodeComponentEditorState` are persisted inside a Pseudo state; `RawText` is never
  stored (it becomes a state first). A deployed answer is read from that version's JSON once (`GdpDeployedData`) and
  written again in the current format above (its source as plain text or block tree, `{"$type":"Tree","expression":…}`),
  so no `usesDependencies` record survives the first store.
- `PersistedHistorySnapshotSpec` / `PersistedRecordSnapshotSpec` references are regenerated; no reader for
  `InternalRepresentation`/`SnapModel` (persisted-data policy).

## Pseudo lifecycle

- Identity: `hash` is the answer's fingerprint (`InteractionFormat.referenceOf`): a deployed answer's is that
  version's reference, so its feedback and runs match it directly; an editor state's is the content key of its JSON.
- Golden rule: non-temporary answers are never written as Pseudo. Pseudo states exist only (a) as GdP answers read from
  storage (until the student converts them) and (b) as the TEMPORARY editor state the code component editor writes
  when drafts remain after the forced commit on page hiding or unmounting, so a reload restores drafts and the shown
  definition (D4 amended). An explicit save of a TEMPORARY answer (`commitCurrentState`) writes its conversion.
- Reading: graders, runs and conversions read a Pseudo state through its conversion (cached per state); nothing
  writes it back silently.
- Client: while Eva's answer is a deployed answer, or the editor state Eva was opened with, Eva shows a warning dialog
  above the editor (`EvaPseudoDialog`, `role="alertdialog"`) with what converting changes (the pipeline's relevant
  diagnostics) and the dependencies it yields, and a «Convert» button writing the converted state. An editor state the
  editor itself writes while shown is not asked about. The code component editor shows an editor state's committed
  program and restores its drafts and shown definition (`CodeComponentEditorState.opened`); a deployed answer is not
  shown until converted (the editor shows its empty placeholder and drops writes). Its save (Ctrl+S, commit button)
  writes the converted state; automatic commits of typed drafts write text-based states as usual. A tab click converts
  as before; the workbook's language does not convert a Pseudo answer.

## Modules in another language (user, 2026-12-05)

A text-based state may mix Java and Python modules. When the code component editor is to show a module whose language
differs from its own (the tab's), it shows a dialog of the same family as the pseudo dialog, with what converting that
module changes and the dependencies it yields (`ProgrammingStateConverter.convertModule(state, module, language)`, a
pipeline: the module read alone with the state's dependencies, written in the target language under the same path with
its extension; the other modules stay). Choices: «Convert and display» writes the converted module as a MINOR answer
and shows it; «Show in original language» is a tab switch in Eva to the module's language with that module as the
selected target (Eva's tab switch, `EvaEditor.showLanguage`, and the navigation's selection; no separate rendering
path), without changing the answer: Eva shows an answer of several languages in its first module's language or the one
chosen for it, and the editor of a language shows only that language's modules (`ProgrammingStateTextBased.modulesIn`,
written back by `withModulesIn`). When Eva offers no tab of the module's language, the second choice is «Cancel» (the
dialog closes, nothing changes, the module is not shown).

Editors receive how they are used as a constructor argument (user, 2026-12-05), `EditorMode` (client,
`webElements/editor/code/EditorMode.scala`): `Standalone` or `InExercise(exercise)`, with `configuredExercise:
Option[WorkbookInteractionElement[?]]` and `switchLanguageCallback: Map[ProgrammingLanguage, StructurePath => Unit]`.
The user's sketch had `() => Unit` values; they take the target to select (`StructurePath.program` for the whole
program). The keys are the languages Eva can switch to: a module of a language among them offers «Show in original
language», any other «Cancel». The callbacks are outward requests to the owner (Eva switches its tab), not
editor-listener callbacks. Eva's environment carries the page's mode (`WorkbookEvaEditor`: `InExercise`, which also
names project downloads); Eva adds its tab switches when it creates an editor (`EvaEditorContext.mode`).

Several modules of one language stay (user, 2026-12-05): the structure editors edit them one at a time
(`CodeComponentEditorState`: `focus` names the edited module, choosing a class of another module in the diagram commits
the drafts and focuses that module; the diagram is the union of all modules' classes and a box per module holding
module code: Python's, a `.jsh` module's loose statements); `convertModule` keeps a converted module as its own module. A class added in the Java
diagram is a module of its own (`ModuleId.named`). A commit writes the focused module back in place: one that removes
one class and adds one is a rename, the module keeping its position and following the class's name
(`ModuleId.renamed`; a clashing path stays, with a notice). The editors have no merged view (Function, Class and UML
modes); `ProgrammingStateConverter.mergeModules` (step `modules-merge`) stays in core: all modules read as one program
and written once by the language's writer, a notice naming the merge; a class or function several modules define
refuses it with their names.

## Decided questions

- A deployed answer's Pseudo state converts only when the student clicks Convert or Save, never on its own (not when
  grading; graders read its conversion without writing it).
- Mixed-language text-based states are editable as above.
