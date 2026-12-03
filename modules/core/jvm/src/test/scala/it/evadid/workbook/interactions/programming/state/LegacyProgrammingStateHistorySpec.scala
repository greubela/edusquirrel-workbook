package it.evadid.workbook.interactions.programming.state

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.history.events.AnswerChangedEvent
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite

/** Histories saved before programming states carried meta information (`src/test/resources/legacy-histories`, the
  * persisted-history references of that schema) are read: their answers keep their program, dependencies and meaning.
  * Only answers have earlier readers: their program runs, saved before `ProgramTrace.main`, are records storage discards,
  * so the references hold none.
  */
class LegacyProgrammingStateHistorySpec extends FunSuite {
  private def history(name: String) = {
    val text = scala.io.Source.fromResource(s"legacy-histories/$name.json")(using scala.io.Codec.UTF8).mkString
    assert(text.contains("\"usesDependencies\""), s"$name is a history of the previous schema")
    InteractionHistoryJson.deserialize(text).toTyped
  }
  private def answers(name: String): Seq[ProgrammingState] =
    history(name).events.values.toSeq.collect { case event: AnswerChangedEvent[?] => event.newState }.collect { case state: ProgrammingState => state }

  test("every saved programming answer of the previous schema is read") {
    Seq("ProgrammingExerciseFormat", "ProgrammingExerciseWithLlmScaffoldingAndGrading", "SortListExerciseFormat",
      "TurtleRecreateShapeInteractionFormat").foreach(name => assert(answers(name).nonEmpty, name))
  }

  test("a legacy Java answer keeps its classes and reads its entry class as module code, as it was written") {
    val java = answers("ProgrammingExerciseWithLlmScaffoldingAndGrading").collect { case state: ProgrammingStateInternalRepresentation => state }
    assertEquals(java.size, 1)
    assert(java.head.toString.contains("public class Drawing {"), java.head.toString)
    assertEquals(java.head.metaInformation, JavaStateMetaInformation(Set.empty))
    assert(java.head.toPythonCode.linesIterator.contains("def square(side: int):"), java.head.toPythonCode)
  }

  test("legacy Snap and BeExpression answers keep their dependencies") {
    val snap = answers("ProgrammingExerciseFormat").collect { case state: ProgrammingStateSnapScalaModel => state }
    assert(snap.nonEmpty && snap.forall(_.availableDependencies == Set(KnownDependencies.turtle)), snap.map(_.availableDependencies).toString)
    val expression = answers("TurtleRecreateShapeInteractionFormat").collect { case state: ProgrammingStateBeExpression => state }
    assert(expression.nonEmpty && expression.forall(_.availableDependencies.contains(KnownDependencies.turtle)), expression.map(_.availableDependencies).toString)
  }
}
