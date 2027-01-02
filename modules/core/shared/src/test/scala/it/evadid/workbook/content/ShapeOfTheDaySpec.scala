package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.{MessageArg, MessageText}
import it.evadid.vm.execution.{ExecutionOutcome, ProgramRun}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.content.SingleExercise.Address
import it.evadid.workbook.content.shapes.ShapeExercise
import it.evadid.workbook.elements.structure.ExerciseSelection
import munit.FunSuite

import java.time.LocalDate
import scala.concurrent.duration.*

class ShapeOfTheDaySpec extends FunSuite {
  // It draws about a hundred patterns, which takes a busy CI machine more than munit's 30 seconds.
  override val munitTimeout: Duration = 2.minutes

  private val schedule = ShapeOfTheDay.schedule
  private val (first, last) = (schedule.firstKey, schedule.lastKey)

  test("the workbook offers every day's exercise once, and a sample solution of each program structure runs to completion and draws its target") {
    val choices = ShapeOfTheDay.createWorkbook.sections.flatMap(_.sectionContent).collect { case selection: ExerciseSelection => selection.choices }.flatten
    assertEquals(choices.map(_.exercise.elementId), schedule.values.toSeq)
    assertEquals(choices.map(_.exercise.elementId).distinct.size, choices.size)
    assertEquals(choices.map(_.title).diff(choices.map(_.title).distinct), Nil, "every title names one pattern")

    // Programs that differ only in numbers and texts run alike, so one of them stands for all: running every one takes half a minute.
    def structure(program: ProgrammingState) = program.toPythonCode.replaceAll("\"[^\"]*\"|[-0-9.,\\[\\]\\s]", "")

    choices.map(_.exercise).distinctBy(_.graders.sampleSolution.map(structure)).foreach { exercise =>
      val solution = exercise.graders.sampleSolution.getOrElse(fail(exercise.elementId.text))
      assertEquals(solution, ProgrammingState.fromRaw(solution.toPythonCode, Python, solution.availableDependencies), "the workbook leaves it unread")
      val run = ProgramRun.of(solution)
      assertEquals(run.outcome, ExecutionOutcome.Completed, exercise.elementId.text)
      assert(run.completedTurtleCommands.nonEmpty, exercise.elementId.text)
      assert(exercise.shapeGraders.nonEmpty, exercise.elementId.text)
    }
  }

  test("a title shows a measure between whole numbers as a fraction") {
    def measures(shown: Double) = ShapeExercise.measured("name", "sunflower", shown)(_ => "").title match {
      case MessageText.Entry(_, arguments) => arguments
      case other => fail(other.toString)
    }

    assertEquals(Seq(137.508, 1.41421, 72.0).map(measures), Seq("137\u00a01/2", "1\u00a04/10", "72").map(text => Vector(MessageArg.Code(text))))
  }

  test("the page shows the asked day up to today, else today, and a day without exercise gives way to the first day") {
    val today = schedule.keys.drop(1).head

    def shown(requested: Option[String], on: LocalDate = today) = ShapeOfTheDay.dayShown(requested, on)

    assertEquals(shown(Some(first.toString)), Some(first))
    assertEquals(shown(None), Some(today))
    assertEquals(shown(Some(last.toString)), Some(today))
    assertEquals(shown(Some("5.1.2027")), Some(today))
    assertEquals(shown(Some("2025-01-01")), Some(first))
    assertEquals(shown(None, last.plusDays(1)), Some(first))
    assertEquals(shown(None, first.minusDays(1)), None)
    assertEquals(ShapeOfTheDay.addressFor(Some(first.toString), today), Some(Address(SiteEditor.Eva, ShapeOfTheDay.page, schedule(first), showsWorkbook = false)))
  }

  test("an address opens its own exercise; one of an exercise that does not exist finds none") {
    def found(exerciseId: ElementId) = SingleExercise.find(Address(SiteEditor.Eva, ShapeOfTheDay.page, exerciseId)).map(_.exercise.interaction.elementId)

    assertEquals(found(schedule(last)), Some(schedule(last)))
    assertEquals(found(ElementId("shape-of-the-day-unknown")), None)
  }
}
