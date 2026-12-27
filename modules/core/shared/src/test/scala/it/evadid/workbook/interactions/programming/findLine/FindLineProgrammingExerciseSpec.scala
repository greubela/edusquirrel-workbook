package it.evadid.workbook.interactions.programming.findLine

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.abstractions.InteractionFormat.FindLineInteractionFormat
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

/** The statement that draws a highlighted line, found by clicking a line of the program written in Python or Java, or a
  * block of it in Snap.
  */
class FindLineProgrammingExerciseSpec extends FunSuite {
  private val house = ProgrammingState.fromRaw(
    """from turtle import *
      |
      |def square(side: float):
      |    for i in range(4):
      |        forward(side)
      |        left(90)
      |
      |def roof(side: float):
      |    left(45)
      |    forward(side * 0.7)
      |    right(90)
      |    forward(side * 0.7)
      |
      |square(100)
      |penup()
      |goto(0, 100)
      |pendown()
      |roof(100)
      |""".stripMargin, Python, Set(KnownDependencies.turtle))

  private def chosen(language: AppLanguage.ProgrammingLanguage, place: Int) =
    FindLineAnswer(Some(ChosenStatement(language, place)))

  private def source(language: AppLanguage.ProgrammingLanguage) =
    WrittenStatements.of(house, language).toOption.collect { case written: WrittenStatements.Source => written }.get

  test("the statement whose call drew the highlighted line is correct in every language, statements and blocks around it are not") {
    // The square's four sides come from one call in a loop, the roof's two sides from two calls.
    val firstRoofSide = FindLineProgrammingExercise(ElementId("find-roof"), house, lineIndex = 4)
    val python = source(Python)
    assertEquals((0 until 6).map(python.drawing), (Seq.fill(4)(5) ++ Seq(10, 12)).map(Option(_)))
    assertEquals(python.drawing(6), None)
    val grader = firstRoofSide.gradingElements.head
    assert(grader.isCorrect(chosen(Python, 10)))
    // The other roof side, the turn before it, the call of `roof` and no choice at all are wrong.
    Seq(chosen(Python, 12), chosen(Python, 9), chosen(Python, 18), FindLineAnswer.empty).foreach(answer => assert(!grader.isCorrect(answer), answer))

    // A click on a line chooses the innermost statement covering it; the loop's header line chooses the loop.
    assertEquals(python.statementOn(5).map(span => (span.startLine, span.endLine)), Some((5, 5)))
    assertEquals(python.statementOn(4).map(span => (span.startLine, span.endLine)), Some((4, 6)))

    // In Java the same call is found where Java writes it.
    val java = source(Java)
    val lines = java.text.linesIterator.toVector
    val roofSides = lines.indices.filter(lines(_).contains("forward(side * 0.7)")).map(_ + 1)
    assertEquals(roofSides.size, 2, java.text)
    assert(grader.isCorrect(chosen(Java, roofSides.head)))
    assert(!grader.isCorrect(chosen(Java, roofSides(1))))
    val squareSide = FindLineProgrammingExercise(ElementId("find-square"), house, lineIndex = 2).gradingElements.head
    assert(squareSide.isCorrect(chosen(Java, lines.indexWhere(_.contains("forward(side);")) + 1)), java.text)
    assert(squareSide.isCorrect(chosen(Python, 5)))

    // In Snap a block is named by its number in document order: the custom blocks' definitions come first (1 the
    // square's repeat, 2 and 3 inside it, 4 to 7 the roof's turns and sides), then the green flag script (8 the call of
    // `square` … 12 the call of `roof`).
    val snap = WrittenStatements.of(house, SnapLanguage).toOption.collect { case written: WrittenStatements.Blocks => written }.get
    assertEquals(snap.blocks, 12)
    assertEquals((0 until 6).map(snap.drawing), (Seq.fill(4)(2) ++ Seq(5, 7)).map(Option(_)))
    assert(grader.isCorrect(chosen(SnapLanguage, 5)))
    Seq(7, 4, 12).foreach(block => assert(!grader.isCorrect(chosen(SnapLanguage, block)), block))
    assert(squareSide.isCorrect(chosen(SnapLanguage, 2)))
    assert(!squareSide.isCorrect(chosen(SnapLanguage, 1)))

    // A choice is saved by its language and place.
    val serializer = FindLineInteractionFormat.stateSerializer
    assertEquals(ujson.read(serializer.serialize(chosen(Java, 7))), ujson.read("""{"chosen":{"language":"Java","place":7}}"""))
    assertEquals(serializer.deserialize(serializer.serialize(chosen(Java, 7))), chosen(Java, 7))
  }
}
