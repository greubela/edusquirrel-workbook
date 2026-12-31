# Workbook editor: open work

Status: **design**. The editor exists ([architecture](../../architecture/workbook-editor.md),
[look](../../lookandfeel/workbook-editor.md)); this file lists what is still to be built.

## Open a downloaded workbook in the app

Today a workbook page only opens catalogue workbooks built by Scala factories (`HomepageStartupLogic.loadWorkbookById`
takes catalogue factories). Approach: a catalogue entry may name an `.evaworkbook` file instead of a factory, so there
is one loading path; `read[Workbook]` already parses the file, and its language maps are loaded from the archive's
`languageMaps/<group>/`. Needs a design of its own before it is built.

## More element types

The editor offers display elements, choice, text answer and the programming exercise. Next candidates, each as an
`ElementTemplate` with typed `AuthoringField`s: matching, sorting, table, number, checkbox, Likert and reorder; their
lists of items reuse `AuthoringField.Parts`. New field kinds (a number, one of several values) get one control each in
`FieldEditors`. A start program that is no single text module (Snap projects, several modules) cannot be edited yet.

Open in the two interaction templates, each needing a decision:

- Next step for the choice (decided): editing each answer's explanation (a field of the answer, `ChoiceOption`), its
  optional own feedback, editable hint cards, and a layout proposal for the whole choice editor with screenshots
  (answers stacked or a table with one row per answer).
- Hint cards for the text answer.
- A text answer's explanation can be edited where it exists but not added; accepted numbers (`AcceptedAnswer.Number`)
  cannot be edited.
- A text answer has no task text of its own: the task stands as a text element before it. A template adding both
  would need templates that create several elements.

