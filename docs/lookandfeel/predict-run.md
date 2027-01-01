# Predict and run

A [`PredictRunInteraction`](../architecture/workbook-interaction-architecture.md) follows its prediction in the same box:
question and prediction, then the program with its result.

- The program stands left, its result right. Until the program runs, a dashed area of the result's height covers the
  result with the Run button and one line: without a prediction “Gib zuerst deine Vorhersage ab.” (the button is
  disabled), then “Nach dem Ausführen kannst du deine Vorhersage nicht mehr ändern.”
- Running shows the result in place of the cover and the prediction below it, as a drawing and the words about it are
  compared one above the other; the program does not move.
- The prediction's own line stays where it is, faded and unusable, its rail included.
- The task text before the prediction asks to read the program without running it and does not say what it draws.
- No other line of the page shows what the program draws: an exercise that starts from the same program shows its
  program only, or beside it the drawing to recreate; what the answer draws is seen in its editor.
