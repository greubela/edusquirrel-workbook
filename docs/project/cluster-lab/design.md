# Cluster lab: design

Status: design. Built after the recommendations while the decisions below are open; the built state is described in
[cluster lab](../../architecture/cluster-lab.md). Sketch of the first layout: [skizze1-clusterlabor.png](skizze1-clusterlabor.png)
(two modes; the built editor has three).

## Open decisions

1. **Scope.** One partitioning algorithm with four rules (start, centre, distance, update); k-medoids as the centre
   rule "medoid"; steps one by one; regions and the elbow curve. Left out: hierarchical clustering with dendrogram
   (a second result model), silhouette plot, convex hull, image export, grid and axis switches.
2. **Model in core.** `KMeans` as pure step functions (see the architecture guide).
3. **Answer.** Task (data set given, later a grader), state (centres, distance rule, data set: example by name or own
   points), annotation (assignment, WCSS, elbow; never stored), tool setting (step rules, start, regions). Each step is
   a history entry.
4. **Examples.** The eleven CSV files as resources, one CSV reader in core, loaded through `EvaDataCache`.
5. **Grading.** None until a workbook with tasks needs one; candidates: centres given, run settled, WCSS below a bound.
6. **Page and modes.** `cluster-lab` with modes data, cluster, analyze over the shared `EditorModes` (an own enum, as
   the network trainer's modes need generic mode tabs too).
7. **Looks.** Plot left, the side tabs per mode right, built only from `EditorModes`, `SideTabControls`, framed
   choices, the history's buttons and `Playback`; new are `cluster-lab.css` and ten category colours.

## To do

- Dragging a centre (today: click to remove, click to add).
- Playback speed as a user setting (today a fixed half second).
- A catalogue card for the page.
- Licence note for the example data sets and the original concept on the page.
