package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

/** Which axes are normalised before clustering. */
final case class Normalization(x: Boolean = false, y: Boolean = false) {
  /** `data` with each chosen axis moved and scaled so that its values have the mean 0 and the standard deviation 1. */
  def apply(data: ClusterData): ClusterData = {
    val (scaleX, scaleY) = (scale(x, data.points.map(_.x)), scale(y, data.points.map(_.y)))
    data.copy(points = data.points.map(p => Point(scaleX(p.x), scaleY(p.y))))
  }

  /** Unchanged where all values are the same, as they have no spread to scale; the deviation computed for them may miss
    * zero by a rounding error. */
  private def scale(chosen: Boolean, values: Seq[Double]): Double => Double = {
    val mean = CenterClustering.mean(values)
    val deviation = math.sqrt(CenterClustering.mean(values.map(value => (value - mean) * (value - mean))))
    if chosen && values.distinct.size > 1 && deviation > 0 then value => (value - mean) / deviation else identity
  }
}

/** All that the cluster lab works on: a data set, which axes are normalised, and an algorithm with its configuration. */
final case class ClusterExperiment(dataset: ClusterDataset, normalization: Normalization, algorithm: ClusterAlgorithm) {
  /** The experiment on another data set or with other axes normalised. Chosen centres have a place among the points as
    * they were, so they give way to random ones.
    */
  def on(dataset: ClusterDataset = dataset, normalization: Normalization = normalization): ClusterExperiment =
    ClusterExperiment(dataset, normalization, algorithm match {
      case kMeans @ ClusterAlgorithm.KMeans(CenterStart.Chosen(centers), _, _, _) if centers.nonEmpty => kMeans.withK(centers.size)
      case other => other
    })

  def configured(change: ClusterAlgorithm => ClusterAlgorithm): ClusterExperiment = copy(algorithm = change(algorithm))
}

object ClusterExperiment {
  /** Where the cluster lab starts. */
  val initial: ClusterExperiment = ClusterExperiment(ClusterDataset.Example(ClusterExample.Smiley), Normalization(),
    ClusterAlgorithm.KMeans(CenterStart.DataPoints(RandomStart(3, 0))))
}
