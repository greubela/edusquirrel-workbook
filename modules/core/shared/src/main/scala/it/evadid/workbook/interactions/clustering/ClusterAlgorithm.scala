package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

import scala.util.Random

/** How far apart two points are. */
enum DistanceRule(val label: LanguageMapContentId) {
  case Euclidean extends DistanceRule(InteractionEditorLabel.ClusterLab("DistanceEuclidean"))
  case Manhattan extends DistanceRule(InteractionEditorLabel.ClusterLab("DistanceManhattan"))

  def apply(a: Point[Double], b: Point[Double]): Double = this match {
    case Euclidean => a.distanceTo(b)
    case Manhattan => (a.x - b.x).abs + (a.y - b.y).abs
  }
}

/** Where k-means puts a cluster's centre: at the mean or at the median of its coordinates. */
enum CenterRule(val label: LanguageMapContentId) {
  case Mean extends CenterRule(InteractionEditorLabel.ClusterLab("CenterMean"))
  case Median extends CenterRule(InteractionEditorLabel.ClusterLab("CenterMedian"))

  /** The centre's coordinate among its cluster's `sorted` ones, of which there is at least one. */
  def of(sorted: IndexedSeq[Double]): Double = this match {
    case Mean => sorted.sum / sorted.size
    case Median => (sorted((sorted.size - 1) / 2) + sorted(sorted.size / 2)) / 2
  }
}

/** When a step of k-means moves the centres: once all points are assigned (Lloyd) or after each point (MacQueen). */
enum UpdateRule(val label: LanguageMapContentId) {
  case Lloyd extends UpdateRule(InteractionEditorLabel.ClusterLab("UpdateLloyd"))
  case MacQueen extends UpdateRule(InteractionEditorLabel.ClusterLab("UpdateMacQueen"))
}

/** How hierarchical clustering measures how far apart two clusters are: by their nearest or their farthest points, by the
  * mean over all pairs of their points, or by their means.
  */
enum Linkage(val label: LanguageMapContentId) {
  case Single extends Linkage(InteractionEditorLabel.ClusterLab("LinkageSingle"))
  case Complete extends Linkage(InteractionEditorLabel.ClusterLab("LinkageComplete"))
  case Average extends Linkage(InteractionEditorLabel.ClusterLab("LinkageAverage"))
  case Centroid extends Linkage(InteractionEditorLabel.ClusterLab("LinkageCentroid"))
}

/** `k` start centres drawn at random by `seed`, always the same for the same points. */
final case class RandomStart(k: Int, seed: Long) {
  /** Distinct points of `points`; fewer than `k` where there are fewer. */
  def onDataPoints(points: Seq[Point[Double]]): Seq[Point[Double]] = Random(seed).shuffle(points.distinct).take(k)

  /** Points anywhere in the area of `points`; none without points. */
  def anywhere(points: Seq[Point[Double]]): Seq[Point[Double]] = {
    val random = Random(seed)
    ClusterData.bounds(points).toSeq.flatMap((low, high) =>
      Seq.fill(k)(Point(low.x + random.nextDouble() * (high.x - low.x), low.y + random.nextDouble() * (high.y - low.y))))
  }
}

/** Where k-means starts. */
enum CenterStart {
  case DataPoints(random: RandomStart)
  case RandomPoints(random: RandomStart)
  case Chosen(centers: Seq[Point[Double]])

  def k: Int = this match {
    case DataPoints(random) => random.k
    case RandomPoints(random) => random.k
    case Chosen(centers) => centers.size
  }

  def centers(points: Seq[Point[Double]]): Seq[Point[Double]] = this match {
    case DataPoints(random) => random.onDataPoints(points)
    case RandomPoints(random) => random.anywhere(points)
    case Chosen(centers) => centers
  }
}

/** Points in clusters: the cluster of each point by its index (none while there are no centres) and each cluster's centre. */
final case class Clustering(clusters: Seq[Option[Int]], centers: Seq[Point[Double]]) {
  /** The points of each cluster among `points`, in the order of [[centers]]. */
  def members(points: Seq[Point[Double]]): Seq[Seq[Point[Double]]] = {
    val byCluster = points.zip(clusters).groupMap(_._2)(_._1)
    centers.indices.map(i => byCluster.getOrElse(Some(i), Nil))
  }
}

/** A clustering algorithm with everything it is configured by. What it finds is derived from here and the points, never
  * stored.
  */
sealed trait ClusterAlgorithm {
  /** The number of clusters it looks for. */
  def k: Int

  def distance: DistanceRule

  /** The algorithm looking for `k` clusters instead; chosen centres give way to random ones, as they fit one k only. */
  def withK(k: Int): ClusterAlgorithm

  def withDistance(distance: DistanceRule): ClusterAlgorithm

  /** The clusterings on the way from the start to the result, which is the last one. */
  def run(points: Seq[Point[Double]]): Seq[Clustering]

  /** The result for each of `ks` clusters. */
  def results(points: Seq[Point[Double]], ks: Seq[Int]): Seq[(Int, Clustering)] =
    ks.flatMap(k => withK(k).run(points).lastOption.map(k -> _))
}

object ClusterAlgorithm {
  /** The most clusters there are colours for. */
  val maxK = 10

  final case class KMeans(start: CenterStart, distance: DistanceRule = DistanceRule.Euclidean, center: CenterRule = CenterRule.Mean,
      update: UpdateRule = UpdateRule.Lloyd) extends ClusterAlgorithm {
    override def k: Int = start.k

    override def withK(k: Int): KMeans = copy(start = start match {
      case CenterStart.DataPoints(random) => CenterStart.DataPoints(random.copy(k = k))
      case CenterStart.RandomPoints(random) => CenterStart.RandomPoints(random.copy(k = k))
      case CenterStart.Chosen(_) => CenterStart.DataPoints(RandomStart(k, 0))
    })

    override def withDistance(distance: DistanceRule): KMeans = copy(distance = distance)

    override def run(points: Seq[Point[Double]]): Seq[Clustering] = CenterClustering.run(points, start.centers(points), distance,
      CenterClustering.kMeansStep(points, _, distance, center, update))
  }

  /** k-means whose centres are points of the data set, each cluster's medoid. */
  final case class KMedoids(start: RandomStart, distance: DistanceRule = DistanceRule.Euclidean) extends ClusterAlgorithm {
    override def k: Int = start.k

    override def withK(k: Int): KMedoids = copy(start = start.copy(k = k))

    override def withDistance(distance: DistanceRule): KMedoids = copy(distance = distance)

    override def run(points: Seq[Point[Double]]): Seq[Clustering] = CenterClustering.run(points, start.onDataPoints(points), distance,
      CenterClustering.kMedoidsStep(points, _, distance))
  }

  /** Merges the two nearest clusters, at first single points, until `k` are left. */
  final case class Hierarchical(k: Int, distance: DistanceRule = DistanceRule.Euclidean, linkage: Linkage = Linkage.Single)
    extends ClusterAlgorithm {
    override def withK(k: Int): Hierarchical = copy(k = k)

    override def withDistance(distance: DistanceRule): Hierarchical = copy(distance = distance)

    override def run(points: Seq[Point[Double]]): Seq[Clustering] = results(points, Seq(k)).map(_._2)

    override def results(points: Seq[Point[Double]], ks: Seq[Int]): Seq[(Int, Clustering)] = {
      val merged = dendrogram(points)
      ks.map(k => k -> merged.clustering(points, k))
    }

    def dendrogram(points: Seq[Point[Double]]): Dendrogram = Dendrogram.of(points, distance, linkage)
  }
}
