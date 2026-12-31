package it.evadid.workbook.content

import it.evadid.vm.execution.{ExecutionOutcome, ProgramRun}
import it.evadid.workbook.content.SingleExercise.Address
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import munit.FunSuite

import java.time.LocalDate

class ShapeOfTheDaySpec extends FunSuite {
  private val schedule = ShapeOfTheDay.schedule
  private val (first, last) = (schedule.firstKey, schedule.lastKey)

  test("the workbook offers every day's exercise once, and each sample solution runs to completion and draws its target") {
    val exercises = ShapeOfTheDay.createWorkbook.allInteractionsInThisInstance.collect { case exercise: ProgrammingExercise => exercise }
    assertEquals(exercises.map(_.elementId), schedule.values.toSeq.distinct)
    exercises.foreach { exercise =>
      val solution = exercise.graders.sampleSolution.getOrElse(fail(exercise.elementId.text))
      val run = ProgramRun.of(solution)
      assertEquals(run.outcome, ExecutionOutcome.Completed, exercise.elementId.text)
      assert(run.completedTurtleCommands.nonEmpty, exercise.elementId.text)
      assert(exercise.shapeGraders.nonEmpty, exercise.elementId.text)
    }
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
    assertEquals(ShapeOfTheDay.addressFor(Some(first.toString), today), Some(Address(SiteEditor.Eva, ShapeOfTheDay.page, schedule(first))))
  }
}
