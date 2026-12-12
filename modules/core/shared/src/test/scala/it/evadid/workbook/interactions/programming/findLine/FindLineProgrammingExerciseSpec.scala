package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.abstractions.InteractionFormat.FindLineInteractionFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** The statement that draws a highlighted line, found by clicking a line of the program written in Python or Java. */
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

  private def chosen(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage, line: Int) =
    FindLineAnswer(Some(ChosenStatement(language, line)))

  test("the statement whose call drew the highlighted line is correct in every language, statements around it are not") {
    // The square's four sides come from one call in a loop, the roof's two sides from two calls.
    val firstRoofSide = FindLineProgrammingExercise("find-roof", house, lineIndex = 4)
    val python = WrittenStatements.of(house, Python).toOption.get
    assertEquals((0 until 6).map(index => python.drawing(index).map(_.startLine)), (Seq.fill(4)(5) ++ Seq(10, 12)).map(Option(_)))
    assertEquals(python.drawing(6), None)
    val grader = firstRoofSide.gradingElements.head
    assert(grader.isCorrect(chosen(Python, 10)))
    // The other roof side, the turn before it, the call of `roof` and no choice at all are wrong.
    Seq(chosen(Python, 12), chosen(Python, 9), chosen(Python, 18), FindLineAnswer.empty).foreach(answer => assert(!grader.isCorrect(answer), answer))

    // A click on a line chooses the innermost statement covering it; the loop's header line chooses the loop.
    assertEquals(python.statementOn(5).map(span => (span.startLine, span.endLine)), Some((5, 5)))
    assertEquals(python.statementOn(4).map(span => (span.startLine, span.endLine)), Some((4, 6)))

    // In Java the same call is found where Java writes it.
    val java = WrittenStatements.of(house, Java).toOption.get
    val lines = java.text.linesIterator.toVector
    val roofSides = lines.indices.filter(lines(_).contains("forward(side * 0.7)")).map(_ + 1)
    assertEquals(roofSides.size, 2, java.text)
    assert(grader.isCorrect(chosen(Java, roofSides.head)))
    assert(!grader.isCorrect(chosen(Java, roofSides(1))))
    val squareSide = FindLineProgrammingExercise("find-square", house, lineIndex = 2).gradingElements.head
    assert(squareSide.isCorrect(chosen(Java, lines.indexWhere(_.contains("forward(side);")) + 1)), java.text)
    assert(squareSide.isCorrect(chosen(Python, 5)))

    // A choice is saved by its language and line.
    val serializer = FindLineInteractionFormat.stateSerializer
    assertEquals(ujson.read(serializer.serialize(chosen(Java, 7))), ujson.read("""{"chosen":{"language":"Java","line":7}}"""))
    assertEquals(serializer.deserialize(serializer.serialize(chosen(Java, 7))), chosen(Java, 7))
  }
}
