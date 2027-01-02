# Shared editor building blocks

Small editor building blocks have one implementation each, in `webElements/basic` (client) or core; editors use them
instead of their own copies. They sit below the [editor contract and shell](editor-architecture.md) (editor signature,
side panel, history buttons for every editor); every block takes plain signals and Vars.

## Blocks

### TextDraft

`TextDraft[L](place, read, changes, write, commitRequests, upgradable, same, pause, committable)` in
`webElements/editor/commits` is the one draft of every typed field: typed text stays a draft until it is committed,
automatically after a pause in typing (`DraftText.Commit.Automatic`, MINOR; without a pause, `pause = 0`, as it is
typed) and explicitly on leaving the field, Ctrl+S, a commit request, hiding the page and unmounting (`Explicit`,
MAJOR, which also upgrades an automatic commit); the triggers are `DraftCommits`. It offers the shown `text`,
`pending`, the binders for an `input`/`textArea` and `withUncommittedMark`, the icon over the field's corner while the
draft is pending (or cannot be committed), and `invalid` (`aria-invalid`) for text that is not `committable`. Views
that should follow typing at once (Unicode's tables, the hashes) read `text`; history, sync
and grading follow the answer.

**One rule for outside changes (E1):** when the text at the draft's place changes from outside (a reset, a history
step, another device), the lines typed since the draft last followed its place and the lines changed outside are both
kept; where both changed the same lines or inserted at the same place, typed text wins (`SourceDiff.merged`, a
three-way merge of the lines). Text that is not `committable` (a number that does not read) is replaced instead.
Resets and history steps of an answer first ask its editors to commit (`InteractionController.navigate`), so nothing
typed is lost there; the editor's own writes never reformat what is being typed. The rule is
`DraftText.followingText` in core.

