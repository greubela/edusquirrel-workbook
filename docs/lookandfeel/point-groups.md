# Groups of points

In a [`PointGroupsInteraction`](../architecture/workbook-interaction-architecture.md) learners say how many groups the
points of a figure form and colour each point in its group's colour.

- The number of groups is a whole-number field above the figure. There are exactly as many colours to choose from as
  groups are set, so the number is part of the answer and no separate question. It starts at 1, which tells nothing
  about the solution; lowering it turns the points of the groups dropped grey, and raising it again
  brings their colours back.
- A click colours a point, and a stroke with the button held down colours every point it passes, with mouse, touch and
  pen. "Radieren" takes the colour away. On touch screens a stroke starts on a point; elsewhere it scrolls the page.
- Around the points of each group lies an area in its colour, so that a group is seen as an area and not only by colour.
- Without a mouse, Tab reaches each point and Enter or Space colours it; its name says its group.
- A check says how many of the groups set are used and how many points have none. It does not say which points are wrong.
- Colours are those of the [cluster lab](../architecture/cluster-lab.md); one drawing (`PointPlot`) shows the points there,
  here and in the slides of k-nearest neighbours.
