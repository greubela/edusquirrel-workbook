# Shared editor building blocks

Small editor building blocks have one implementation each, in `webElements/basic` (client) or core; editors use them
instead of their own copies. They sit below the [editor contract and shell](editor-architecture.md) (editor signature,
side panel, history buttons for every editor); every block takes plain signals and Vars.

## Blocks

### ParsedDraft

`ParsedDraft[V](answer: Signal[V], write: V => Unit, show: V => String, parse: String => Option[V])` in
`webElements/basic`: the text a field shows (`text: Var[String]`), whether it is `invalid`, and the binders for an
`input`/`textArea`. A valid draft is written at once (all copies but `TextDraftEditor` commit live); an invalid one
stays local and never reaches the answer.

**One rule for outside changes (E1):** when the answer changes, the draft is kept if it already reads as the new
value (`parse(text) == Some(new)`, so `0.50` stays for `0.5`), otherwise replaced by `show(new)`. An invalid draft is
thus replaced by a reset, a history step or another device's change. The editor's own writes never reformat what is
being typed. The rule is `DraftText.following` in core.

`TextDraftEditor` keeps its delayed commits (`DraftCommits`) and the QR editor its own state (whether a text fits
depends on the other options), but both follow the answer through `DraftText.following`, so plain text and parsed
values cannot drift apart. The text editor's extra clause, that a draft typed but not yet committed survives
another device's change, stays: only text has uncommitted valid drafts. The evacuation floor's scenario text is a
load/store buffer, not a draft of the answer, and stays as it is.

Fields holding several values (Neuron's weights and threshold, Blockchain's nonce per block) use one `ParsedDraft`
per field, `write` updating their part of the answer; Neuron's "safe for every example" check (`NeuronParameters.safeFor`) is its `parse`.

### Playback

`Playback[S](state: Signal[S], interval: Signal[FiniteDuration], step: S => Boolean, locked)` in `webElements/basic`:
`playing`, `play`, `pause`, `toggle`, and a binder that ticks with `EventStream.periodic` while playing and mounted.
Each tick calls `step` with the current `state`; it advances the owner and answers whether there is more, and at the
end playing pauses. It pauses on unmount and when the optional `locked` signal turns true. Speed is the `interval`
signal (Compression's slider).

`StepNavigator`, Compression's dictionary and transfer playback, `EvacuationFlowPlayer` and `EvacuationPlayback` use
it; no editor runs its own loop (polling, `setTimeout` chains). Blockchain mining's `setTimeout`
chunks are not playback (they are a long computation split into slices) and stay.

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
`HtmlTurtleStitchFileUploadCard` and `EvacuationFlowEditor` use it. The evacuation grid's DOM-only
`ObservableFileInputElement` in core cannot use a client block but reads through `BrowserFiles`.

### ModalDialog

`ModalDialog.whileMounted(close, dismissOnOutsideClick = false)` is the one modal, also for the fullscreen overlay,
which is mounted only while something is shown fullscreen (`child.maybe <-- fullscreenElement`) and takes
`dismissOnOutsideClick` from the element. Outside-click handling lives in `ModalDialog`.

**Escape and outside click (E3):** Escape asks `close` in every modal; outside click closes only where the
owner opts in (fullscreen content that allows it), never a dialog with input (import, structure dialogs).

### Icons

Every icon is a `UiIcon` file in `resources/icons/`: the info panel's sync clouds (`sync-*`), grading hands
(`grading-*`) and hint bulbs (`scaffolding-*`), the feedback panels' status and action icons (`feedback-*`), the
uncommitted pencil `uncommitted`, the step navigator's arrows `step-first`, `step-previous`, `step-next`,
`step-last`, the close cross `close` and the chat's `help`. Status icons keep their size classes. SVG that draws content (plots,
diagrams, turtle drawings, block shapes) is no icon and stays inline. The language picker's flags (`flag-de`,
`flag-en`, `flag-es`, `flag-dk`, `flag-ru`, `flag-uk`, `flag-tr`, `flag-fr`) are logos with their fixed colours, named
per language in `LanguageSelectionLine.flag`; the chat's fallback avatar is `avatar`.

## Tests

ParsedDraft's outside-change rule (`DraftText.following`) has a core unit test and Playback's end and pause behaviour a
client test; resets are covered by `AnswerNavigation`'s core specs and a client case that a reset button records an
`AnswerRestoredEvent`. Icons, dialogs and file choice are design, not tested.
