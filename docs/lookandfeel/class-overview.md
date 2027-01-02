# Sharing a workbook and the class overview

How sharing and the teacher's overview look. Data and access: [workbook shares](../architecture/workbook-shares.md).

## Sharing (learners)

- The user menu's workbook section offers "Heft-Daten freigeben" to a signed-in online account. A small dialog asks for
  the teacher's mail address or user ID, shares with "Freigeben" and says what happened below the button (shared,
  unknown account, not a confirmed teacher, own account).
- The account page lists the account's shares of every workbook in a table (workbook, teacher with address) with an ×
  per row that withdraws the share at once.

## Class overview (teachers)

- Confirmed teachers find "Klassenübersicht" in the user menu's navigation on the workbook's page. It leads to the
  overview's own page in the site pages' frame (`SitePage`): its bar (back to the workbook, the workbook's title, user
  menu, languages), then the title, a refresh
  button ("Aktualisieren", with the sync icon, like "Sync starten" in the feedback panel) and two tabs. The page signs in
  with the browser's saved login, so it shows the teacher's preferred language
  ([user configuration](../architecture/user-configuration.md)). Answers are read once the user is a confirmed teacher
  and on refresh only; anyone else reads who the page is for.
- **Fortschritt:** a table with one row per learner, ordered by name, and one column per section headed by its number:
  the name, then per section the oval of the section path with its task points, coloured by the learner's progress. A point opens its task in the other tab.
- **Aufgaben:** one task at a time, chosen with the stepper (‹ task name (n/N) ›, as in the hint and test panels), and
  one tile per learner: an element card as the editors' categories use, headed by the name and framed in the colour of
  the learner's progress on the task. Per answered interaction it shows the results of its visible tests as the Test
  tab's overview does (required left, optional right), then the answer as the workbook's line shows it (controls or
  cards), or briefly where that tells more (a slideshow: the furthest slide the learner reached, shrunk, beside its
  number n/N; a find-line exercise: the program alone, in the language the learner chose in and scrolled to the marked
  choice), or as text where the interaction has no such view or its history cannot be read. Where the view marks wrong
  parts, the tile judges the answer itself by the interaction's rules, also where the learner never checked (a board: a
  card per category with a green or red square per item); "Noch nicht bearbeitet" where the learner answered none. The
  brief views are only shown; the controls of the others work on a copy, and where the interaction has an editor, the
  line's button (or a click on the program card) opens the copy in full screen; nothing of it is saved.
