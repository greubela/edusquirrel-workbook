# Sketching with lines

In a [`LineSketchInteraction`](../architecture/workbook-interaction-architecture.md) learners draw straight coloured
lines between the points of a grid, as the drawing of a turtle program consists of them.

- A click on a point begins a line, shown dashed up to the point below the pointer, and a click on another ends it. A
  stroke from one point to the other does the same. Escape drops a line begun.
- There are up to four colours, red, blue, green and yellow, as the exercise sets, and an eraser, which takes away the line clicked. A second line
  between the same points replaces the first.
- The grid is one stop of the Tab key: the arrow keys move over its points, Enter or Space is a click there.
- There are no circles, curves or texts, and no free drawing: lines on a grid are quick to set with a touchpad, and the
  answer stays small.
- A sketch is ungraded. Its main use is a prediction ([predict and run](predict-run.md)).
