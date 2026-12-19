# Workbook editor for authors (design)

**Status: design, not implemented.** Decisions are marked **(W?)** and listed at the end with a recommendation each;
nothing is built before they are agreed.

A page `homepage/workbookEditor/` lets authors build a workbook without writing Scala: its settings, its sections and,
in each section, its boxes (exercise containers) with texts and interactions. The workflow follows Moodle's course
editing: the page looks as learners will see it, "add" fields sit between its parts, and a dialog of templates adds an
element there. The result downloads in the format `WorkbookElementFactory` reads.

## What already fits

- **One saved format.** `write[Workbook]` writes a `SerializedWorkbook` (`rootId`, then every element once as
  `{elementId, elementType, allConstructorFields}`, children as `ElementRef(<type>/<id>)`), and `read[Workbook]`
  parses it through `WorkbookElementFactory.parseAll`. `WorkbookSerializerSpec` pins the round trip. The download is
  exactly this text; the editor needs no format of its own.
- **One rendering.** `HtmlRenderFactory.render(fullInfo, section)` draws a section as the workbook does, with
  numbers (`Workbook.taskNumbers`), boxes, previews and feedback panels. The preview is that rendering.
- **One lookup of texts.** `LanguageTexts` takes `maps: LanguageMapContentId => Option[LanguageMap]`; the editor's
  texts can lie over the loaded maps without a second lookup ([language-map texts](language-map-texts.md)).
- **Shared building blocks:** `HtmlTabbedElement` for the two tabs, `ModalDialog` for the template dialog,
  `Collapsible`, `HtmlButtonElement`, `UiIcon`. Pages without a running workbook start like `SubmissionReviewStartup`.

## What does not fit yet

- Workbooks exist only as Scala factories (`DigitalWorkbookCatalog`, `WorkbookFactory`); the app cannot open a
  workbook from JSON (**W12**).
- Structure renderers draw their children themselves, so the editor cannot put "add" fields between the children of a
  box without a hook in `HtmlExerciseContainerRenderer` and the section rendering.
- Only interactions carry `data-element-id`; boxes and display elements need it too to be selectable.
- Element types have no description of their editable fields; each needs one to be authored (**W4**).

## Page

```
┌──────────────────────────────────────────────────────────────────────────────────────┐
│ Workbook-Editor   Mein Workbook · loops-intro        ← →  Öffnen…  [Herunterladen]  DE EN│
├──────────────────────────────────────────────────────────────────────────────────────┤
│ [Workbook] [Abschnitt bearbeiten]          Abschnitt: (0 Einleitung)(1 Schleifen)(2 …)(+)│
├────────────────────────┬─────────────────────────────────────────────────────────────┤
│ Kasten bearbeiten      │  ABSCHNITT 1  Schleifen                                       │
│ Element-ID loops-square│  [ + Hinzufügen ]                                             │
│ Titel  loopsIntro/…    │  ┏ 1.1 Ein Quadrat mit einer Schleife ━━━━━━━━━━━━━━ ↑ ↓ ⧉ ✕ ┓ │
│   DE  Ein Quadrat …    │  ┃ Zeichne ein Quadrat …          [ + ]                      ┃ │
│   EN  (fehlt)          │  ┃ [Programmieraufgabe]           [ + ]                      ┃ │
│ Inhalt  ⠿ Text  ⠿ Aufg.│  ┗━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┛ │
│ ↑ ↓ Duplizieren Entf.  │  [ + Hinzufügen ]                                             │
│                        │  ┌ 1.2 Wie oft läuft die Schleife? ┐                          │
└────────────────────────┴─────────────────────────────────────────────────────────────┘
```

