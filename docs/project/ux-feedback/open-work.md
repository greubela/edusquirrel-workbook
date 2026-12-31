# UX feedback from trial runs: open work

To-dos from trial runs and student feedback on the workbooks. Only open points are listed; a point that gets a design of
its own moves into its own guide in `docs/project/` and is linked from here. Effort is a rough estimate.

## Code editor

| To-do | Effort |
| --- | --- |
| **Errors while typing.** Typing marks the rest of the code red and the error message covers the target drawing; students also ask for error explanations they understand. Design: [latest results and diagnostics while typing](../latest-results-while-typing.md). | larger |
| **Class diagram of an unreadable draft.** With an unclosed bracket the parser no longer reads the class, so the UML view shows only an empty module box. Needs fault-tolerant structure recognition in the parser. | medium |
| **More VS Code shortcuts.** Formatting and Ctrl+click exist; find out which others students miss. | small each |
| **Java syntax coverage.** Not every Java construct is accepted; extend where students run into gaps. | ongoing |
| **Reproduce in the browser:** text selection errors other than an invisible selection; code missing after reopening a task; lines jumping when clicking through the code. Fix what still happens. | small |

## LLM hints

| To-do | Effort |
| --- | --- |
| Hints are of little use after working locally and logging in later. Investigate. | medium |
| A language guide for the model (the task chat names the languages, but gives no guide for them). | medium |
| After a deploy, check that hints arrive with the configured model list (`OPENAI_MODEL`, see `LlmCompletion`). | small |

## Editor tutorial and monks workbook

Instead of many hints in task texts, the editors get a tutorial told as a picture story.

| To-do | Effort |
| --- | --- |
| **Editor tutorial as a picture story**, explaining among others turtle commands (`penUp`, `setPosition`) through the class diagram, the flowchart and the reset button. | medium, content |
| **Rework the monks workbook** (on hold, not used until then). Feedback to address: the Koch template `koch(270, 3)` does not match its text (three curves of depth 2); tower task 1 is hard to understand; some questions have answers that are a matter of definition; texts are written from the author's view and lack definitions (the English version did not help); stories part 2 are confusing and laborious; the Minecraft "next" button is hard to find; "The diagrams" did not work; tasks should be more stepwise, with more multiple-choice questions. | large, content |

## Other bugs and wishes

| To-do | Effort |
| --- | --- |
| **Safari:** submitting failed, students had to switch to Chrome. Reproduce. | unclear |
| **Snap, chapter 3, tasks 3 and 4** suddenly could no longer be edited. Investigate. | unclear |
| **Attempt counter** as part of the interaction configuration. There is no "partly correct" result. | medium |
| **Figure in colour instead of black and white** (splitting at crossings is done). The turtle preview ignores colours too; ideas: a "coloured" area below the preview that shows it in colour on mouse-over, or a tooltip with the coloured SVG. | medium |
| **Image editor for sketch tasks.** "Sketch the output, e.g. in Paint" (PRIMM 2.1 and similar) needs a drawing field instead of a text field. | medium to large |
| **Feedback on a task:** a tile in the interaction panel (thumbs up/down and free text), or a "study mode" in the user config that shows the feedback section after every interaction. Replaces PRIMM's per-task survey, which was not migrated. | medium |
| **The preview gives the result away:** the output is visible before the prediction task is done (PRIMM 2.2). Idea: a covered preview line with a button that shows the real preview full screen. | small to medium |
| **Author in the title bar.** A workbook's author (e.g. Maximilian Droste for PRIMM) shows in the workbook's title bar instead of a credits text in the overview. | small |
| **Make the place of grading more obvious**, e.g. an arrow fading in beside the panel that points to the check button when nobody checks for 10 s after answering. Designed in its own thread. | medium |
| **Low-threshold keyword check:** an accepted answer that counts when the text contains one of its words, ignoring case ("farb", "colo", "farve"), as a cheap alternative to LLM grading of short answers. | small |

## Unclear: ask before working on these

- "Page margin like an artifact", Esc in the window, mouse-over when embedded.

## On hold

- Event hat block, flowchart tooltips, run status.
