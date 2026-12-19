# Eva as a page of its own (design)

**Status: design, not implemented.** Decisions are marked **(P?)** and listed at the end with a recommendation each;
nothing is built before they are agreed.

A sub-page `homepage/evaEditor/` opens Eva fullscreen as a tool of its own: no workbook, no sections or navigation
rail, no task text, no grading, no login. It is for trying things out, teaching in class and converting programs
between Snap, Python, Java and blocks.

## What already fits

- Every editor works standalone by contract ([editor architecture](editor-architecture.md)): `EvaEditor` needs only
  an answer `Var[ProgrammingState]`, its `EvaEditorConfig` and an `EvaEditorEnvironment`, whose `mode` defaults to
  `EditorMode.Standalone()`. `EditorShell` shows it with its own side tabs (settings, console) when there are no task
  tabs.
- Pages without a workbook already start on their own: `SubmissionReviewStartup` shares preheating, mounting and
  language startup with `HomepageStartupLogic`, opens no workbook and signs nobody in. The new page follows it
  (`EvaEditorPageStartup`, container `evaEditorPage`, chosen in `MainApp`).
- Project upload and download (`EvaProjectControls.transfers`) need no exercise; downloads are then named `program`.

## What does not fit yet

Running, the debugger and the answer's history are not Eva's own: they are annotations and history of an exercise in
an `InteractionController` (`ProgramTraceSource.of`, `RequestedAnnotation.of`, `AnswerHistory.of`). Without an exercise
Eva has no Run button, no console, no debugger and no back / forward. Keeping these is the main decision (P1).

## Page

```
┌──────────────────────────────────────────────────────────────────────┐
│ ← EduSquirrel   Eva                                     DE EN  ◐     │  thin page bar
├──────────────────────────────────────────────────┬───────────────────┤
│ [Snap] [Python] [Java] [Blöcke]      Code|Diagr. │ Einstellungen     │
│ ↺ ← → ⇥  ⤒ ⤓                                     │ Konsole           │
│                                                  │                   │
│                     Eva                          │                   │
│                                                  │                   │
└──────────────────────────────────────────────────┴───────────────────┘
```

Eva fills the window as in a workbook's fullscreen editor, with the same toolbar and side tabs; only the page bar is
new (back link to the catalogue, page languages, theme). Styles: `homepage/css/eva-editor-page.css` after
`workbook/workbook.css`.

## Decisions

| | Question | Options | Recommended |
| --- | --- | --- | --- |
| **P1** | How do Run, console, debugger and history work without an exercise? | **A** the page owns one free programming exercise (`ProgrammingExercise.free("eva-editor")`, all libraries, no graders) in its own `InteractionController`; it is never shown, but Eva is created exactly as in a workbook (`WorkbookEvaEditor.environment`) · **B** Eva without exercise: editing, converting, upload/download only; no Run, console, debugger or history · **C** a second run path for Eva without annotations | **A**: one way to run (annotators), no second path; nothing of the workbook is visible. C breaks "one way to do a thing", B leaves out what makes the tool useful |
| **P2** | Does the program survive a reload? | **A** yes: the latest program in the browser, through the same local IndexedDB destination as a workbook without login (`SYNC_LAST`) · **B** no: start fresh, keep work by download | **A**: losing work on reload is the worst surprise; it needs only P1 A's controller and an existing destination |
| **P3** | Languages and start program | **A** all of Eva's languages (Snap, Python, Java, blocks), starting with the free exercise's start program (`ProgrammingStateSnapStructured.mini`) · **B** start in Python with an empty module · **C** language chosen by URL parameter (`?lang=python`) | **A** now; C later if links into a language are wanted |
| **P4** | Page bar | **A** back link, page languages (DE/EN), theme · **B** no bar, Eva alone | **A**: without it there is no way back and no language switch |
| **P5** | Where is the page linked? | **A** an entry in the digital catalogue (`DigitalWorkbookCatalog`, with its own image and texts) · **B** only a link in the classic catalogue · **C** not linked yet, address only | **C** for the first pull request, A once the page has been tried |
| **P6** | Login and saving to the server | **A** none: the page is anonymous · **B** signed-in users keep the program on the server like an answer | **A**: no account infrastructure on the page; B can follow on P1 A without changing the page |

Recorded decisions: none yet.
