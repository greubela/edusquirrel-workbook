# Shared editor building blocks (design)

Status: **design approved (2026-12-18), being implemented.** Decisions are marked **(E?)** and listed at the end.

Finding D12 of the architecture review: several small editor building blocks exist more than once, each copy with
its own rule. This design gives each one implementation in `webElements/basic` (client) or core, and says which
copies it replaces. It deliberately stays below the editor contract (a common editor signature, `locked`, labels,
side panel, history buttons for every editor), which the separate editor-architecture design decides; every block
here takes plain signals and Vars, so it fits whatever that contract becomes.

## Today

| Block | Copies | How they differ |
| --- | --- | --- |
| Draft text of a parsed value | `CompressionEditor.numberControl`, `NeuronEditorState`, `QrCodeEditorState`, `BlockchainEditor` (nonce), `EvacuationSimulationEditor` (speed), `ScenarioEditor` (scenario text); `TextDraftEditor` for plain text | Outside change of the answer: Compression keeps a draft that reads as the new value; QR replaces a differing text; Neuron restores on *every* change, its own included (typing `0.50` becomes `0.5`); Text keeps a draft typed on the previous answer. Compression needs an extra `resetDrafts` bus because its rule misses a reset. |
| Play / pause / step loop | `StepNavigator`, `CompressionEditor.dictionaryPlayback` (100 ms poll counting elapsed time), `CompressionActivitiesEditor` (transfer, 250 ms poll), `EvacuationFlowPlayer` (`periodic` while running), `EvacuationPlayback` (`setTimeout` chain with a generation token) | Pausing on unmount, on `locked` and at the end is handled differently or not at all (Compression polls forever while mounted). |
| Reset to the exercise's start | `answer.set(initial)` in `ScenarioEditor`, `BlockchainEditor`, `CompressionEditor`, `ThresholdNeuronEditor`, `EvacuationFlowEditor`, `BinaryPixelRenderer`, `UnicodeComparisonRenderer`, `Sha256Renderer` | Recorded as an ordinary user change, so history navigation does not see it as a reset; Eva alone uses `AnswerNavigation.reset` through `InteractionController.navigate`. |
| File choice | `LaminarRenderHelper.fileUploadInput` (sessions, submission review), `ProjectImportDialog`, `HtmlTurtleStitchFileUploadCard`, `EvacuationFlowEditor` (background, own `FileReader`) | Only the first reads several files and clears the input so the same file can be chosen again; three ways to read a file. |
| Modal dialog | `ModalDialog.whileMounted` (import, Java/Python structure dialogs) and the always-mounted fullscreen overlay in `HtmlWorkbookDomElement` (own `showModal`/`close`, outside click, scroll lock) | Two lifecycles, two Escape rules. |
| Icons | `UiIcon` (SVG files drawn as a CSS mask) and inline drawings: `InteractionInfoPanelIcons` (sync clouds), `TextDraftEditor` (uncommitted pencil), `StepNavigator` (⏮ ◀ ▶ ⏭), fullscreen close (×), SVG in a few editors | Inline ones do not follow the theme the same way and are sized separately. |

## Blocks

### ParsedDraft

`ParsedDraft[V](answer: Signal[V], write: V => Unit, show: V => String, parse: String => Option[V])` in
`webElements/basic`: the text a field shows (`text: Var[String]`), whether it is `invalid`, and the binders for an
`input`/`textArea`. A valid draft is written at once (all copies but `TextDraftEditor` commit live); an invalid one
stays local and never reaches the answer.

**One rule for outside changes (E1):** when the answer changes, the draft is kept if it already reads as the new
value (`parse(text) == Some(new)`, so `0.50` stays for `0.5`), otherwise replaced by `show(new)`. An invalid draft is
thus replaced by a reset, a history step or another device's change. The editor's own writes never reformat what is
being typed. The rule is `DraftText.following` in core; the `resetDrafts` bus and `NeuronEditorState` disappear.

`TextDraftEditor` keeps its delayed commits (`DraftCommits`) and the QR editor its own state (whether a text fits
depends on the other options), but both follow the answer through `DraftText.following`, so plain text and parsed
values cannot drift apart again. The text editor's extra clause, that a draft typed but not yet committed survives
another device's change, stays: only text has uncommitted valid drafts. The evacuation floor's scenario text is a
load/store buffer, not a draft of the answer, and stays as it is.

Fields holding several values (Neuron's weights and threshold, Blockchain's nonce per block) use one `ParsedDraft`
per field, `write` updating their part of the answer; Neuron's "safe for every example" check (`NeuronParameters.safeFor`) becomes its `parse`.

### Playback

