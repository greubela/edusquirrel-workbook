# Phishing workbook: the original edition, box by box

The native edition is Marvin Kretschmer's `WorkbookPhishing.pdf`, its ten modules and the teacher's opening slide
(`resources/workbookresources/phishing/Arbeitsheft_Phishing/`), word for word in the language map `phishingWorkbook`
(`CreatePhishingWorkbook`). English and Danish are translations of the German original. The pictures are cut from the
PDFs into `resources/workbookresources/phishing/heft/`. Remaining source content:
[migration inventory](../../project/digital-workbook-migration.md).

## Structure

- Section 0 is the opening slide: the scenario and the [mail simulator](../../architecture/email-simulator.md).
- Sections 1 to 4 follow the main workbook. The ten modules come next as sections of their own, in the order the
  module table of section 4 lists them (warning signs 1–4, technical aspects 1–2, going deeper 1–4), followed by the
  main workbook's sections 5 and 6. Warning sign 4 and technical aspect 2 begin with the same tasks and use the same
  language-map entries.
- Every box of the original is a box. An information box is a text with a heading (`LabeledWorkbookElement.text`): scenarios
  are stories (`StoryLabel`), background and definitions are terms (`TermLabel`), „Hinweis“ is a hint and „Achtung“ a
  safety note; pictures that stand in such a box follow it or sit in its text. A task box has a heading
  of its own that says what it is about, which the original lacks; the original's task stands inside word for word, and
  text leading to a task opens the box. Numbering follows the
  workbook-wide rule (sections from 0, `N.M` for boxes with an interaction), so the original's own numbers are left
  out; a reference to a task number follows the native numbering.

## Adaptations

- The mailbox runs in the page (sections 0, 1 and 5) instead of `E-Mail-Postfach.py`, its mails translated into English
  and Danish; going deeper 1 offers the
  practice mailbox for writing one's own phishing mail.
- Answer lines become text fields, tick boxes become scales (one row per statement), and tables keep
  their rows and columns. A table is captioned by its box's title. Fixed answers are graded: the true/false statements in 1.2, the order in 1.3, the
  matching in 1.6, credential kinds, social-engineering attacks, main addresses, trust in addresses, the decoded word,
  encryption of the URLs, file risks and malware kinds.
  Statement 3 of 1.2 says „in aller Regel“, so that it has one clear answer.
- The module table of section 4 is a text without boxes to tick: the section menu already shows which sections were
  worked on. The original's request to tick off a finished module is left out.
- The e-mail picture of 1.6 has numbered boxes where the original has blank ones, so features can be matched to them.
- Suspicious places in a mail are marked in its picture, each with a line of text ([marks in a picture](../image-marks.md)):
  the mails of warning sign 4, technical aspect 2, going deeper 1 and the checklist. They stay ungraded.
- Links the original names as accompanying material open the real targets (warning sign 3). The converter of technical
  aspect 2 runs in the page with the two domains filled in.
- Pictures are image entries below or beside their text instead of inside it: the two display names of warning
  sign 2 stand side by side, the button and QR code of warning sign 3 below the list as examples. The links of task
  7.2 lie in three mails shown above the table (`MailPreview`), since the original's accompanying material
  `W3_versteckte_URLs` is missing (the mails are written for this edition); the rows name the mail and its link text.
- Tables Markdown cannot express are reshaped: the parts of a URL as a two-column table, the two look-alike domains as
  two lines. The ASCII excerpt is one table of three character/code pairs side by side, with a header row.
- Tables written into texts take the shared style of Markdown tables (`digital-workbooks.css`): lines and spacing of the
  answer tables, as wide as their content.
- Yes/no choices in tables are translated: a table cell stores the chosen entry's id, not its text.
- Clear spelling and grammar slips of the original are corrected in all languages.
- Section 0 has a box for teachers (`TeacherLabel`, shown only in the teacher mode) with the lesson plan of
  `Übersicht.txt` and the model solution of the mailbox. Steps for the Python simulator (installing PySide6) are left
  out, because the mailbox runs in the page.
