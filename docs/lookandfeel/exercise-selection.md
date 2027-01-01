# Exercise selection: look

How a "solve at least X of Y" task looks. Its model, navigation and validation are in the
[exercise selection architecture](../architecture/exercise-selection.md).

## Look

- The box shows title and text, then a **goal line**: "Löse mindestens X von Y", X rings that fill green with each
  solved exercise, and "n von X geschafft". Reached: the line turns green, "geschafft – weitere sind freiwillig".
- Below, the exercises as a **gallery of cards**: each card shows the exercise's first preview (for a turtle exercise
  its target drawing in thin lines, so that dense drawings stay readable, `ExercisePreviews`), its title and its status (solved: green frame and tick, lighter green where an AI judged it; tried: "versucht";
  open: plain). Hover changes only the background; the preview is an image that cannot be zoomed or panned.
- A click on a card opens the exercise's editor directly (`TaskEditorShell`, as its Edit button does). Closing returns
  to the gallery.
- With X = 0 the box is an optional deepening: goal line "Freiwillig · übe weiter, so viel du magst", the box's
  interaction bar dashed; its point in menu and path is dashed and it never counts as open.
