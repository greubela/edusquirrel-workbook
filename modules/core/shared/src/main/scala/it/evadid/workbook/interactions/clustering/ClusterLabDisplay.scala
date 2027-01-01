package it.evadid.workbook.interactions.clustering

/** What the cluster lab's drawing shows beside the points, as chosen in its Display tab. */
final case class ClusterLabDisplay(regions: Boolean = true, hulls: Boolean = false, grid: Boolean = true, ticks: Boolean = true, names: Boolean = true) {
  /** The drawing of `data` with the clusters found; `centersBy` is the distance to their centres by which the points were
    * assigned, where they were.
    */
  def drawing(data: ClusterData, shown: ClusterView, clustering: Option[Clustering], centersBy: Option[DistanceRule]): PointDrawing =
    PointDrawing(data.points.zip(clustering.fold(data.points.map(_ => None))(_.clusters)).map(DrawnPoint(_, _)), shown, PointDrawing.smallRadius,
      axes = Some(DrawnAxes(data.xLabel, data.yLabel, grid, ticks, names)), hulls = hulls,
      centers = for (found <- clustering; distance <- centersBy) yield DrawnCenters(found.centers, Option.when(regions)(distance)))
}