`Playback[S](state: Signal[S], interval: Signal[FiniteDuration], step: S => Boolean, locked)` in `webElements/basic`:
`playing`, `play`, `pause`, `toggle`, and a binder that ticks with `EventStream.periodic` while playing and mounted.
Each tick calls `step` with the current `state`; it advances the owner and answers whether there is more, and at the
end playing pauses. It pauses on unmount and when the optional `locked` signal turns true. Speed is the `interval`
signal (Compression's slider).

`StepNavigator`, Compression's dictionary and transfer playback, `EvacuationFlowPlayer` and `EvacuationPlayback` use
it; their own loops (polling, `setTimeout` chain with a generation token) are gone. Blockchain mining's `setTimeout`
chunks are not playback (they are a long computation split into slices) and stay.

### Reset through AnswerNavigation

Every reset button calls `InteractionController.navigate(interaction, _.reset)` (through `InteractionSignals`), as
Eva's does: the reset is an `AnswerRestoredEvent` without an origin, «latest» returns to the answer written before it, the
button is disabled where the answer already is the default (`AnswerNavigation.reset` is `None`), and editors'
drafts follow through the rule above. One `AnswerResetButton(fullInfo, interaction, label, locked)` renders it;
the editors that get only a `Var` receive the reset as a `() => Unit` from their renderer.

**Part of an answer (E2):** `EvacuationSimulationEditor` opens `ScenarioEditor` on the floor plan inside a larger
answer; its Reset today resets only the floor. Proposal: the nested editor's reset resets the floor only, as an
ordinary change (it is an edit, not a return in history); only the whole answer's reset goes through
`AnswerNavigation`.

Whether all editors also get back, forward and latest belongs to the editor-architecture design and is not part of
this one.

### FileChoice

`FileChoice(accept, multiple, chosen: Seq[dom.File] => Unit, hidden)` in `webElements/basic`: a file `input`
(labelled, or hidden and opened by the owner's button through `open`) cleared after each choice, and an optional drop
zone (`dropZone`, `dragging`; the import dialog's area). Reading goes through one `BrowserFiles` in core's browser
utilities (`bytes`, `dataUrl` as `Future`s); `LoadedFile` is made from those bytes by the content control as today.
`LaminarRenderHelper.fileUploadInput` (sessions, submission review), `ProjectImportDialog`,
`HtmlTurtleStitchFileUploadCard` and `EvacuationFlowEditor` use it. The evacuation grid's DOM-only
`ObservableFileInputElement` in core cannot use a client block but reads through `BrowserFiles`.

### ModalDialog

`ModalDialog.whileMounted(close, dismissOnOutsideClick = false)` stays the one modal. The fullscreen overlay becomes
a dialog mounted only while something is shown fullscreen (`child.maybe <-- fullscreenElement`), using it with
`dismissOnOutsideClick` from the element; its own `showModal`/`close`, scroll lock and outside-click helper go.
`LaminarRenderHelper.onClickedOutside` moves into `ModalDialog`.

**Escape and outside click (E3):** Escape asks `close` in every modal (as now); outside click closes only where the
owner opts in (fullscreen content that allows it), never a dialog with input (import, structure dialogs).

### Icons

Every icon is a `UiIcon` file in `resources/icons/` (E4): the info panel's sync clouds (`sync-*`), grading hands
(`grading-*`) and hint bulbs (`scaffolding-*`), the feedback panels' status and action icons (`feedback-*`), the
uncommitted pencil `uncommitted`, the step navigator's arrows `step-first`, `step-previous`, `step-next`,
`step-last`, the close cross `close` and the chat's `help`. `InteractionInfoPanelIcons` and
`HtmlButtonElement.withSvgContent` are gone; status icons keep their size classes. SVG that draws content (plots,
diagrams, turtle drawings, block shapes) is no icon and stays inline. The language picker's flags (`flag-de`,
`flag-en`, `flag-es`, `flag-dk`, `flag-ru`, `flag-uk`, `flag-tr`, `flag-fr`) are logos with their fixed colours, named
per language in `LanguageSelectionLine.flag`; the chat's fallback avatar is `avatar`.

## Pull requests

The reset went in with the structural pull request. The other blocks come in one pull request, one commit per block, in
this order: `ParsedDraft` (replacing the six draft copies), `Playback`, `FileChoice`, `ModalDialog` for the fullscreen
overlay, icons.

Tests: ParsedDraft's outside-change rule (`DraftText.following`) gets a core unit test and Playback's end and pause
behaviour a client test; the reset is covered by `AnswerNavigation`'s existing core specs and one client case
that a reset button records an `AnswerRestoredEvent`. Icons, dialogs and file choice change no behaviour that a
test should pin (screenshots in the PRs).

## Decisions

- **E1** Outside change of a draft: kept if it reads as the new value, else replaced (also when invalid).
  `TextDraftEditor` additionally keeps an uncommitted draft. *Approved.*
- **E2** A nested editor's reset of part of an answer is an ordinary change, not a history reset. *Approved.*
- **E3** Escape closes every modal; outside click only where the owner opts in. *Approved.*
- **E4** All icons as `UiIcon` files, inline SVG only for drawn content. *Approved.*
