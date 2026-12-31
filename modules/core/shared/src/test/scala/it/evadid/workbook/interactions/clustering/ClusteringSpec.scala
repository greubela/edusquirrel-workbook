package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.{ConvexHull, Point}
import it.evadid.workbook.interactions.clustering.ClusterAlgorithm.*
import munit.FunSuite

import scala.util.Random

/** The rules of the clustering algorithms and their figures that the cluster lab draws, and the example files' format. */
class ClusteringSpec extends FunSuite {
  private def p(x: Double, y: Double) = Point(x, y)

  private val points = Seq(p(0, 0), p(2, 0), p(10, 0), p(10, 6), p(13, 0))
  private val euclidean = DistanceRule.Euclidean

  test("a step moves each centre to its cluster's mean, median or medoid; a centre without points stays") {
    val centers = Seq(p(1, 1), p(9, 1), p(50, 50))
    assertEquals(CenterClustering.assign(points, centers, euclidean).clusters, Seq(Some(0), Some(0), Some(1), Some(1), Some(1)))
    assertEquals(CenterClustering.step(points, centers, euclidean, CenterRule.Mean, UpdateRule.Lloyd), Seq(p(1, 0), p(11, 2), p(50, 50)))
    assertEquals(CenterClustering.step(points, centers, euclidean, CenterRule.Median, UpdateRule.Lloyd), Seq(p(1, 0), p(10, 0), p(50, 50)))
    assertEquals(CenterClustering.step(points, centers, euclidean, CenterRule.Medoid, UpdateRule.Lloyd), Seq(p(0, 0), p(10, 0), p(50, 50)))
  }

  test("MacQueen moves a centre as each point joins it, so later points see the moved centre") {
    val line = Seq(p(0, 0), p(4, 0), p(5, 0))
    val centers = Seq(p(1, 0), p(8.9, 0))
    // (0,0) pulls the first centre onto itself and (4,0) to (2,0); (5,0) is then nearer to it (3) than to (8.9,0) (3.9).
    assertEquals(CenterClustering.step(line, centers, euclidean, CenterRule.Mean, UpdateRule.MacQueen), Seq(p(3, 0), p(8.9, 0)))
    // Lloyd assigns (5,0) to the unmoved centres, where (8.9,0) is nearer (3.9) than (1,0) (4).
    assertEquals(CenterClustering.step(line, centers, euclidean, CenterRule.Mean, UpdateRule.Lloyd), Seq(p(2, 0), p(5, 0)))
  }

  test("a run goes from the start centres to where a step changes nothing, the same for the same seed") {
    val steps = KMeans(CenterStart.Chosen(Seq(p(0, 0), p(2, 0)))).run(points)
    assertEquals(steps.head.centers, Seq(p(0, 0), p(2, 0)))
    assertEquals(steps.last.centers, Seq(p(1, 0), p(11, 2)))
    assertEquals(steps.map(_.centers).distinct.size, steps.size)
    assertEquals(KMeans(CenterStart.Chosen(Nil)).run(points), Seq(Clustering(Seq.fill(5)(None), Nil)))
    val medoids = KMeans(CenterStart.DataPoints(RandomStart(2, 7)), DistanceRule.Manhattan, CenterRule.Medoid, UpdateRule.MacQueen)
    assertEquals(medoids.run(points), medoids.run(points))
    assert(medoids.run(points).last.centers.forall(points.contains))
  }

  test("the merges of every linkage equal those by its definition over all pairs of clusters") {
    val random = Random(3)
    val scattered = Seq.fill(40)(p(random.nextDouble(), random.nextDouble()))
    def mean(of: Seq[Point[Double]]) = p(of.map(_.x).sum / of.size, of.map(_.y).sum / of.size)
    for (linkage <- Linkage.values; distance <- DistanceRule.values) {
      def apart(a: Seq[Point[Double]], b: Seq[Point[Double]]): Double = {
        val pairs = for (x <- a; y <- b) yield distance(x, y)
        linkage match {
          case Linkage.Single => pairs.min
          case Linkage.Complete => pairs.max
          case Linkage.Average => pairs.sum / pairs.size
          case Linkage.Centroid => distance(mean(a), mean(b))
        }
      }
      val expected = Iterator.iterate(scattered.map(Seq(_))) { clusters =>
        val Seq(a, b) = clusters.combinations(2).minBy { case Seq(a, b) => apart(a, b) }: @unchecked
        clusters.filterNot(c => c == a || c == b) :+ (a ++ b)
      }.drop(35).next().map(_.toSet).toSet
      val found = Hierarchical(5, distance, linkage).run(scattered).last
      assertEquals(found.members(scattered).map(_.toSet).toSet, expected, s"$linkage $distance")
    }
  }

  test("the figures of a clustering: squares within clusters, silhouette width and hull") {
    val clustering = CenterClustering.assign(points, Seq(p(1, 0), p(11, 2)), euclidean)
    assertEqualsDouble(ClusterQuality.withinClusterSquares(points, clustering), 2.0 + 5 + 17 + 8, 1e-9)
    val pairs = Seq(p(0, 0), p(0, 1), p(10, 0))
    // The two near points: inside 1, outside 10 and √101; the third is alone and counts 0.
    assertEqualsDouble(ClusterQuality.averageSilhouetteWidth(pairs, CenterClustering.assign(pairs, Seq(p(0, 0), p(10, 0)), euclidean), euclidean).get,
      (0.9 + (1 - 1 / math.sqrt(101))) / 3, 1e-9)
    assertEquals(ClusterQuality.averageSilhouetteWidth(points, CenterClustering.assign(points, Seq(p(0, 0)), euclidean), euclidean), None)
    assertEquals(ConvexHull.of(Seq(p(1, 1), p(0, 0), p(2, 0), p(1, 0), p(2, 2), p(0, 2))), Seq(p(0, 0), p(2, 0), p(2, 2), p(0, 2)))
  }

  test("data sets read from the example files' text and back; other text names why it is no data set") {
    val read = ClusterData.fromCsv("Breite in mm;Hoehe in mm\n75.7;160.1 \n70,1;151.3\n")
    assertEquals(read, Right(ClusterData(Seq(p(75.7, 160.1), p(70.1, 151.3)), "Breite in mm", "Hoehe in mm")))
    assertEquals(read.flatMap(data => ClusterData.fromCsv(data.csv)), read)
    assertEquals(ClusterData.fromCsv("1,2\n3,4").map(_.points), Right(Seq(p(1, 2), p(3, 4))))
    assert(ClusterData.fromCsv("x;y\n1;zwei").isLeft)
    assert(ClusterData.fromCsv("").isLeft)
  }

  test("a normalised axis has mean 0 and deviation 1; an axis without spread and the other axis stay") {
    val normalized = Normalization(x = true)(ClusterData(Seq(p(1, 5), p(3, 5)), "x", "y"))
    assertEquals(normalized.points, Seq(p(-1, 5), p(1, 5)))
    assertEquals(Normalization(y = true)(normalized), normalized)
  }
}
