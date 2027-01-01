# Graph drawings

Boxes with arrows between them, such as Eva's class diagram and a workbook's section graph, are one problem: nodes of
known size and directed edges in, places and courses out. The problem, its solution and its looks are separate, so
each can change alone.

| Part | Where | Role |
| --- | --- | --- |
| [`ElkGraph`](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/graph/ElkGraph.scala) | core | The problem and, with its places filled in, the drawing |
| [`GraphLayout`](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/graph/GraphLayout.scala) | core | A method: `ElkGraph` without places to `ElkGraph` with them |
| [`LayeredLayout`](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/graph/LayeredLayout.scala) | core | The method in use |
| [`ArrowType`](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/graph/ArrowType.scala) | core | Heads and dashes of an arrow (UML's or `Custom`) and its SVG paths |
| [`GraphPane`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/GraphPane.scala) | client | Measures boxes of any content, has them placed and draws the arrows |

- **The model is a part of the [ELK JSON format](https://eclipse.dev/elk/documentation/tooldevelopers/graphdatastructure/jsonformat.html)**, with its names, so that a
  problem can go to another solver and its answer be read: `ElkGraph.write` and `ElkGraph.read`, which answers with the
  reason where a text uses what the model has not (nested graphs, labels, layout options, edges of several ends).
  What a line means or looks like is not part of the problem: `GraphPane.Line` adds it to an edge.
- **Ports bundle edges:** edges starting at one port leave their box as one line, e.g. those from a class to all its
  subclasses or from a section to all that require it. Edges starting at the node itself leave it side by side.
- **Layered layout:** each connected part in layers, a node below all it depends on, ordered for few crossings, lines
  running around boxes; the parts side by side in rows, layers and rows broken at the available width. It is direct
  arithmetic without randomness, so equal diagrams look equal and a change moves little. `LayeredLayout.layers` is
  also the rule for the columns of the section path (`SectionDependencies.rows`).
- **When it runs:** `GraphPane` lays out when a box's size, the boxes, the lines or its width change, not for other
  changes of a box's content.

## Open

- A step after the layout that makes drawings more compact (`ElkGraph` to `ElkGraph`).
- Further methods beside the layered one.
- Moving boxes by hand, as in BlueJ: the moved places would be kept with the drawing.
