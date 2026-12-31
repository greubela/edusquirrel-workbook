# Evacuation workbook: layouts and teaching assumptions

The simulators behind it: [evacuation architecture](../../architecture/workbooks/evacuation.md).

The workbook follows the PDF section by section with its texts word for word (language map `evacuationWorkbook`),
addressing the learner with "du" like the other digital workbooks. Where the PDF sends learners to the grid automaton
or to a load code, the simulator stands in the task, already holding the scenario; the PDF's figures are images, its
tick boxes choices or checkboxes, its graphs coordinate plots. The page 6 III picture is missing in the source and
marked as a ToDo; page 15 IV repeats the locker-gap task and is left out. Tasks of this edition that the PDF lacks
follow in "Weitere Aufgaben".

Pages 8–14 use the source's sports hall (see the
[migration inventory](../../project/digital-workbook-migration.md#evacuation-the-original-sports-hall)). The PDF's
1.2 m door cannot be represented exactly by 0.5 m cells: the hall's door is two cells, 1.0 m, and the door task says
so. The lockers and a wider door barely change the hall's time (the longest walk sets it); the tasks ask whether that
is realistic, as the PDF does. Time conversion follows the source cell-size/speed assumption, including its simplified
treatment of diagonal movement; animation speed is independent. Construction criteria do not certify reachability or
real-world safety.

## Simulator pages

The grid and flow simulators show only the drawing area on the left, with the modes Build and Simulate as tabs above
it, in the same shell as Eva's code editor in its light or dark theme; a page or task with one mode shows no tabs. A floor
larger than the area scrolls below the tabs. Everything else is in the side tabs of the
mode: Build has Edit (the tools and the selection) and Scenario (load a preset, one below the other, start over, the area and background,
import and export as text), Simulate has Simulate (the run's settings, playing the run, measurements); the settings
come last. Simulating runs the floor or network as it is at once, and again after each change. Each tab groups its
controls in collapsible cards like the task tab, and captioned inputs stand as a table, caption beside input; number
fields have the number task's step buttons, a choice of a few options is a row of framed choices (the neighbourhood as
icons), buttons are outlined like Eva's toolbar, with an icon where there is one, and the buttons
that move through a run (start, step back, play, pause, step forward) are icons like the answer's history. A tile can be dragged from
"Place a tile" onto the floor; it lands where a click would place it.
