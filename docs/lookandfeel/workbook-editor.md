# Workbook editor: page and template dialog

How the workbook editor looks and is used. The model behind it:
[workbook editor architecture](../architecture/workbook-editor.md). The workflow follows Moodle's course editing: the
page shows the workbook as learners will see it, "add" fields sit between its parts, and a dialog of templates adds an
element there.

## Page

- **Frame.** The editor uses the frame of the editor pages (`EditorPage`): page bar with the workbook's title, undo and
  redo, a "File" menu (new, open, copy of a catalogue workbook) and download. The page is linked from the catalogue's
  tools section.
- **Section choice.** A rail at the left edge holds the workbook's section menu (`RailMenu` with `SectionMenu`), listing
  the sections and ending with "add section". Choosing a section opens it in the tab "Section".
- **Tab "Workbook"**: the settings of the whole workbook: id, title per workbook language, authors, offered human and
  programming languages (a click chooses a language, a second click makes it the default), and the sections with
  their dependencies.
- **Tab "Section"**: on the right the chosen section as the workbook renders it; large "add" fields between the
  section's elements and, inside the selected box, small ones between the box's children. A click selects the
  innermost element under the pointer (a solid frame in the accent colour); hovering only recolours a dashed outline,
  nothing moves. On the left a settings column (two thirds of the width, the preview one third), sticky while the page scrolls, edits the selection, or the section when
  nothing is selected, and holds the actions up, down and remove, as icon buttons like everywhere in the editor (the
  section table's rows, a list's parts). An element's generated id stays folded away.
- **Texts**: a table, a row per text and a column per language the workbook offers (flags above), the text's kind
  (plain, Markdown) under its label where several are allowed and its id as the label's tooltip. An image written once
  for all languages spans the columns. Missing translations are marked; each change shows at once in the preview. "+"
  in the last column adds a language to the whole workbook, the same setting as in the tab "Workbook". The table
  scrolls sideways where the column is too narrow for its languages.
- **Lists of parts** (a choice's answers, hint cards): a line per part between soft lines: an arrow, its number and
  first text, its tick boxes, up, down and remove. A click on the line opens the part to its texts in one table and
  its other fields; a part stays open when it moves, and an added part opens. "Add" below the list. "Right" is a tick box; in a single choice ticking one answer unticks
  the others. With no answer ticked a note says the choice is not checked. While several answers are right, a warning
  sign beside "Several answers can be chosen" says in its tooltip that unticking it keeps only the first right answer.
  A text answer's accepted answers are written one per line.
- **Optional texts** (an answer's feedback, a text answer's explanation): "+ <its name>" where it is missing, side by
  side below the part's texts; once added, a row of the table with a remove button under its label. An answer has
  "Rückmeldung bei falscher Zuordnung" (shown when it is chosen wrongly) and "Rückmeldung (richtig zugeordnet)"
  (shown once the choice is right), like an assignment's item.
- A refused change shows its reason until the next change succeeds.
- **Unreadable elements.** A draft or file whose elements partly cannot be read opens anyway; the problem line names
  the unreadable elements. Each shows, in the preview as in the workbook, as a note in the look of a to-do instruction
  ("Element nicht lesbar"), with the reason and the saved JSON folded away. It can be moved and removed, not edited,
  and is saved back unchanged.

## Template dialog

After Moodle's "Add an activity or resource": a search, tabs by kind (all, display, interaction, structure) and a tile
per template with icon and name, coloured by kind. The title says where the element goes; templates not allowed there
are greyed out (no box inside a box). The bar below describes the template under the pointer. A click adds the
element and selects it.

Styles: `homepage/css/workbook-editor.css`; the preview keeps the workbook's styles.
