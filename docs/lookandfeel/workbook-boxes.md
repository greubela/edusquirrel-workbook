# Text boxes in workbooks

A text box is a text with a short heading and a coloured bar on the left
([`LabeledWorkbookElement`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/display/LabeledWorkbookElement.scala),
built with `LabeledWorkbookElement.text`). Its label type says what the text is
for and sets the colour of the bar and the heading
([`display-elements.css`](../../homepage/css/workbook/display-elements.css)), so that
learners recognise a kind of box across workbooks.
Tasks themselves are task boxes (containers), not text boxes.

**Nothing stands loose in a section.** Every text, picture and task stands in a box with a heading, also the
introduction at the start of a section. Where the content suggests no heading of its own, a generic one will do
("Die Aufgabe", "Darum geht es").

| Label type | Use it for | Colour | Typical heading |
| --- | --- | --- | --- |
| `TermLabel` | A term, concept or worked example to keep: the glossary or definition boxes of printed workbooks | dark grey | "📖 Begriff: Hashfunktion", "Beispiel" |
| `StoryLabel` | A passage of the workbook's running story or scenario that the tasks refer to | dark green | the story's name, e.g. "Hütten-Geschichte" |
| `GoalLabel` | What the learner can do after a part | green | |
| `TaskLabel` | An instruction that frames several steps, e.g. a checklist | blue | |
| `HintLabel` | A general tip or explanation visible to everyone | grey | "Hinweis" |
| `SafetyLabel` | A warning about risk to people or devices | red | "Achtung" |
| `TodoLabel` | Content a migrated workbook does not offer yet | yellow | "ToDo" |
| `TeacherLabel` | Material for teachers, such as the lesson plan or a suggested solution; shown only in the teacher mode (`AccountStatus.usesTeacherMode`); the workbook still reaches every browser, so it is no protection | dark ochre | "Für Lehrkräfte", "Lösungsvorschlag (Lehrkräfte)" |

- **One type per purpose.** Pick the type by what the text does for the learner, not by
  the colour of the source; a new purpose gets a new label type with a colour from
  [`colors.css`](../../homepage/css/generic/colors.css), never a styled text.
- **Short headings.** The heading names the box's content ("Begriff: Nonce"), so a
  learner who scrolls back finds a term by its heading.
- **Task-specific help is not a box.** Tips, sentence starters and partial solutions for
  one task are hint cards on its answer, so that the learner chooses when to see them.
- **Distinct colours.** Every type has a colour of its own, so that boxes of different
  types stay apart when they stand next to each other.
