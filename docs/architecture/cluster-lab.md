# Cluster lab: k-means as an editor

The cluster lab (after Daniela Andres' ClusterLabor at kmeans.eu, whose example data sets it ships) clusters a
two-dimensional data set with k-means. Open decisions and the design's status:
[cluster lab design](../project/cluster-lab/design.md).

## Model (core, `workbook.interactions.clustering`)

- The answer of a `ClusteringInteraction` is a `ClusteringAnswer`: the data set (`ClusterDataset.Example`, an unchanged
  example by name, or `Own` points with axis names), the **centres** (the clustering itself; k is their number) and the
  `DistanceRule`, which decides the nearest centre. Nothing derived is stored: the assignment, the WCSS and the elbow
  curve come from `KMeans`.
- `KMeans` holds the algorithm as pure functions: `nearest`/`assign`, `step` (Lloyd or MacQueen, centre at the mean,
  median or medoid, `StepRules`), `converged` (at most `maxSteps`), `wcss`, `start` and `elbow` (a fixed seed per k, so
  a data set always gives the same curve). k-medoids is the centre rule `Medoid`, not an algorithm of its own.
- A step of k-means is a change of the centres like a click: each step is an entry of the answer's history, so the
  history's back and forward step through a run. How a step computes (`StepRules`), how random centres are placed
  (`CenterStart`) and whether regions show are the tool's settings, kept by the open editor only.
- `ClusterData.fromCsv`/`csv` is the one text form, the example files' (`;`, a header with the axes' names); the editor's
  import and export use it. The examples are `resources/workbookresources/clustering/<file>.csv` (`ClusterExample`),
  loaded by the client once per page (`ClusterExamples`, an `EvaDataCache`).
- Normalising an axis scales points and centres alike (`ClusteringAnswer.normalized`) and makes the data set the
  answer's own; there is no normalisation flag.
- The interaction has no grader yet.

## Editor and page (client)

`ClusterLabEditor` shows only the plot (`ClusterPlot`, an SVG with equal scale on both axes; regions as a small canvas
image) with the modes Data, Cluster and Analyze as tabs above it (`EditorModes` with `ClusterLabMode`); each mode has one
side tab built from `SideTabControls`. Data and Cluster change the answer (points, centres, steps); Analyze only reads
it (result, elbow curve, what the other distance rule would change). Playing steps uses `Playback`.

The page `homepage/editor/cluster-lab/` (`SiteEditor.ClusterLab`) edits the free clustering of the hidden
`CreateClusterLabEditorWorkbook`; `?mode=data|cluster|analyze` (`ClusterLabMode`, read through `EditorMode.fromQuery`
like `SimulatorMode`) shows one mode, and `?workbook=…&exercise=…` a clustering exercise beside its task
(`SingleExercise.Opened.Clustering`). The design workbook's section "ClusterLabor" holds a free clustering and the two
moons with two centres. Colours of the clusters: `--cluster-color-0` … `--cluster-color-9` in `generic/colors.css`.
