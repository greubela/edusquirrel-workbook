package it.evadid.workbook.interactions.imageMarks

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.workbook.abstractions.grading.Verdict
import munit.FunSuite

import scala.concurrent.ExecutionContext

class ImageMarksInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val image = LanguageMapContentId("test/picture")
  private val left = Bounds.fromPoints(Point(0.1, 0.1), Point(0.4, 0.9))
  private val right = Bounds.fromPoints(Point(0.6, 0.1), Point(0.9, 0.9))
  private val task = ImageMarksInteraction(ElementId("marks"), image, areas = Seq(left, right))

  private def at(places: (Double, Double)*): ImageMarksAnswer = ImageMarksAnswer(places.map((x, y) => ImageMark(Point(x, y))))

  test("marks are set, moved, described and removed by their index and stay within the picture") {
    val two = ImageMarksAnswer().mark(Point(0.123456, 0.5)).mark(Point(1.2, -0.1))
    assertEquals(two, at((0.1235, 0.5), (1.0, 0.0)))
    val described = two.describe(1, "a dog ")
    assertEquals(described.move(1, Point(0.5, 2.0)).marks(1), ImageMark(Point(0.5, 1.0), "a dog "))
    assertEquals(described.remove(0).marks, Seq(ImageMark(Point(1.0, 0.0), "a dog ")))
    for (index <- List(-1, 2)) {
      assertEquals(two.remove(index), two)
      assertEquals(two.move(index, Point(0.5, 0.5)), two)
      assertEquals(two.describe(index, "x"), two)
    }
  }

  test("an answer is correct once every area is found, and incorrect with a mark beside them") {
    val cases = List(
      ImageMarksAnswer() -> (Verdict.Incorrect, 0, Set.empty[Int]),
      at((0.2, 0.5)) -> (Verdict.PartiallyCorrect, 1, Set.empty[Int]),
      at((0.2, 0.5), (0.3, 0.5)) -> (Verdict.PartiallyCorrect, 1, Set.empty[Int]),
      at((0.1, 0.1), (0.9, 0.9)) -> (Verdict.Correct, 2, Set.empty[Int]),
      at((0.2, 0.5), (0.5, 0.5), (0.7, 0.5)) -> (Verdict.Incorrect, 2, Set(1)))
    val grader = ImageMarksGrader(task.areas)
    scala.concurrent.Future.traverse(cases) { case (answer, (verdict, found, wrong)) =>
      grader.gradeStateSafe(answer, ExecutionContextInformation.default).map { assessment =>
        assertEquals((assessment.verdict, assessment.data), (verdict, Some(found)))
        assertEquals(task.wrongParts(answer), wrong)
      }
    }
  }

  test("a mark on the edge two areas share finds only one of them") {
    val grader = ImageMarksGrader(Seq(Bounds.fromPoints(Point(0.0, 0.0), Point(0.6, 1.0)), Bounds.fromPoints(Point(0.6, 0.0), Point(1.0, 1.0))))
    grader.gradeStateSafe(at((0.6, 0.5)), ExecutionContextInformation.default).map(assessment =>
      assertEquals((assessment.verdict, assessment.data), (Verdict.PartiallyCorrect, Some(1))))
  }

  test("answers round-trip, and stored ones must fit the exercise") {
    val asking = task.copy(question = Some(image), areas = Nil)
    val serializer = asking.interactionFormat.stateSerializer
    val written = ImageMarksAnswer().mark(Point(0.3, 0.7)).describe(0, " \"Grüße\"\n").mark(Point(0.0, 1.0))
    assertEquals(serializer.deserialize(serializer.serialize(written)), written)
    asking.validateState(written)
    intercept[IllegalArgumentException](task.validateState(written))
    intercept[IllegalArgumentException](asking.validateState(at((1.1, 0.5))))
  }
}
