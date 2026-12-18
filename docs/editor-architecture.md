# Editor architecture: one contract, side panel apart (design)

Status: **design approved (E1 B, E2 S3, E3, E4, E5, E6); steps 1–5 implemented.** Decisions are marked **(E?)** and listed at the
end. Finding R4 of the architecture review; it touches the shared editor building blocks (D12: answer reset through
`AnswerNavigation`, `ParsedDraft`, playback, file choice, dialog, icons), which this design reuses rather than repeats.

Goal: every editor follows one contract, works standalone (without a workbook, an exercise or a side panel), and a
second, configurable tier exists for editors with settings. The side panel is split cleanly into what belongs to the
**task** (instruction, task modules, hints, checks) and what belongs to the **editor** (Eva's settings, console,
class diagram).

## Today

| Editor | Answer | Locked | Other inputs | Opened by | Side panel |
| --- | --- | --- | --- | --- | --- |
| `EvaEditor` | `underlyingVar: Var[ProgrammingState]` | – (per exercise inside `EditorMode`) | `config: Var[EvaEditorConfig]`, `EvaEditorEnvironment` | `ProgrammingExerciseLine` (own actions card) | `EditorWithSidePanel` + `GradingSidePanel` + `sideTabs` |
| `SimpleTextEditor`, `SimpleChatEditor` | `Var[T]` | – | `config: Var[C]`, `fullInfo` | chat: own button in `HtmlGptTextfieldInteractionRenderer` | none |
| `QrCodeEditor` | `state: Var[QrCode]` | – | `requirements` | `editorCardLine` | none |
| `SqlEditor` | `state: Var[String]` | – | `databaseConfig`, `backend`, `loadingLabel` (no `fullInfo`) | own button | none |
| `CompressionEditor` | `answer` | `Signal` | `initial` | own button | none |
| `EvacuationFlowEditor` | `answer` | `Signal`, **copied into a `Var`** (l. 29, 122) | `initial` | own button | none |
| `ScenarioEditor` | `answer` | `Signal`, copied into a `Var` (l. 63) | `initial`, `requirements` | `editorCardLine` | none |
| `EvacuationSimulationEditor` | `answer` | `Signal` | `initial` | `editorCardLine` | none |
| `BlockchainEditor` | `state` | `Signal` | `initial`, `zeros` | `editorCardLine` | none |
| `ThresholdNeuronEditor` | `state` | – | `labels`, `examples`, `initial` | `editorCardLine` | none |
| `CoordinatePlotEditor` | `answer` | **`Var[Boolean]`** | `config` (the interaction) | inline | – |
| `EvaScenarioEditor` | `floorMap` | **`StrictSignal`** | sprite map, size | inline | – |
| `MailboxEditor` | `state` | – | the whole `interaction`, `misplacedMails` (feedback) | `editorCardLine` | **own** `MailboxFullscreen` + `InteractionInfoSidebar` |
| find-line | – (a `CodeView`) | – | – | `HtmlFindLineRenderer` | `EditorWithSidePanel` + `GradingSidePanel` |

Problems:

1. **Two contracts.** Only Eva, chat and text implement `SimpleWebEditor[T, C]`; the rest are `HtmlAppElement`s with
   their own signature. Names differ (`underlyingVar`, `state`, `answer`), and `SimpleWebEditor.config` forces a
   `Var[C]` on editors that have nothing to configure.
2. **Locked in four shapes** (`Signal`, `Var`, `StrictSignal`, absent), from the core `isDisabledState` through
   `toAirstreamVar` at each renderer; two editors copy it into a `Var` to read `.now()` in handlers.
