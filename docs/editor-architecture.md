# Editor architecture: one contract, side panel apart

Every editor follows one contract and works standalone (without a workbook, an exercise or a side panel); editors with
settings form a second, configurable tier. Beside a fullscreen editor, one shell shows what belongs to the **task**
(instruction, task modules, hints, checks) apart from what belongs to the **editor** (Eva's console). The
editors' shared building blocks (reset, `ParsedDraft`, playback, file choice, dialog, icons) are in
[editor building blocks](editor-building-blocks.md); how renderers open editors is in
[workbook interaction architecture](workbook-interaction-architecture.md#renderer-and-editor-boundary). Decisions are marked **(E?)** and
listed at the end.

## Contract (E1, E3)

[`Editor[T]`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/abstractions/Editor.scala) is an
`HtmlAppElement` bound to `answer: Var[T]` (an `InteractionSignals` Var view in a workbook); nothing else writes its
state, and outside changes reach it only through that Var. It may bring its own side tabs (`sideTabs`, e.g. Eva's
console) and ask its owner to show one (`sideTabRequests`). `showsHistory` says it shows its answer's history itself.

Settings that outlive the editor are the user's ([`UserConfig`](../modules/core/shared/src/main/scala/it/evadid/core/datastructures/user/UserConfig.scala)),
changed on the one settings page the user menu opens
([`SettingsPage`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SettingsPage.scala));
editors observe them through Var views and have no settings tab (E3). Everything fixed for the editor's lifetime is a
constructor parameter.

What every editor shares:

- **Parts of the task as plain values.** An editor receives what it needs (requirements, examples), never the whole
  interaction or `initial`; reset comes from `AnswerNavigation` (`AnswerReset`).
- **Feedback stays outside.** Marks such as the mailbox's misplaced mails arrive as a signal from the renderer.
- **No lock (E6).** The never-set `isDisabledState` and every `locked` parameter are gone; a real lock (submission,
  exam) would derive from `InteractionController` and join the contract then.
- **Inline editors** (coordinate plot, `EvaScenarioEditor`, inline compression) follow the contract without the shell,
  where it fits technically (E4).

## Shell (E2, E5)

[`EditorShell`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/EditorShell.scala) (in
`webElements`, knows no workbook) lays out the editor beside one tab column with two sources: first all of the task's
tabs, then all of the editor's (`sideTabs`). Without task tabs it shows only the
editor's, without any tab the editor alone, so an editor is complete standalone.

In a workbook every fullscreen task editor opens through
[`TaskEditorShell`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/workbookEditors/TaskEditorShell.scala)
(usually via `AtomarLineRendering.editorCardLine`): the task's `GradingSidePanel` as the first tab, left out when it
has nothing to show. The shell also shows the answer's history, reset / back / forward / latest
([`AnswerHistory`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/AnswerHistory.scala)), at
the end of the tabs' row, above the editor without tabs; Eva shows the same group in its toolbar instead (E5).

Outside the shell on purpose: the hint chat of a text answer (its answer is the text field, the chat is scaffolding),
the sorting game (a view of its own) and the evacuation flow player (it changes no answer).

## Decisions

| | Question | Decided |
| --- | --- | --- |
| **E1** | Editor contract: one trait · simple + configurable · factory with context | **one trait** (`Editor[T]`); `ConfigurableEditor` went with the settings tab, whose settings moved to the user's settings page; the factory stays possible later |
| **E2** | Side panel: generalise tabs · editor keeps its panels · one shell, two tab sources | **one shell, two tab sources**; all of the task's tabs first, then all of the editor's |
| **E3** | What counts as configuration | **the user's settings, on the settings page** (no settings tab in an editor) |
| **E4** | Do inline editors adopt the contract? | **yes, without shell, where it fits technically** |
| **E5** | Do all editors offer back / forward / latest? | **yes, in the shell, unless an editor's answer speaks against it** |
| **E6** | The never-set lock (`isDisabledState`) | **removed** |
