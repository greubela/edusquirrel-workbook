# Workbook navigation rail (design, agreed)

Status: design agreed with Andre on 18.12.2026 (sketches 1–4 in the project thread "Navigation links neu gestalten").

The workbook's navigation leaves the header and lives at the screen's edges, so the header holds only the title and
the user menu and scrolls away with the page.

## Left rail (`WorkbookJumpRail`)

One column of rail buttons at the left edge, the language settings on top and the navigation below them
(decision 5), all in the jump buttons' look (grey, white icon, rounded on the right; the hovered or open one dark):

1. **Human language**: the current flag. Opens a **horizontal** strip of all offered flags (decision 1). Partly
   translated languages stay grey and name their coverage in the tooltip, as before.
2. **Programming language** (only when the workbook offers some): the current language's logo. Opens a horizontal
   strip of the offered languages with logo and name (decision 2, same as the flags).

   After a gap, the navigation:

3. **Section** (only with more than one section): the current section's number and its task points. Hovering or
   activating it opens the table of contents beside it: one row per section with number, title and task points; the
   current row is framed. A row selects its section, a point jumps to its task.
4. Previous task, next task, next open task (unchanged).

Menus open on hover and on click or tap, close when the pointer leaves, on Escape, when focus leaves them and after a
choice. The open menu is dark (`--color-text-primary`), like the hovered rail button it grows from.

Login and workbook selection have no rail; their header keeps the flag line.

## Section graph (right edge)

When the workbook's section dependencies (`requiredBefore`, `recommendedBefore`) differ from the plain reading order,
a panel at the right edge draws them as a graph: sections in rows by dependency depth, arrows from each prerequisite,
recommended ones dashed, arrows from finished sections and finished sections green, the current section framed. A
node selects its section and names it on hover. The panel can be closed to a rail button on the right; the page keeps
that choice for the session.

A workbook whose order is linear (no dependencies, or each section requiring exactly the one before) shows neither
graph nor button (decision 3). The rule lives in core: `SectionDependencies`.

## Decisions

1. Flags open horizontally (Andre, 18.12.2026).
2. The programming language opens like the flags (proposed, accepted with "implement as shown").
3. No graph for linear workbooks (Andre, 18.12.2026).
4. Section menu left, graph right, colours and styles reused from the rail and the progress path (Andre, 18.12.2026).
5. Language settings on top; after a gap the navigation: section menu, then the jump buttons (Andre, 18.12.2026).
6. A task's point shows partial progress: interacted once any of its interactions is answered, correct only once all are
   (Andre, 19.12.2026: a task with one solved interaction looked untouched).

## To do

- A navigation element that places the section graph inside a row of the workbook's content instead of at the side
  (Andre, 18.12.2026).
- Optional sections (dashed nodes) once the model can mark a section optional.