A draft belongs to its place `L`: `place()` is the place the view shows, `read` the text at a place (`None` once it
is gone), `changes` fires when either changes. A field's place is `Unit`; the code editor's is the shown owner
(`OwnerText`), so a draft is always committed where it was typed. A commit merges the typed lines with the text at
the place now (E1) and writes the result; an outside change merges into the draft the same way. Showing another
place commits the draft to its own place first; while the shown place is gone, the last text stays and nothing typed
is written. `same(draft, stored)` tells a draft that writes the stored text (the owner's text as it reads when typed),
so equivalent formatting stays in the editor, also when its own commit renames the owner.

`TextDraft.ofAnswer(interactions, interaction, get, set)` drafts a text part of an answer: `set` applies the typed
text to the answer at commit time, so several drafts may edit one answer (one per field), and an
explicit commit upgrades an answer whose latest step is MINOR. `TextDraftEditor` (text answers), the Unicode
comparison, SHA-256 and the square-middle hash use it. Plain text fields of answers never write per keystroke.

`TextDraft.ofValue(target, get, set, show, parse, pause = 0)` drafts a value of an editor's `Var`: the field shows
`show(value)`, and text that reads (`parse`) is written at once; text that does not read stays in the field, marked
invalid, until the next outside change replaces it. Text reading as the stored value stays as typed (`0.50` for
`0.5`). Neuron's weights and threshold (its `parse` checks `NeuronParameters.safeFor`), Blockchain's nonce per block,
Compression's numbers, the evacuation speed and the network trainer's weights use it. The QR editor keeps its own state (whether a text fits depends
on the other options) but follows the answer through `DraftText.following`. The evacuation floor's scenario text is a
load/store buffer, not a draft of the answer.

`TextDraft.into(target, same, pause)` drafts a `Var[String]` whose owner decides how a change is recorded (SQL,
fill-in code). `CodeMirrorEditor.Content.Edited` takes the draft it edits: the native editor reports its document
with `typed`, shows `text` and binds `commitBinders`. `OwnerCodeEditor.draft` is placed at the owner's text and
writes through `OwnerText.replace`. An editor that holds another's draft calls `flush` before each of its own commits
instead of relying on the order of event listeners: the structure editors flush the code editor's typed text before
every forced commit (`CodeComponentCommits.flushTyped`), and drop an automatic commit while it is `uncommitted`
(`typing`).

### Playback

`Playback[S](state: Signal[S], interval: Signal[FiniteDuration], step: S => Boolean, locked)` in `webElements/basic`:
`playing`, `play`, `pause`, `toggle`, and a binder that ticks with `EventStream.periodic` while playing and mounted.
Each tick calls `step` with the current `state`; it advances the owner and answers whether there is more, and at the
end playing pauses. It pauses on unmount and when the optional `locked` signal turns true. Speed is the `interval`
signal.

`StepPlayer` and `EvacuationFlowPlayer` (which runs in milliseconds, not in positions) use it; no editor runs its own loop (polling, `setTimeout` chains). Blockchain mining's `setTimeout`
chunks are not playback (they are a long computation split into slices) and stay.

### StepPlayer

`StepPlayer(position, last, go, config)` in `webElements/basic` is the one player of anything shown position by position,
from 0 to `last`. It is behaviour without a look:

- **The position belongs to the caller**, which changes it on `go`: a slideshow's position is its answer,
  a Compression experiment's the step in it (`SteppedExperiment`, `CompressionPlayer`).
  `StepPlayer.keepingPosition` is for views whose position is nobody else's; it opens at the start (or `atEnd`) again
  whenever `last` is set anew.
- **`PlayerConfig`** (core, `datastructures/player`) says how it plays: `autoplay`, `loop` and `interval`. Where the values
  come from, and whether the person can change them, is up to the view: the grid evacuation takes speed and repeating from
  the user's settings, Compression's dictionary its speed from a slider.
- **`PlayerMove`** (core) is what the person can do: first, previous, next, last or a position. A move pauses playing,
  as does `pause()` before a reset.

Views of it are the shared bar `StepNavigator` (turtle, robot and list steps, the debugger, the cluster lab), the
slideshow's two buttons and the buttons of the grid evacuation and Compression's dictionary and transfer. A slideshow has no bar and does not play, as every slide that was the answer
counts as seen.

### Reset through AnswerNavigation

Every reset button calls `InteractionController.navigate(interaction, _.reset)` (through `InteractionSignals`), as
Eva's does: the reset is an `AnswerRestoredEvent` without an origin, «latest» returns to the answer written before it, the
button is disabled where the answer already is the default (`AnswerNavigation.reset` is `None`), and editors'
drafts follow through the rule above. `AnswerReset` (`webElements/editor`) renders the button: `AnswerReset.of` for a
whole answer, recorded through its history.

**Part of an answer:** a nested editor that holds part of a larger answer (`ScenarioEditor` on the floor plan inside
`EvacuationSimulationEditor`) resets its part as an ordinary change (`AnswerReset.toValue`): it is an edit, not a
return in history. Only the whole answer's reset goes through `AnswerNavigation`.

Back, forward and latest come to every task editor through its shell ([editor architecture](editor-architecture.md)).

### FileChoice

`FileChoice(accept, multiple, chosen: Seq[dom.File] => Unit, hidden)` in `webElements/basic`: a file `input`
(labelled, or hidden and opened by the owner's button through `open`) cleared after each choice, and an optional drop
zone (`dropZone`, `dragging`; the import dialog's area). Reading goes through one `BrowserFiles` in core's browser
utilities (`bytes`, `dataUrl` as `Future`s); `LoadedFile` is made from those bytes by the content control.
`LaminarRenderHelper.fileUploadInput` (sessions, submission review), `ProjectImportDialog`,
`HtmlTurtleStitchFileUploadCard`, `EvacuationFlowEditing` and `NetworkTrainerTabs` use it.

### EditorModes and SideTabControls

Editors that show only a drawing area and keep their controls in side tabs (the evacuation simulators, the network
trainer, the cluster lab) build both with `webElements/editor/controls`. `EditorModes[M]` shows the modes as tabs above the drawing area
(none for a single mode) and can give each mode its own side tabs. `SideTabControls` builds a side tab: `panel` with
titled `card`s, captioned `fields`, `Choices` for a value out of a few and `tools` for actions. Both are styled in
`side-tab-controls.css`; the editors style only what they draw.

### ModalDialog

`ModalDialog.whileMounted(close, dismissOnOutsideClick = false)` is the one modal, also for the fullscreen overlay,
which is mounted only while something is shown fullscreen (`child.maybe <-- fullscreenElement`) and takes
`dismissOnOutsideClick` from the element. Outside-click handling lives in `ModalDialog`. Dialogs share their frame,
`.modal-dialog` with `.modal-dialog__title` and `.modal-dialog__close` (`modal-dialog.css`), and add only their width and
content (`ProjectImportDialog`, `TaskChatDialog`).

**Escape and outside click (E3):** Escape asks `close` in every modal; outside click closes only where the
owner opts in (fullscreen content that allows it), never a dialog with input (import, structure dialogs).

## Tests

The outside-change rule (`DraftText`) has a core unit test, `TextDraft` its client cases (`TextDraftEditorSpec`, places and merges in `OwnerCodeEditorSpec`) and Playback's end and pause behaviour a
client test; resets are covered by `AnswerNavigation`'s core specs and a client case that a reset button records an
`AnswerRestoredEvent`. Dialogs and file choice are design, not tested; the icons are listed in [icons](../lookandfeel/icons.md).