3. **Synchronization per editor.** QR, compression and SQL follow outside changes of the answer with
   `onMountCallback(… answer.signal.changes.foreach …)` and their own draft rule (D12's `ParsedDraft` addresses this).
4. **`initial` per editor** for the reset button (D12's reset through `AnswerNavigation` addresses this).
5. **Three side-panel paths.** Programming and find-line use `EditorWithSidePanel` with the grading tab; the mailbox
   builds its own `MailboxFullscreen` with `InteractionInfoSidebar`; every other fullscreen editor shows no task and
   no feedback at all.
6. **Five renderers open an editor without `editorCard`** (SQL, evacuation flow, compression, sorting, chat), each with
   its own button.
7. **Side panel and editor are coupled the wrong way round:** `EditorWithSidePanel` lives in the workbook renderer,
   but Eva's settings and console only exist there, as `sideTabs`. Standalone, Eva has no place for them.

## What every proposal shares

Independent of the decisions below:

- **One answer binding.** The editor receives `answer: Var[T]` (an `InteractionSignals` Var view) and nothing else
  writes its state. Outside changes reach it through that Var; drafts follow D12's `ParsedDraft`, no editor subscribes
  in `onMountCallback`.
- **No lock (E6).** `isDisabledState` was never set outside a test, so it and every `locked` parameter are removed; a
  real lock (submission, exam) would derive from `InteractionController` and join the contract then.
- **No `initial`, no whole interaction.** Reset comes from `AnswerNavigation` (D12,
  [editor building blocks](https://github.com/greubela/edusquirrel-workbook/pull/1016)): an editor that receives only a
  `Var` gets the reset as `() => Unit` from its renderer. Editors receive the parts of the task they need
  (requirements, examples) as plain values, so they stay standalone.
- **Feedback stays outside the editor.** Marks such as the mailbox's `misplacedMails` arrive as a signal from the
  renderer (as today), not by the editor reading grading.
- **One way to open.** Every fullscreen editor opens through one function (`editorCard` / `openEditorButton`) with one
  shell (below), so task and feedback show beside every editor, not only beside Eva.

## Decision E1: the editor contract

### Option A – one small trait

```scala
trait Editor[T] extends HtmlAppElement {
  def answer: Var[T]
  def locked: Signal[Boolean]
}
```

Settings stay constructor parameters; Eva keeps `config` and `sideTabs` as its own members, outside the contract.

- **+** Smallest change; every editor fits at once (mostly renaming and the locked signal).
- **+** No abstraction that only one editor uses.
- **−** "Configurable" stays Eva's special case; a second configurable editor (SQL with modes, Snap) would copy Eva's
  pattern.
- **−** The shell cannot ask an editor for its side tabs generically, so Eva stays special-cased in the renderer.

### Option B – two tiers: simple and configurable

```scala
trait Editor[T] extends HtmlAppElement {
  def answer: Var[T]
  /** The editor's own side tabs (console, diagram); none by default. */
  def sideTabs: Seq[HtmlTabElement[Any]] = Nil
  def sideTabRequests: EventStream[String] = EventStream.empty
}

trait ConfigurableEditor[T, C] extends Editor[T] {
  def config: Var[C]
  /** The settings view, shown as a side tab by the shell. */
  def configTab: HtmlTabElement[Any]
}
```

Simple: text, chat, QR, compression, evacuation, blockchain, neuron, plot, mailbox. Configurable: Eva, later SQL
(text / blocks mode, connection) and the Snap editor.

- **+** Answers the "second editor with more configuration" directly: the tier is a type, the shell shows its
  settings in the same place for every configurable editor.
- **+** Removes `Var[C]` from editors that have nothing to configure (`SimpleWebEditor` today).
- **+** Standalone works: an editor plus its own tabs is complete without any task.
- **−** Two traits to explain; the line between "constructor parameter" and "configuration" needs a rule (proposal:
  configuration is what the learner or teacher changes while the editor is open, everything else is a parameter).
- **−** `sideTabs` in the base trait is still a UI concern on the editor (as today in `SimpleWebEditor`).

### Option C – editor as a factory with context and parts

```scala
final case class EditorContext[T](answer: Var[T], locked: Signal[Boolean], labels: …, logger: Logger,
    humanLanguage: Signal[HumanLanguage], mode: EditorMode)

trait EditorKind[T, C] {
  def create(context: EditorContext[T], config: Var[C]): EditorParts
}

final case class EditorParts(main: Element, sideTabs: Seq[HtmlTabElement[Any]], tabRequests: EventStream[String],
    settings: Option[HtmlTabElement[Any]])
```

`EvaEditorEnvironment` becomes the general `EditorContext` (plus Eva's extras); an editor no longer is a component
but returns its parts, and a host lays them out.

- **+** Most uniform: logging, labels, language and mode reach every editor the same way, not through `fullInfo`.
- **+** Standalone is only another context (`EditorMode.Standalone`); the workbook builds the context in one place
  (`WorkbookEvaEditor` generalised).
- **+** Opens the way to a registry (an interaction names its `EditorKind`; renderers no longer construct editors).
- **−** Largest refactoring: every editor and renderer changes, and Eva's environment (history, trace, commits) has to
  fit or extend the context.
- **−** Indirection: reading an editor means following kind → parts → host.
- **−** Partly duplicates `HtmlAppElement` lifecycle (mount/unmount) in `EditorParts`.

## Decision E2: splitting side panel and editor

### Option S1 – generalise today's tabs

Keep `EditorWithSidePanel` (renamed `EditorShell`), use it for every fullscreen editor: the task's grading tab first,
then the editor's tabs. The mailbox's own fullscreen goes.

- **+** Smallest step; one path instead of three; task and feedback beside every editor.
- **−** The shell needs a task (`GradingSidePanel` is required): standalone Eva still has no place for settings and
  console.
- **−** Task and editor tabs compete in one tab row.

### Option S2 – editor keeps its own panels, side panel is only the task

The editor renders its settings and console inside its own area (a drawer or bottom panel of the editor); the side
panel shows only the task (instruction, modules, hints, checks).

- **+** The cleanest separation: the editor is complete standalone, the side panel is pure task.
- **+** No tab requests across the boundary.
- **−** Two panels in fullscreen (task beside, editor's own inside); less room for code on small screens.
- **−** Moves Eva's console and diagram out of the side panel, which learners know there today (a UX change).

### Option S3 – one shell, two sources of tabs

```scala
final case class EditorShell(editor: Editor[?], task: Option[TaskPanel])
```

The shell lays out the editor and one tab column. Tabs come from two sources: the **task** (`TaskPanel`: instruction,
task modules, hints, checks; today's `GradingSidePanel`) and the **editor** (`sideTabs`, and for a configurable editor
its settings tab). Without a task the shell shows only the editor's tabs; without either it shows the editor alone.
`TaskPanel` lives in the workbook renderer, `EditorShell` in `webElements` (it knows no workbook).

- **+** Standalone and in-exercise use the same shell; the editor's tabs never depend on a task.
- **+** Keeps today's look for Eva (one tab column), extends it to all editors.
- **+** Clear ownership: the renderer supplies the `TaskPanel`, the editor its tabs, the shell only arranges.
- **−** Slightly more than S1 (the `TaskPanel` moves behind an option and the shell moves out of the renderer).
- **−** Tab order across sources needs a rule: all of the task's tabs first, then all of the editor's (**E2**).

## Decision

**B + S3** (E1, E2). Option B gives the configurable tier Andre asked for without the large factory refactoring of C, and S3
is the only side-panel option in which the editor is complete standalone *and* today's layout stays. C stays possible
later: B's traits are what C's `EditorParts` would carry.

Order of work (each step its own PR):

1. Remove the never-set lock and every `locked` parameter (E6).
2. `Editor[T]` / `ConfigurableEditor[T, C]` replacing `SimpleWebEditor`; Eva, text and chat move first.
3. `EditorShell` with optional `TaskPanel` in `webElements`; programming and find-line move, then the mailbox.
4. The remaining editors, and the inline ones where they fit (E4), adopt `Editor[T]` and open through `editorCard` +
   `TaskEditorShell` (after D12's `ParsedDraft` and reset). Two fullscreen views stay outside it on purpose: the hint
   chat of a text answer (its answer is the text field, the chat is its scaffolding) and the sorting game (a view of
   its own); the evacuation flow player changes no answer and opens without the task.
5. The shell offers back / forward / latest for every editor (E5): one `AnswerHistory` group ends the side tabs' row
   (above the editor where it has no tabs); Eva keeps it in its toolbar (`Editor.showsHistory`).
6. Update [workbook interaction architecture](workbook-interaction-architecture.md); remove this file's open parts.

## Decisions

| | Question | Options | Recommended | Decided |
| --- | --- | --- | --- | --- |
| **E1** | Editor contract | A one trait · B simple + configurable · C factory with context | B | **B** |
| **E2** | Side panel | S1 generalise tabs · S2 editor keeps its panels · S3 one shell, two tab sources | S3 | **S3**; tabs: all of the task's first, then all of the editor's |
| **E3** | What counts as configuration | changed while open (proposal) · everything but the answer | changed while open | **changed while open** |
| **E4** | Do inline editors (plot, `EvaScenarioEditor`, inline compression) adopt the contract? | yes, without shell · no | yes, without shell | **yes, without shell, where it fits technically** |
| **E5** | Do all editors offer back / forward / latest (`AnswerNavigation`), as Eva does? | yes, in the shell · only Eva | yes, in the shell | **yes, in the shell, unless an editor's answer speaks against it** |
| **E6** | The lock (`isDisabledState`) is never set: remove it, move it into the controller, or keep it? | remove · controller · keep | remove | **remove** |
