# Guessing a covered picture

In a [`PixelGuessingInteraction`](../architecture/workbook-interaction-architecture.md) learners find out which of
several pixel pictures is covered. The point is to notice that some fields tell more than others.

- A click on a covered field shows its pixel. The pictures the open fields rule out turn grey by themselves, so each
  field shows at once how much it told. A click on a picture that is still possible names it.
- A wrong picture counts as an uncovered field and is marked; the round goes on. There is no losing and no extra rule
  for it.
- The line below counts the fields taken and the pictures left, and once the round is solved says which picture it was.
- The author chooses the picture of each round, so it is the same after every reload; nothing is random. The task is
  solved once every round is, after however many fields: the number is shown, never judged.
- Fields and pictures are buttons, so Tab, Enter and Space play the game too.
