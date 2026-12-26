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
Panels and cards use `--radius-md`, the controls inside them `--radius-sm`.

UML classes have square corners; rounded corners are for object cards only.

## Programming exercise line

The overview line of an editable exercise (`ProgrammingExerciseLine`) starts with the program card: the whole program
(as class mode shows it), which opens the editor when clicked, above one bar with the project's download per language
and its upload at the left and Edit, hint and check at the right; hint and check turn into their result, whose details
show on hover and open in the editor on a click (`FeedbackPanels.barControls`), so the line has no feedback panel of its
own. The exercise's previews follow. Framed content in an overview line is at most `--preview-max-height` (`max(160px, 30vh)`) high; a program fades out, other content scrolls, and the [content frame](content-frame.md) shows it whole. `editorConfig.projectUpload` and
`projectDownload` (both on by default) let a teacher ban uploading or downloading, in that bar and in Eva's footer.
A download that would change the program carries a warning sign and lists the changes on hover, like Eva's language tabs.

## Solved exercise

A solved exercise (all checks pass) turns the editor's close button green and makes the turtle drawing glow once,
purely in CSS (`fullscreen.css`).
