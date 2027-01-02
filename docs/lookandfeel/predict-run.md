# Predict and run

A [`PredictRunInteraction`](../architecture/workbook-interaction-architecture.md) is one line of three cards: the
program, the prediction and the result.

- The prediction card holds an interaction as it looks anywhere else: a text field, a choice among up to three small
  drawings named A, B and C, without the axes' names, or a grid to [sketch on with lines](line-sketch.md). Each exercise
  sets which. Its hints stand in the rail, and the rail takes the colour
  of a started task once there is a prediction. Words suit what is to be described, drawings a shape whose typical
  misreadings can stand beside it, a sketch a drawing of few straight lines.
- Until the program runs, a dashed area of the result's height covers the result with the Run button and one line:
  without a prediction “Gib zuerst deine Vermutung ab.” (the button is disabled), then “Nach dem Ausführen kannst du
  deine Vermutung nicht mehr ändern.”
- Running shows the result in place of the cover; the prediction stays beside it, faded and unusable, so both are
  compared side by side and nothing moves.
- The task text before it asks to read the program without running it and does not say what it draws; the question that
  compares both follows it.
- No other line of the page shows what the program draws: an exercise that starts from the same program shows its
  program only, or beside it the drawing to recreate; what the answer draws is seen in its editor.
