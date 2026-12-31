package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.core.datastructures.language.LanguageMapContentId
import upickle.default.*

/** How far apart two points are; it decides which centre a point belongs to. */
enum DistanceRule(val label: LanguageMapContentId) derives ReadWriter {
  case Euclidean extends DistanceRule(InteractionEditorLabel.ClusterLab("DistanceEuclidean"))
  case Manhattan extends DistanceRule(InteractionEditorLabel.ClusterLab("DistanceManhattan"))

  def apply(a: Point[Double], b: Point[Double]): Double = this match {
    case Euclidean => a.distanceTo(b)
    case Manhattan => (a.x - b.x).abs + (a.y - b.y).abs
  }
}

/** Where a step of k-means puts a cluster's centre: at the mean or the coordinate-wise median of its points, or at the
  * point of the cluster nearest to all others (its medoid, as k-medoids does).
  */
enum CenterRule(val label: LanguageMapContentId) {
  case Mean extends CenterRule(InteractionEditorLabel.ClusterLab("CenterMean"))
  case Median extends CenterRule(InteractionEditorLabel.ClusterLab("CenterMedian"))
  case Medoid extends CenterRule(InteractionEditorLabel.ClusterLab("CenterMedoid"))
}

/** When a step moves the centres: once all points are assigned (Lloyd) or after each point (MacQueen). */
enum UpdateRule(val label: LanguageMapContentId) {
  case Lloyd extends UpdateRule(InteractionEditorLabel.ClusterLab("UpdateLloyd"))
  case MacQueen extends UpdateRule(InteractionEditorLabel.ClusterLab("UpdateMacQueen"))
}

/** Where new start centres are put: on randomly chosen points of the data set or anywhere among them. */
enum CenterStart(val label: LanguageMapContentId) {
  case DataPoints extends CenterStart(InteractionEditorLabel.ClusterLab("StartDataPoints"))
  case RandomPoints extends CenterStart(InteractionEditorLabel.ClusterLab("StartRandomPoints"))
}

/** How a step of k-means computes the new centres: a setting of the tool, not part of the answer. */
final case class StepRules(center: CenterRule = CenterRule.Mean, update: UpdateRule = UpdateRule.Lloyd)
