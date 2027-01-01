# Marks in a picture

In an [`ImageMarksInteraction`](../architecture/workbook-interaction-architecture.md) learners click the places a task
asks for instead of describing where they are.

- A mark is a numbered pin whose tip is the place, so the number lies beside what it points at. Pins keep their size
  while the picture grows, also in the [enlarged frame](content-frame.md), where marking works as in the page.
- A click on the picture sets a mark; dragging moves it
  ([`PointerDrag`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/PointerDrag.scala), so mouse,
  touch and pen work alike). Its ✕ shows at the pin while that is hovered or focused.
- Without a mouse, the dashed "+ Mark" button below the picture, also in the enlarged frame, sets a mark in the middle
  and focuses it; the arrow keys move a focused mark, Delete removes it. Removing one moves the later numbers up and
  focuses the mark that takes its number.
- Where the task asks a question, a table below the button has a line of text per mark under that question, and appears
  with the first mark. Without a question the marks are the whole answer.
- After a check, marks beside all places are red, as wrong parts are elsewhere. Places not found are only counted, never
  shown.
- There are no free shapes: a point and a text say as much here, and are easier to set, move and grade.
