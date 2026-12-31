package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.io.JsonText
import munit.FunSuite

/** The rules of a k-means step that saved answers and their derived clusterings depend on, the example files' text
  * format and the answer's saved form.
  */
class KMeansSpec extends FunSuite {
  private def p(x: Double, y: Double) = Point(x, y)

  private val points = Seq(p(0, 0), p(2, 0), p(10, 0), p(10, 6), p(13, 0))
  private val euclidean = DistanceRule.Euclidean

  test("a Lloyd step moves each centre to its cluster's mean, median or medoid; a centre without points stays") {
    val centers = Seq(p(1, 1), p(9, 1), p(50, 50))
    assertEquals(KMeans.assign(points, centers, euclidean), Seq(Some(0), Some(0), Some(1), Some(1), Some(1)))
    assertEquals(KMeans.step(points, centers, euclidean, StepRules(CenterRule.Mean)), Seq(p(1, 0), p(11, 2), p(50, 50)))
    assertEquals(KMeans.step(points, centers, euclidean, StepRules(CenterRule.Median)), Seq(p(1, 0), p(10, 0), p(50, 50)))
    assertEquals(KMeans.step(points, centers, euclidean, StepRules(CenterRule.Medoid)), Seq(p(0, 0), p(10, 0), p(50, 50)))
  }

  test("a MacQueen step moves a centre as each point joins it, so later points see the moved centre") {
    val line = Seq(p(0, 0), p(4, 0), p(5, 0))
    val centers = Seq(p(1, 0), p(8.9, 0))
    // (0,0) pulls the first centre onto itself and (4,0) to (2,0); (5,0) is then nearer to it (3) than to (8.9,0) (3.9).
    assertEquals(KMeans.step(line, centers, euclidean, StepRules(update = UpdateRule.MacQueen)), Seq(p(3, 0), p(8.9, 0)))
    // Lloyd assigns (5,0) to the unmoved centres, where (8.9,0) is nearer (3.9) than (1,0) (4).
    assertEquals(KMeans.step(line, centers, euclidean, StepRules()), Seq(p(2, 0), p(5, 0)))
  }

  test("the distance rule decides the assignment; WCSS sums the squared distances; a run ends when nothing moves") {
    val centers = Seq(p(0, 0), p(3, 3))
    assertEquals(KMeans.nearest(p(2.6, 0), centers, DistanceRule.Euclidean), Some(0))
    assertEquals(KMeans.nearest(p(2.6, 0), centers, DistanceRule.Manhattan), Some(0))
    assertEquals(KMeans.nearest(p(1.9, 1.9), centers, DistanceRule.Manhattan), Some(1))
    assertEquals(KMeans.nearest(p(1, 1), Nil, euclidean), None)
    assertEquals(KMeans.wcss(Seq(p(1, 0), p(0, 2)), Seq(p(0, 0)), euclidean), 5.0)
    val settled = KMeans.converged(points, Seq(p(0, 0), p(2, 0)), euclidean, StepRules())
    assert(KMeans.settled(points, settled, euclidean, StepRules()), settled)
    assertEquals(KMeans.elbow(ClusterData(points, "x", "y"), Seq(1, 2), euclidean, StepRules()),
      KMeans.elbow(ClusterData(points, "x", "y"), Seq(1, 2), euclidean, StepRules()))
  }

  test("data sets read from the example files' text and back; other text names why it is no data set") {
    val read = ClusterData.fromCsv("Breite in mm;Hoehe in mm\n75.7;160.1 \n70,1;151.3\n")
    assertEquals(read, Right(ClusterData(Seq(p(75.7, 160.1), p(70.1, 151.3)), "Breite in mm", "Hoehe in mm")))
    assertEquals(read.flatMap(data => ClusterData.fromCsv(data.csv)), read)
    assertEquals(ClusterData.fromCsv("1,2\n3,4").map(_.points), Right(Seq(p(1, 2), p(3, 4))))
    assert(ClusterData.fromCsv("x;y\n1;zwei").isLeft)
    assert(ClusterData.fromCsv("").isLeft)
  }

  test("normalising an axis scales points and centres alike, so each point keeps its cluster") {
    val data = ClusterData(points, "x", "y")
    val answer = ClusteringAnswer(ClusterDataset.Example(ClusterExample.Smiley), Seq(p(1, 1), p(9, 1)))
    val normalized = answer.normalized(data, ClusteringAnswer.Axis.X)
    val ClusterDataset.Own(scaled) = normalized.dataset: @unchecked
    assertEquals(scaled.points.map(_.x), Seq(0.0, 2.0 / 13, 10.0 / 13, 10.0 / 13, 1.0))
    assertEquals(KMeans.assign(scaled.points, normalized.centers, euclidean).map(_.isDefined), Seq.fill(points.size)(true))
    assertEquals(normalized.centers, Seq(p(1.0 / 13, 1), p(9.0 / 13, 1)))
  }

  test("an answer is saved with its example's name or its own points and read back") {
    val answers = Seq(ClusteringAnswer(ClusterDataset.Example(ClusterExample.TwoMoons), Seq(p(1.5, -2)), DistanceRule.Manhattan),
      ClusteringAnswer(ClusterDataset.Own(ClusterData(points, "a", "b"))))
    answers.foreach(answer => assertEquals(JsonText.read[ClusteringAnswer](JsonText.write(answer)), answer))
  }
}
