# Cluster lab

The cluster lab (after Daniela Andres' ClusterLabor at kmeans.eu, whose example data sets it ships) is an editor to
explore clustering freely: a two-dimensional data set, k-means, k-medoids and hierarchical clustering. It serves no
exercise, so there is no interaction, no grader and no saved answer; an experiment lasts as long as the page is open, and
its data set is kept by downloading it.

The example data sets (`resources/workbookresources/clustering/`) are by Daniela Andres and André Greubel, licensed under
CC BY-SA 4.0.

## Model (core, `workbook.interactions.clustering`)

- `ClusterExperiment` is all the editor works on: the data set (`ClusterDataset.Example`, an example by name, or `Own`
  points with axis names), the axes to normalise (`Normalization`) and the `ClusterAlgorithm` with its configuration.
- `ClusterAlgorithm` is `KMeans` (start centres, distance, centre rule, Lloyd or MacQueen) or `Hierarchical` (k, distance,
  linkage). The start centres belong to the configuration: drawn at random by a seed (`RandomStart`), on data points or
  anywhere, or chosen, where k is their number. k-medoids is k-means with the centre rule `Medoid`.
- Everything else is derived: a `ClusterSearch` holds what an algorithm needs for the data whatever k is (the merges of a
  hierarchical clustering, `Dendrogram`) and gives a `ClusterRun`, the clusterings from the start to the result
  (`CenterClustering`), or a `ClusterComparison`, one result per k with the elbow (WCSS) and silhouette (ASW) figures
  (`ClusterQuality`).
- Clusters are measured by the textbook formulas; two differ from kmeans.eu: average linkage divides the sum of
  the distances by the number of pairs n1 · n2, where kmeans.eu divides it by n1 + n2, which makes large clusters seem
  farther apart (two clusters of ten points each: 100 pairs, so 5 times as far); the silhouette width uses the chosen
  distance (`ClusterComparison.silhouettes`).
- `ClusterData.fromCsv`/`csv` is the one text form (`;`, a header with the axes' names) for the example files
  (`resources/workbookresources/clustering/<file>.csv`), files opened and saved, and the text field;
  `ClusterDataProblem` says why a text holds no data set.

## Editor and page (client, `webElements.editor.clustering`)

`ClusterLabEditor` shows the drawing in the modes Data, Cluster and Analyze (`EditorModes` with
`ClusterLabMode`); `ClusterLabTabs` holds its side tabs, `ClusterLabRun` the signals derived from the experiment. Data
draws the points as they are and changes them by clicks, while its view stays in place (`ClusterView.following`); the other modes draw them normalised. Cluster moves through a
run with a [`StepPlayer`](editor-building-blocks.md#stepplayer) and its bar; clicks change the start centres only at step 0, as only there they are what is drawn.
Switching the data set or the normalised axes replaces chosen centres by drawn ones, as they had their place among the
old points. The curves over k always use drawn start centres. Every drawing downloads as an image (`SvgImage`).

Every drawing of points, in the lab and in tasks, is one `PointPlot`. What it shows is a value of core, `PointDrawing`:
the points with their group and number, the part of the plane, the size of the points and, each only if given, axes,
hulls, centres with their regions, and a new point with its neighbours. What only makes sense with a part is in that
part (the grid in the axes, the regions in the centres), so that all parts combine freely. The model makes the value
(`ClusterLabDisplay.drawing`, `PointGroupsInteraction.drawing`, `NearestNeighbours.drawing`). Clicks are no part of it:
each caller adds its own and asks `PointPlot.pointer` for the place. In every plane y runs upwards.

The page is `homepage/editor/cluster-lab/` (`SiteEditor.ClusterLab`); `?mode=data|cluster|analyze` shows one mode. It
starts through `EditorPageStartup.withoutAnswers`, which signs nobody in. Colours of the clusters: `--color-cluster-0` …
`--color-cluster-9` in `generic/colors.css`; `ClusterAlgorithm.maxK` is their number.
