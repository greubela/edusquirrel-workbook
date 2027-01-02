# Controls and layout

Shared components keep look, keyboard behavior and lifetime alike across workbooks and editors. Colours and
dimensions come from the tokens in `homepage/css/generic/` ([CSS styles](../architecture/css-styles.md)).

## Tabs

Tabs are [`HtmlTabbedElement`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/HtmlTabbedElement.scala)
with `HtmlTabElement`s (`homepage/css/generic/controls.css`); only the selected tab's content exists. Every tab has a
`UiIcon` (an SVG in `resources/icons/`, drawn as a CSS mask in the text color; logos keep their colors) and a caption;
where captions do not fit, only the selected tab shows its caption. A structure editor's modes are a second tab list
beside Eva's language tabs (`EvaToolbarControls.tabs`), its commit button at the row's right end.

## Collapsing

Everything that expands and collapses (cards, instructions, feedback details, the navigation, the
classes of Eva's class diagram) uses [`Collapsible`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/Collapsible.scala):
a header or toggle with the shared chevron, `aria-expanded` and a hidden body.

## Buttons

Buttons whose content, availability or busy state follow the answer or a request (Check, Hint, login, mailbox
actions) are [`HtmlButtonElement`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/HtmlButtonElement.scala)s
driven by a signal of `ButtonState` (content, enabled, loading, visible); while loading a button is `aria-busy`, shows
its loading icon if it has one and accepts no click.

## Editor layout

The editor and the side panel touch; their tab panes fill them below the tabs, the structure editors begin
right below the tabs with their heading line (no inner card), and the side panel spaces its cards by `--space-md`.
The side panel is one row of tabs: Aufgabe (the instruction and the task's previews as collapsible cards, one below
the other; a collapsed card shows its first line) · then in the rail's order Test · Tipp · the editor's own (Eva:
Ausgabe) · Einstellungen. It opens on the tab after Aufgabe. The Test tab starts with an overview card
of the tests as dots in their tone (required left, optional right, a ring for a test with visualisations, the
selection bar under the test shown) and the check request, both staying at the top; below it the shown test's
feedback, visualisations, outputs and error as collapsible cards. Things of one kind (tests, visualisations, outputs,
scaffolders) are stepped through with arrows centred on their own line, "Name (n/m)", without arrows for a single one.
When the tests last ran is the overview's tooltip.
Panels and cards use `--radius-md`, the controls inside them `--radius-sm`.

A library's box ends in a quiet text row («24 ungenutzte anzeigen» / «Ungenutztes ausblenden»), not a toggle button.
UML classes have square corners; rounded corners are for object cards only.

## Previews that open their editor

A preview of an answer with a fullscreen editor (a program, a mailbox, a QR code, a sorting board in brief) opens it
when clicked: hovering it frames it and shows "Zum Bearbeiten klicken" over it. Its button stays, for keyboard and
touch. In the mailbox only the messages do so; its folders switch the folder shown, in which the editor then opens.
Previews that are operated themselves (the program a find-line task picks its line in) and read-only ones do not.

## Programming exercise line

The overview line of an editable exercise (`ProgrammingExerciseLine`) starts with the program card: the whole program
(as class mode shows it), which opens the editor when clicked. The line's rail adds a Code row: the project's download
per language and its upload | the link to the exercise alone | Open editor; hints and checks are rows of the rail, like
every interaction's.
The exercise's previews follow. Framed content in an overview line is at most `--preview-max-height` (`max(160px, 30vh)`) high; a program fades out, other content scrolls, and the [content frame](content-frame.md) shows it whole. `editorConfig.projectUpload` and
`projectDownload` (both on by default) let a teacher ban uploading or downloading, in the Code row and in Eva's footer.
A download that would change the program carries a warning sign and lists the changes on hover, like Eva's language tabs.
One that is not possible is disabled and names the errors: what blocks converting, or in the program's own language its syntax errors.
While the program draws lines, the [drawing's files](turtle-drawings.md#download) follow the languages in the same group
after a line, named PNG, SVG and DST; the row stays one line high at a desktop's width.

## Correct by an AI

An AI's verdict may be mistaken, so a test an AI judged correct, and an answer that passed all tests with an AI taking
part, show a lighter green than correct (`--color-background-colored-correct-ai`, `--feedback-correct-ai`) in the
rail, the test list, task points and exercise cards. The Test entry then carries the AI badge of AI hints, scaled down,
on its lower edge; only its tooltip says "Korrekt laut KI" in words, the status word stays "Korrekt".

## Solved exercise

A solved exercise (all checks pass, also by an AI) turns the editor's close button green and makes the turtle drawing glow once,
purely in CSS (`fullscreen.css`).
