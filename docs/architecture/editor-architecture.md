# Editor architecture: one contract, side panel apart

Every editor follows one contract and works standalone (without a workbook, an exercise or a side panel); editors with
settings form a second, configurable tier. Beside a fullscreen editor, one shell shows what belongs to the **task**
(instruction, task modules, hints, checks) apart from what belongs to the **editor** (Eva's console). The
editors' shared building blocks (reset, `TextDraft`, playback, file choice, dialog, icons) are in
[editor building blocks](editor-building-blocks.md); how renderers open editors is in
[workbook interaction architecture](workbook-interaction-architecture.md#renderer-and-editor-boundary).

## Rules

- Follow the element/interaction → renderer → optional editor structure of the
  [interaction architecture](workbook-interaction-architecture.md).
- Create only the selected editor, bind it to the central answer state (through an `InteractionSignals` Var view) and
  release it on unmount; no retained hidden editors and no fullscreen lifecycle interfaces. Observe Var signals instead
  of editor-listener callbacks (an `EditorMode` may hold outward requests such as `switchLanguageCallback`; nothing
  reports back through them); treat all changes alike, without edit/restoration channels or synchronization baselines.
  Panels receive the answer state and task configuration; Eva does not bind or activate them. Run long computations in
  Futures, in workers where supported. Derive UI flags from authoritative state instead of storing copies.

## Contract

[`Editor[T]`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/abstractions/Editor.scala) is an
`HtmlAppElement` bound to `answer: Var[T]` (an `InteractionSignals` Var view in a workbook); nothing else writes its
state, and outside changes reach it only through that Var. It may bring its own side tabs (`sideTabs`, e.g. Eva's
console) and ask its owner to show one (`sideTabRequests`). `showsHistory` says it shows its answer's history itself.

Settings that outlive the editor are the user's ([`UserConfig`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/user/UserConfig.scala)),
changed on the one settings page the user menu opens
([`SettingsPage`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SettingsPage.scala));
editors observe them through Var views. An editor with such settings names their Var (`settings`, an
[`EditorSettings`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/abstractions/EditorSettings.scala):
Eva's programming settings, the evacuation simulators' playback); the shell's settings tab shows that part of the
settings page, each section as a card, and changes the same Var ([user configuration](user-configuration.md)). Everything fixed for the editor's lifetime is a constructor parameter.

What every editor shares:

- **Parts of the task as plain values.** An editor receives what it needs (requirements, examples), never the whole
  interaction or `initial`; reset comes from `AnswerNavigation` (`AnswerReset`).
- **Feedback stays outside.** Marks such as the mailbox's misplaced mails arrive as a signal from the renderer.
- **No lock.** Editors take no `locked` parameter; a real lock (submission, exam) would derive from
  `InteractionController` and join the contract then.
- **Inline editors** (coordinate plot, inline compression) follow the contract without the shell,
  where it fits technically.

## Shell

[`EditorShell`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/EditorShell.scala) (in
`webElements`, knows no workbook) lays out the editor beside its side panel: one tab row, first the task's tab, then all
of the task's other tabs, then all of the editor's (`sideTabs`, a signal: an editor may change them, such as a simulator with its mode), last the
editor's settings if it has any; it opens on the first tab after the task, falls back to it when the chosen tab goes, on the task without others and on the settings only without any other tab. Without task and task tabs it shows only the editor's and the settings, so an editor is complete
standalone.

In a workbook every fullscreen task editor opens through
[`TaskEditorShell`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/workbookEditors/TaskEditorShell.scala)
(usually via `AtomarLineRendering.editorCardLine`) with the task's
[`TaskSidePanel`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/workbookEditors/TaskSidePanel.scala):
the Aufgabe tab with the instruction and the task's side cards as collapsible cards, then the interaction's Test and
Tipp tabs, `SettingsSideTab` last. A task whose one view and one check belong together (find-line) shows the checks
below its cards in the Aufgabe tab instead of a Test tab (`TaskSidePanel.Checks.InTask`); the Aufgabe tab then carries
the overall result's dot. The shell also shows the answer's history, reset / back / forward / latest
([`AnswerHistory`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/AnswerHistory.scala)), at
the end of the tabs' row, above the editor without tabs; Eva shows the same group in its toolbar instead. Every
task editor offers the history unless its answer speaks against it.

Outside the shell on purpose: the hint chat of a text answer (its answer is the text field, the chat is scaffolding),
the sorting game (a view of its own) and the evacuation flow player (it changes no answer).
