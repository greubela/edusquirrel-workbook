package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

import scala.annotation.tailrec
import scala.util.Random

/** The k-means algorithm in steps, as pure functions of the points and the centres: one step assigns every point to its
  * nearest centre and moves each centre by the [[StepRules]]; it ends when a step changes nothing. Everything shown
  * about a clustering (assignment, WCSS, elbow) is derived from here, never stored.
  */
object KMeans {
  /** The most centres an answer has. */
  val maxK = 10

  /** The most steps [[converged]] takes; a run that has not settled by then stops there. */
  val maxSteps = 100

  /** The index of the centre nearest to `point` (the first of equally near ones); none without centres. */
  def nearest(point: Point[Double], centers: Seq[Point[Double]], distance: DistanceRule): Option[Int] =
    Option.when(centers.nonEmpty)(centers.indices.minBy(i => distance(point, centers(i))))

  /** The cluster of each point, by index of its centre; none for every point without centres. */
  def assign(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule): Seq[Option[Int]] =
    points.map(nearest(_, centers, distance))

  /** Where `rule` puts the centre of `members`; none without members. */
  def center(members: Seq[Point[Double]], rule: CenterRule, distance: DistanceRule): Option[Point[Double]] =
    Option.when(members.nonEmpty)(rule match {
      case CenterRule.Mean => Point(members.map(_.x).sum / members.size, members.map(_.y).sum / members.size)
      case CenterRule.Median => Point(median(members.map(_.x)), median(members.map(_.y)))
      case CenterRule.Medoid => members.minBy(candidate => members.map(distance(candidate, _)).sum)
    })

  private def median(values: Seq[Double]): Double = {
    val sorted = values.sorted
    val middle = sorted.size / 2
    if sorted.size % 2 == 1 then sorted(middle) else (sorted(middle - 1) + sorted(middle)) / 2
  }

  /** The centres after one step. Lloyd assigns all points to the current centres, then moves each centre to its
    * cluster's centre. MacQueen goes through the points in order and moves the centre a point joins to the centre of
    * the points that joined it so far in this step. A centre without points stays where it is.
    */
  def step(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule, rules: StepRules): Seq[Point[Double]] =
    rules.update match {
      case UpdateRule.Lloyd =>
        val clusters = assign(points, centers, distance)
        centers.indices.map(i => center(points.zip(clusters).collect { case (p, Some(`i`)) => p }, rules.center, distance).getOrElse(centers(i)))
      case UpdateRule.MacQueen =>
        points.foldLeft((centers.toVector, Vector.fill(centers.size)(Vector.empty[Point[Double]]))) { case ((moving, joined), p) =>
          nearest(p, moving, distance).fold((moving, joined)) { i =>
            val members = joined(i) :+ p
            (moving.updated(i, center(members, rules.center, distance).getOrElse(moving(i))), joined.updated(i, members))
          }
        }._1
    }

  /** Whether a step leaves the centres where they are. */
  def settled(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule, rules: StepRules): Boolean =
    step(points, centers, distance, rules) == centers

  /** The centres once steps change nothing more, at most after [[maxSteps]] steps. */
  def converged(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule, rules: StepRules): Seq[Point[Double]] = {
    @tailrec def from(current: Seq[Point[Double]], steps: Int): Seq[Point[Double]] = {
      val next = step(points, current, distance, rules)
      if next == current || steps + 1 >= maxSteps then next else from(next, steps + 1)
    }
    from(centers, 0)
  }

  /** The sum of the squared distances of the points to their centres (within-cluster sum of squares); zero without
    * centres or points.
    */
  def wcss(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule): Double =
    points.flatMap(p => nearest(p, centers, distance).map(i => math.pow(distance(p, centers(i)), 2))).sum

  /** `k` start centres: distinct points of the data set or points anywhere within its bounds; fewer when the data set
    * has fewer distinct points, none without points.
    */
  def start(data: ClusterData, k: Int, start: CenterStart, random: Random): Seq[Point[Double]] = start match {
    case CenterStart.DataPoints => random.shuffle(data.points.distinct).take(k)
    case CenterStart.RandomPoints => data.bounds.toSeq.flatMap((low, high) =>
      Seq.fill(k)(Point(low.x + random.nextDouble() * (high.x - low.x), low.y + random.nextDouble() * (high.y - low.y))))
  }

  /** The WCSS of a converged run from start centres on data points for each `k` (the elbow curve); the same data always
    * gives the same curve.
    */
  def elbow(data: ClusterData, ks: Seq[Int], distance: DistanceRule, rules: StepRules): Seq[(Int, Double)] =
    ks.map(k => k -> wcss(data.points, converged(data.points, start(data, k, CenterStart.DataPoints, Random(k)), distance, rules), distance))
}
