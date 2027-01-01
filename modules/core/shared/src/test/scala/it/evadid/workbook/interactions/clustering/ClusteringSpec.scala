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

  test("a search finds for every number of clusters what the algorithm alone finds") {
    val data = ClusterData(points, "x", "y")
    Seq(Hierarchical(2, linkage = Linkage.Complete), KMeans(CenterStart.DataPoints(RandomStart(2, 1)))).foreach { algorithm =>
      val search = ClusterSearch.of(data, algorithm.withK(1))
      assertEquals(search.run(algorithm).steps, algorithm.run(points))
      assertEquals(search.compare(algorithm).results, (1 to 5).map(k => k -> algorithm.withK(k).run(points).last))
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
    val named = ClusterData(Seq(p(1, 2)), "Breite, Höhe", "")
    assertEquals(ClusterData.fromCsv(named.csv), Right(named))
    assertEquals(ClusterData.fromCsv("\uFEFF1;2").map(_.points), Right(Seq(p(1, 2))))
    val renamed = named.withNames(y = "a; b")
    assertEquals(ClusterData.fromCsv(renamed.csv), Right(renamed))
    assertEquals(named.withNames("1", "2,5"), named)
    assertEquals(named.withNames("1", "b").xLabel, "1")
    assert(ClusterData.fromCsv("x;y\n1e200;1").isLeft)
    assertEquals(ClusterData.fromCsv("1,2\n3,4").map(_.points), Right(Seq(p(1, 2), p(3, 4))))
    assertEquals(ClusterData.fromCsv("x;y\n1;zwei"), Left(ClusterDataProblem.NotAPoint("1;zwei")))
    assertEquals(ClusterData.fromCsv("x\n1;2"), Left(ClusterDataProblem.NotTwoNames("x")))
    assertEquals(ClusterData.fromCsv(""), Left(ClusterDataProblem.Empty))
  }

  test("a view shows all points with ticks at multiples of its step, also of one point or far from zero, and stays while single points change") {
    val view = ClusterView.of(Seq(p(-0.7, -0.6), p(0.9, 0.5)))
    assert(view.xTicks.contains(0.0) && view.xTicks.forall(x => (x / view.gridStep - (x / view.gridStep).round).abs < 1e-9))
    assertEquals(ClusterView(p(-0.35, 0), 1.2, 1.2).xTicks.map(ClusterView(p(-0.35, 0), 1.2, 1.2).tickText), Seq("-0.2", "0", "0.2", "0.4", "0.6", "0.8"))
    assertEquals(ClusterView(p(12345, 0), 10, 10).tickText(12346), "12346")
    Seq(Nil, Seq(p(5e6, 5e6)), Seq(p(1e9, 1), p(1e9, 1 + 1e-9)), points).foreach { all =>
      val of = ClusterView.of(all)
      assert(all.forall(of.contains) && of.xTicks.size.max(of.yTicks.size) <= 12, all)
    }
    val empty = ClusterView.of(Nil)
    assertEquals(empty.following(Nil, Seq(p(3, 3))), empty)
    assertEquals(empty.following(Seq(p(3, 3)), Seq(p(3, 3), p(4, 4))), empty)
    assertEquals(empty.following(Nil, points), ClusterView.of(points))
  }

  test("a click removes the point or centre it hits and else adds one, up to the most") {
    val data = ClusterData(points, "x", "y")
    assertEquals(data.toggled(p(2.1, 0), 0.5).points, points.filterNot(_ == p(2, 0)))
    assertEquals(data.toggled(p(5, 5), 0.5).points, points :+ p(5, 5))
    assertEquals(ClusterData(Seq(p(0, 0), p(1, 0), p(1, 0)), "x", "y").toggled(p(0.9, 0), 2).points, Seq(p(0, 0), p(1, 0)), "the nearest one only")
    val full = data.copy(points = Seq.tabulate(ClusterData.maxPoints)(p(_, 0)))
    assertEquals(full.toggled(p(0, 9), 0.5), full)
    val kMeans = KMeans(CenterStart.DataPoints(RandomStart(2, 0)))
    assertEquals(kMeans.withCenterToggled(points.take(2), p(0.1, 0), 0.5).start, CenterStart.Chosen(points.slice(1, 2)))
    val most = Seq.tabulate(maxK)(p(_, 0))
    assertEquals(kMeans.withCenterToggled(most, p(0, 9), 0.5).start, CenterStart.Chosen(most))
  }

  test("a normalised axis has mean 0 and deviation 1; an axis without spread and the other axis stay") {
    val normalized = Normalization(x = true)(ClusterData(Seq(p(1, 5), p(3, 5)), "x", "y"))
    assertEquals(normalized.points, Seq(p(-1, 5), p(1, 5)))
    assertEquals(Normalization(y = true)(normalized), normalized)
    val constant = ClusterData(Seq.fill(3)(p(0.1, 0)), "x", "y")
    assertEquals(Normalization(x = true)(constant), constant)
  }
}
