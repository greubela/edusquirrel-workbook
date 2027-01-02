# Workbook navigation rail

The workbook's navigation lives at the screen's edges. The header holds the title with the workbook's
authors (`WorkbookMetadata.author`) below it, the user menu and, as an overview of the whole workbook, the section path;
it scrolls away with the page.

## User menu (`DropdownMenuControl`)

The same menu sits in the workbook's header and in the bar of every other page (`SitePage`). Its sections, each under a
label: **Navigation** to the site's pages (`SiteRoute.navigation`: catalogue, shape of the day, Eva IDE, workbook editor;
not the page it is on) and, for a confirmed teacher on a workbook's page, that workbook's class overview; the
**workbook** shown (download, upload, share, reset), only on the workbook's own page; the signed-in **user** (account,
settings, log out). Account and settings open as dialogs on every page (`UserPageDialogs`).

## Left rail (`WorkbookJumpRail`)

One column of rail buttons at the left edge, the language settings on top and the navigation below them,
all in the jump buttons' look (grey, white icon, rounded on the right; the hovered or open one dark):

1. **Human language**: the current flag. Opens a **horizontal** strip of all offered flags. Partly
   translated languages stay grey and name their coverage in the tooltip.
2. **Programming language** (only when the workbook offers some): the current language's logo. Opens a horizontal
   strip of the offered languages with logo and name (same as the flags).
   **Level** (only when the workbook offers levels): the chosen level's number among the offered ones, its name in the
   tooltip. Opens a horizontal strip of the offered levels by name (same as the languages).

   After a gap, the navigation:

3. **Section** (only with more than one section): the current section's number and its task points. Hovering or
   activating it opens the table of contents beside it: one row per section with number, title and task points; the
   current row is framed. A row selects its section, a point jumps to its task.
4. Previous task, next task, next open task (unchanged).

Menus open on hover and on click or tap, close when the pointer leaves, on Escape, when focus leaves them and after a
choice. The open menu is dark (`--color-text-primary`), like the hovered rail button it grows from.

Login and workbook selection have no rail; their header keeps the flag line.

## Section path (header)

Below the title, the progress path shows every section at once, for teachers to keep an overview: each
section an oval with its task points (the same points as the section menu's, `SectionMenu.taskPoints`), below it the
number, for the current section followed by as much of the title as fits; the whole title on hover or focus. Sections
stand side by side in reading order. Where their dependencies are not linear, arrows show them, as in the section graph
but running rightwards and clear of the numbers. An oval or
label selects its section, a point jumps to its task. A small chevron below the path collapses and expands it, with no
text, so it takes little room; the page keeps that choice for the session (`sectionPathCollapsed`).

## Section graph (right edge)

When the workbook's section dependencies (`requiredBefore`, `recommendedBefore`) differ from the plain reading order,
a panel at the right edge draws them as a graph: sections in rows by dependency depth, arrows with rounded corners
from each prerequisite around the sections between, recommended ones dashed, arrows from finished sections and finished sections green, the current section framed. A
node selects its section and names it on hover. The panel can be closed to a rail button on the right; the page keeps
that choice for the session.

A workbook whose order is linear (no dependencies, or each section requiring exactly the one before) shows neither
graph nor button. The rule lives in core: `SectionDependencies`.

## Rules

- A task's point shows partial progress: interacted once any of its interactions is answered, correct only once all
  are (otherwise a task with one solved interaction looks untouched). An interaction whose answer is back at its start
  counts as untouched, on its rail too.

## Open

- A navigation element that places the section graph inside a row of the workbook's content instead of at the side.
- Optional sections (dashed nodes) once the model can mark a section optional. Optional exercise selections already show
  a dashed point ([exercise selection](../architecture/exercise-selection.md)).
