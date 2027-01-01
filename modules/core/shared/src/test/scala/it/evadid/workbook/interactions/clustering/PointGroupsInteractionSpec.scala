package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

/** The answers and grading of the task that groups points, and the rule of k-nearest neighbours its chapter shows. */
class PointGroupsInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def at(places: (Double, Double)*): Seq[Point[Double]] = places.map(Point(_, _))

  private val task = PointGroupsInteraction(ElementId("groups"), Seq(at((0, 0), (1, 0)), at((9, 0), (9, 1))))

  private def answer(count: Int, groups: Int*): PointGroupsAnswer = PointGroupsAnswer(count, groups.map(group => Option.when(group >= 0)(group)))

  test("points join only groups that exist, and get back the ones a smaller number drops") {
    val start = task.defaultValue
    assertEquals(start.put(0, Some(1)), start)
    assertEquals(start.put(4, Some(0)), start)
    val grouped = start.withCount(3).put(0, Some(0)).put(1, Some(2)).put(2, Some(1)).put(2, None)
    assertEquals(grouped, answer(3, 0, 2, -1, -1))
    val fewer = grouped.withCount(2)
    assertEquals(fewer.assigned, Seq(Some(0), None, None, None))
    assertEquals((fewer.members, fewer.withoutGroup), (Seq(Seq(0), Nil), 3))
    assertEquals(fewer.withCount(3), grouped)
    assertEquals(Seq(0, 99).map(start.withCount(_).count), Seq(1, ClusterAlgorithm.maxK))
  }

  test("an answer is judged by which points are together, whatever the colours") {
    val cases = Seq(
      answer(2, 1, 1, 0, 0) -> Verdict.Correct,
      answer(3, 2, 2, 0, 0) -> Verdict.PartiallyCorrect,
      answer(2, 1, 1, 0, -1) -> Verdict.PartiallyCorrect,
      answer(2, 1, 1, 0, 2) -> Verdict.PartiallyCorrect,
      answer(2, 0, 1, 1, 1) -> Verdict.Incorrect,
      answer(3, 0, 1, 2, 2) -> Verdict.Incorrect,
      answer(1, 0, 0, 0, 0) -> Verdict.Incorrect,
      task.defaultValue -> Verdict.Incorrect)
    Future.traverse(cases)((given_, verdict) => Future.sequence(task.gradingElements.map(_.gradeStateSafe(given_, ExecutionContextInformation.default)))
      .map(found => assertEquals(found.map(_.verdict), Seq(verdict), given_.toString)))
  }

  test("the drawings show a point's group as its colour, and for k neighbours only those numbered") {
    assertEquals(task.drawing(answer(1, 0, 1, -1, 0)).points.map(_.group), Seq(Some(0), None, None, Some(0)))
    val name = LanguageMapContentId("test/group")
    val example = NearestNeighbours(Seq(NeighbourGroup(name, 3, at((2, 0), (5, 0))), NeighbourGroup(name, 0, at((0, 1)))), Point(0.0, 0.0))
    val (one, two) = (example.drawing(1), example.drawing(2))
    assertEquals(one.points, Seq(DrawnPoint(Point(0.0, 1.0), Some(0), Some(1)), DrawnPoint(Point(2.0, 0.0), Some(3)), DrawnPoint(Point(5.0, 0.0), Some(3))))
    assertEquals(one.newPoint, Some(NewPoint(Point(0.0, 0.0), Some(0), at((0, 1)))))
    assertEquals(two.newPoint.flatMap(_.group), None)
  }

  test("a view that fits points in a line still has an area") {
    assertEquals(ClusterView.fitting(at((1, 0), (1, 8))), ClusterView(Point(0.0, 0.0), 2, 8))
    assertEquals(ClusterView.fitting(Nil).width > 0, true)
  }

  test("answers round-trip, and stored ones must fit the points") {
    val serializer = task.interactionFormat.stateSerializer
    val written = answer(2, 2, -1, 0, 1)
    assertEquals(serializer.deserialize(serializer.serialize(written)), written)
    task.validateState(written)
    Seq(answer(2, 0, 0, 1), answer(0, -1, -1, -1, -1), answer(99, -1, -1, -1, -1)).foreach(stored => intercept[IllegalArgumentException](task.validateState(stored)))
  }

  test("the k nearest points assign a new one to the group most of them are in, and to none on a tie") {
    val name = LanguageMapContentId("test/group")
    val example = NearestNeighbours(Seq(NeighbourGroup(name, 0, at((3, 0), (-2, 0), (0, 9))), NeighbourGroup(name, 1, at((0, 1), (0, 20)))), Point(0.0, 0.0))
    assertEquals(example.byDistance.map(_._2), Seq(1, 0, 0, 0, 1))
    assertEquals((0 to 3).map(example.votes), Seq(Seq(0, 0), Seq(0, 1), Seq(1, 1), Seq(2, 1)))
    assertEquals((0 to 3).map(example.winners), Seq(Nil, Seq(1), Seq(0, 1), Seq(0)))
  }
}
