# Evacuation workbook: layouts and teaching assumptions

The simulators behind it: [evacuation architecture](../../architecture/workbooks/evacuation.md).

The locker and door tasks use the source's sports hall (`DefaultFloors.dfSportsHall40`, see the
[migration inventory](../../project/digital-workbook-migration.md#evacuation-the-original-sports-hall)) and show the
PDF's locker figure; the other layouts are authored teaching examples. The PDF's 1.2 m door cannot be represented
exactly by 0.5 m cells: the hall's door is two cells, 1.0 m, and the tasks say so. With 40 people the hall's
evacuation time is set by the longest walk, so removing lockers, closing gaps or widening the door change it by at most one step
and only a narrower door slows it; the tasks ask whether that is realistic, as the PDF does. Time conversion follows
the source cell-size/speed assumption, including its simplified treatment of diagonal movement; animation speed is
independent. Construction criteria do not certify reachability or real-world safety. Source newspaper material and
full equivalence remain to be reviewed. PDF page 15 repeats locker-gap instructions under a speed heading; that
apparent source error is not duplicated as another activity.

## Simulator pages

The grid and flow simulators show only the drawing area on the left, with the modes Build and Simulate as tabs above
it like Eva's language tabs; a page or task with one mode shows no tabs. Everything else is in the side tabs of the
mode: Build has Edit (the tools and the selection) and Scenario (load a preset, start over, the area and background,
import and export as text), Simulate has Simulate (the run's settings, playing the run, measurements); the settings
come last. Simulating runs the floor or network as it is at once, and again after each change. Each tab groups its
controls in collapsible cards like the task tab, and captioned inputs stand as a table, caption beside input; number
fields have the number task's step buttons, a choice of a few options is a row of framed choices (the neighbourhood as
icons), buttons are outlined like Eva's toolbar, with an icon where there is one, and the buttons
that move through a run (start, step back, play, pause, step forward) are icons like the answer's history. A tile can be dragged from
"Place a tile" onto the floor; it lands where a click would place it.
