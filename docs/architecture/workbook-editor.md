# Workbook editor: model, edits and archive

The workbook editor (`homepage/editor/workbook`) lets authors build a workbook without writing Scala. All rules live in
core (`it.evadid.workbook.authoring`) and are tested on the JVM; the client
(`homepage/webElements/workbookEditor`) only renders and binds. What the page looks like:
[workbook editor look](../lookandfeel/workbook-editor.md). Open work:
[workbook editor open work](../project/workbook-editor/open-work.md).

## One format, one rendering, one text lookup

- **Saved format.** The editor's workbook file is exactly what `write[Workbook]` writes and `read[Workbook]` parses
  through `WorkbookElementFactory` ([session data serialization](session-data-serialization.md)); the editor has no
  format of its own.
- **Rendering.** The preview is the page's loaded workbook, rendered by `HtmlRenderFactory` as in the workbook
  (numbers, boxes, previews, feedback panels). The editor keeps the loaded workbook equal to the draft's.
- **Texts.** The draft's texts lie over the loaded language maps (`languageStorage.showUnsavedGroup`), so the page reads
  them through the usual lookup ([language-map texts](language-map-texts.md)).

## Model

- **`WorkbookDraft(workbook, texts, textGroup)`** is the one editor state: the typed `Workbook` is the source of truth
  for structure and ids, and `texts` are the entries of the workbook's language-map group
  ([language maps](language-maps.md)). Authored texts live in the language maps, never inline in the workbook.
- **`DraftHistory`** keeps the drafts before and after the present one for undo and redo; recording a change forgets
  the redo steps, and the number of steps kept is bounded.
- **`WorkbookEdits`**: pure transitions from a draft to the changed draft, or the reason the change is refused. Every
  change of the workbook goes through `changed`, which builds the workbook anew (its constructor checks references) and
  saves it (rejecting two elements with one id); a refused change leaves nothing half applied. Texts and code cannot be
  refused.
- **`WorkbookEditProblem`**: why a change is refused or a file opens only in part, for `WorkbookEdits`,
  `AuthoringField`, `WorkbookArchive` and `WorkbookDraft.unreadableNote`. The client shows its `text`
  (`Message-WorkbookEdit-<case>`, [messages](messages.md#translations)) in the problem bar; only `Failed`, a technical
  failure (a thrown error, a broken invariant), stays untranslated.
- **`WorkbookStructure`** is the one place that knows which elements hold children and how to copy them with other
  children: a section takes boxes, a box takes no boxes. Insert, move and remove use only it.
- **`InsertionSlot(parentId, index)`** names an "add" field.
- **`ElementTemplate`**: one per offered kind of element (box, collapsible instruction, text, image, code display,
  choice, text answer, programming exercise), listed in `ElementTemplate.all` in the dialog's order. Its label and description are
  `workbookEditor/Template-<key>` and `…-<key>Info`; `create` makes a new element with fresh ids and placeholder texts
  in every workbook language. Other element types load, move and keep their configuration but show only their id.
- **`AuthoringField`**: one setting of an element bound to it (`Text`, `Code`, `Program`, `Flag`, `Languages`,
  `Lines`, `Parts`, `OptionalText`), or a remark without control (`Note`). `OptionalText` is a text the element may
  have or not (an answer's explanation): adding it returns its placeholder texts like a new part. Moving a part follows
  one rule (`AuthoringField.movedOrder`); hint cards are a `Parts` list of texts for every element that has them.
  Each kind has one control in the client (`FieldEditors`), used for every element. `Parts` lists an
  element's parts (a choice's answers) with their own fields; adding one returns its placeholder texts with the element
  (`WorkbookEdits.update(draft, element, texts)`, ids from `WorkbookDraft.newTextId`).
- **Texts in several languages** have one editor, `FieldEditors.textTable(draft, rows)`: a `TextRow` per text (label,
  id, kinds, controls), a column per language the workbook offers, an image written for all languages across them
  (`WorkbookDraft.textScopes`). A field's text is a table of one row; a part's texts (an answer and its feedback) share
  one. "+" adds a language to the whole workbook (`WorkbookEdits.addHumanLanguage`). The table is rebuilt only when
  the languages or a text's kind change, so that typing keeps its area. Which parts are open is UI state in a `Var`,
  kept by each part's first text id.
- **Choice and text answer.** Marking a choice's answers right sets its `expected`, as in an assignment; none marked
  is no `expected` (ungraded, noted below the answers), never an empty one. The rule of its answers lives in one place
  in `AuthoringField`: at least one answer, a single choice only one right one (marking one right marks the others
  wrong). Making a choice single keeps only its first right answer; the flag warns of that while several are right
  (`Flag.warning`, label `Field-<key>Warning`). An answer's `ItemFeedback` is two `OptionalText`s
  (`AuthoringField.feedbackFields`, for any item with feedback): `wrongFeedback` ("Rückmeldung bei falscher Zuordnung")
  and `explanation` ("Rückmeldung (richtig zugeordnet)"); both move with it. Hint cards are edited as a list. A text answer's accepted spellings are one per line, the same in every language; none leaves it unchecked.
  Its explanation, where it is checked, is an `OptionalText`, and it has hint cards like a choice. Accepted
  numbers and LLM help are kept, not edited.
- **Ids.** New ids are generated from the workbook id and a stem, can be edited and are checked for uniqueness.
  Renaming an element updates every reference; answers are stored by element id, so renaming an element of a used
  workbook loses its answers.

## Draft, download and opening

- The draft is kept in the browser and restored on reload (`WorkbookEditorState.start`).
- **Download** (`WorkbookArchive`): a ZIP holding `<workbook id>.evaworkbook` and the workbook's language maps as
  `languageMaps/<group>/map-<language>.json` in the authored vocabulary (`map-universal.json` for entries of all
  languages). Texts the workbook no longer uses are left out.
- **Open**: a new empty workbook, such a ZIP or a bare `.evaworkbook` file, or a copy of a catalogue workbook with its
  loaded texts.

## Tests

`WorkbookEditsSpec` covers the edits and the archive; see the [test guide](../workflow/tests.md) for commands.