- **Page bar:** workbook title and id, undo / redo (**W8**), open (**W6**), download (**W5**), page languages.
- **Tab "Workbook"** (settings of the whole workbook): id, text group, title (one field per workbook language),
  authors; offered human and programming languages with their defaults (`LanguageConfig`); the sections as a table:
  number, id, title, required and recommended before (`WorkbookSectionMetadata`), content count, reorder by dragging,
  add, remove, "Bearbeiten →" (selects it and switches tabs).
- **Section selection** (**W2**): chips at the right of the tab row, shared by both tabs; "+" adds a section.
- **Tab "Abschnitt bearbeiten":** on the right the selected section rendered as in the workbook; between the section's
  top-level elements large "+ Hinzufügen" fields, between the children of the selected box small "+" fields. A click
  on a box or element selects it (purple frame, actions ↑ ↓ duplicate remove); hovering only recolours a dashed
  outline, nothing moves. On the left the inspector (**W1**) edits the selection, or the section itself when nothing is
  selected.
- **Template dialog** (Moodle's "Add an activity or resource"): search, tabs Alle / Anzeigen / Interaktionen /
  Strukturen, tiles with icon and name; the bar below shows the hovered template's description and a small preview.
  The title says where the element goes. Templates not allowed there are greyed out (no box inside a box). A click
  inserts the element and selects it.
- **Text fields**, the simplest and most common field: the text id (`<group>/<key>`, prefilled, editable) and one
  field per workbook language, with its kind (plain, Markdown) as in the [language maps](language-maps.md). Missing
  translations are marked; every change shows at once in the preview.

Styles: `homepage/css/workbook-editor.css` after `workbook/workbook.css`; the preview keeps the workbook's styles.
Sketches (rendered mock-ups): Workbook tab, Section tab and template dialog, attached to the design's pull request.

## Model (core, `it.evadid.workbook.authoring`)

All rules live in core and are tested on the JVM; the client only renders and binds.

- **`WorkbookDraft(workbook: Workbook, texts: ParsedTriples, textGroup: String)`** is the one editor state, held in a
  core `State[WorkbookDraft]` with its history for undo / redo. The typed `Workbook` is the source of truth: its
  constructor already checks references, the renderers need it, and the download is `write[Workbook]`. The texts are
  the workbook's language-map entries (`LanguageMapEntry` per id, human language and kind).
- **`WorkbookEdits`**: pure transitions `WorkbookDraft => Either[EditProblem, WorkbookDraft]`: add, move, remove a
  section and set its dependencies; insert a template at a slot, move, duplicate, remove an element; rename an element
  id (updating every reference); set a field; set a text; set the language configuration. An edit that would produce an
  invalid workbook (duplicate id, unresolved content, a box in a box) is refused with its reason, which the editor
  shows; nothing half-applied remains.
- **`InsertionSlot(parentId, index)`** names an "add" field. Structures that hold children (`WorkbookSection`,
  `ExerciseContainer`, `ExerciseGroup`, `TwoColumnPanel`, `CollapsibleInstructionElement`) get one
  `StructureChildren[T]` instance each: their children and a copy with new children. This is the one place that knows
  how to rebuild a structure; insert, move and remove use only it.
- **`ElementTemplate`** (one per offered type, registered in one `ElementTemplates` list beside the factory
  registry): persisted type name, category (display, interaction, structure), label and description ids in
  `interactionEditor`, icon, allowed parents, `create(ids: IdSource, group: String): (WorkbookElement, ParsedTriples)`
  with placeholder texts in every workbook language, and its `fields: Seq[AuthoringField[T]]`.
- **`AuthoringField[T]`**: a typed get / set on the element with a kind the client maps to one control each: `TextId`
  (id plus translations), `Content` (a `WorkbookContent`: text, Markdown, image, code), `ContentList` (choice,
  matching and sorting options), `Number`, `Flag`, `OneOf`. A field kind is implemented once in the client and used by
  every template.
- **Ids.** New element ids are `<workbookId>-<stem>-<n>` like `WorkbookFactory.nextId`; text keys are derived from the
  element id and the field's role (`loopsIntro/loopsSquare-title`). Both can be edited; uniqueness is checked by the
  edit. Changing the id of an already used workbook loses learners' answers (they are stored by element id); the field
  warns.

## Preview and selection (client)

- The editor builds `AllWorkbookInfo(draft.workbook, WorkbookConfig(Some(section)), Map())` and a `FullInfo` with an
  `InteractionController` that has no sync destination: answers in the preview are for trying only and are dropped
  (**W9**). Its `HomepageSignalInfo.texts` reads the draft's texts first, then the loaded maps.
- A `WorkbookAuthoring` value in the `FullInfo` (absent on workbook pages) asks the structure renderers to place a slot
  element between children and to mark each rendered element with `data-element-id`. Workbook pages are unchanged.
- One click handler on the preview root selects the nearest `[data-element-id]`; the selection is an editor `Var`
  (`Option[elementId]`), the frame a class on that element.

## Download and opening

- **Download (W5):** a ZIP with `workbook.json` (`write[Workbook]`, unchanged format) and
  `languageMaps/<group>/map-<language>.json` in the authored vocabulary, ready to drop into
  `resources/languageMaps/eva/`.
- **Open (W6):** new empty workbook; upload of such a ZIP or a bare `workbook.json`; a copy of a catalogue workbook
  (its factory's `createWorkbook` plus its group's loaded texts).
- **Draft (W7):** kept in the browser (IndexedDB, as workbook answers without login), so a reload loses nothing.

## Decisions

| | Question | Options | Recommended |
| --- | --- | --- | --- |
| **W1** | Where are the selected element's settings edited? | **A** inspector column left of the page · **B** a dialog on click · **C** inspector right, page left | **A**: the page stays visible and changes show at once; the user asked for the page on the right |
| **W2** | How is the edited section chosen? | **A** chips in the tab row, shared by both tabs · **B** a dropdown · **C** the workbook's own section path above the page | **A**: always visible, one click; C mixes the editor with learner navigation |
| **W3** | Where do authored texts live? | **A** in the workbook's language-map group (ids in the workbook, texts in `map-<lang>.json`) · **B** inline translations in the workbook JSON (`LanguageMapBasedContent`) | **A**, as asked and as all workbooks do; B would be a second way |
| **W4** | Which element types can be added and edited? | **A** curated templates with typed fields (text, choice, matching, sorting, table, number, checkbox, Likert, reorder, text with grading, display, image, code, structures); others load, move and keep their configuration but show only their id · **B** additionally a raw JSON field for every type · **C** all types with full forms from the start | **A** first; programming exercises with start program and task text in a second step. B is a second, unsafe way; C is too broad for one design |
| **W5** | What is downloaded? | **A** ZIP: `workbook.json` + language maps · **B** only `workbook.json` · **C** two separate downloads | **A**: a workbook without its texts shows only ids |
| **W6** | What can be opened? | **A** new, upload, copy of a catalogue workbook · **B** new and upload only | **A**: copying an existing workbook is the fastest way to learn the editor |
| **W7** | Does the draft survive a reload? | **A** yes, in the browser · **B** no, download to keep | **A** |
| **W8** | Undo / redo | **A** yes, over the draft's history · **B** no | **A**: edits like remove are otherwise destructive |
| **W9** | Is the preview interactive? | **A** yes, with a throwaway controller · **B** static rendering | **A**: authors need to try their tasks; nothing is stored |
| **W10** | Ids | **A** generated, editable, checked for uniqueness · **B** always typed by the author | **A** |
| **W11** | Where is the page linked? | **A** not yet, address only · **B** an entry in the catalogue | **A** for the first pull request |
| **W12** | Can the app open a downloaded workbook? | **A** later: catalogue entries may name a `workbook.json` instead of a factory (one loading path) · **B** not planned | **A** as a follow-up design; out of scope here |

Recorded decisions: none yet.
