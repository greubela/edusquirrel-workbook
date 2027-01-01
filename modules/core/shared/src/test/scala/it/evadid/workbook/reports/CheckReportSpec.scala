package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.abstractions.ElementId
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.AssignmentInteractionFormat
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.interactions.assignment.{AssignmentGrader, AssignmentInteraction, AssignmentState}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.reorderExercise.{ReorderInteraction, ReorderInteractionState}
import it.evadid.workbook.interactions.table.{AnswerTableInteraction, EditableTableCell, TableAnswer}
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import munit.FunSuite
import java.time.{LocalDateTime, ZoneOffset}

class CheckReportSpec extends FunSuite {
  private def id(s: String) = LanguageMapContentId(s"test/$s")

  private val matching = AssignmentInteraction.matching(ElementId("check-matching"), None, Seq(id("a"), id("b"), id("c")).map(WorkbookContent.IdBasedContent.apply), Seq(id("x"), id("y")).map(WorkbookContent.IdBasedContent.apply), Some(Seq(0, 1, 0)))
  private val grader = matching.gradingElements.head.asInstanceOf[AssignmentGrader]

  private def answer(rights: Option[Int]*) = AssignmentState(rights)

  private def at(minute: Int) = LocalDateTime.of(2026, 1, 1, 10, minute).toInstant(ZoneOffset.UTC)

  private def history(checks: (AssignmentState, Verdict, Int)*): InteractionHistory[AssignmentInteractionFormat.type] =
    checks.foldLeft(InteractionHistory.empty(AssignmentInteractionFormat)) { case (current, (state, status, minute)) =>
      current.addState(InteractionState(state, UpdateImportance.MAJOR, at(minute)))
        .addGrading(GradingResult(grader, state, GradingFixtures.assessed(status, at(minute), data = Some(0))))
    }

  test("failed checks are counted until the first passed one; only the current answer is marked and counts as assessed") {
    val checks = Seq(
      (answer(Some(1), Some(1), None), Verdict.PartiallyCorrect, 1),
      (answer(Some(0), Some(0), Some(1)), Verdict.Incorrect, 2),
      (answer(Some(0), Some(1), Some(0)), Verdict.Correct, 3),
      (answer(Some(0), Some(1), Some(1)), Verdict.PartiallyCorrect, 4))
    val report = CheckReport(matching, history(checks *))
    assert(report.tracked)
    assertEquals(report.failedChecks, 2)
    assertEquals(report.attempts, 3, "checks after the first passed one do not count")
    // Unconnected statements are no mistakes.
    assertEquals(report.wrongParts, Set(2))
    assert(report.assessed)
    val changed = history(checks *).addState(InteractionState(answer(Some(0), None, None), UpdateImportance.MINOR, at(5)))
    assertEquals(CheckReport(matching, changed).wrongParts, Set.empty[Int])
    assertEquals(CheckReport(matching, changed).failedChecks, 2)
    assert(!CheckReport(matching, changed).assessed)
  }

  test("execution errors are no checks; automatically graded interactions are not tracked, but their wrong parts are marked") {
    val crashed = answer(Some(1), None, None)
    val errored = CheckReport(matching, InteractionHistory.empty(AssignmentInteractionFormat)
      .addState(InteractionState(crashed, UpdateImportance.MAJOR, at(1)))
      .addGrading(GradingResult(grader, crashed, GradingFixtures.failed("crash", at(1)))))
    assertEquals(errored, CheckReport(tracked = true, 0, solved = false, assessed = false, Set.empty))
    val board = AssignmentInteraction.sortingImmediateFeedback(ElementId("check-board"), Seq(id("x"), id("y")).map(WorkbookContent.IdBasedContent.apply),
      Seq((WorkbookContent.IdBasedContent(id("a")), 0, id("wrongA")), (WorkbookContent.IdBasedContent(id("b")), 1, id("wrongB"))))
    assertEquals(CheckReport(board, InteractionHistory.empty(board.interactionFormat)), CheckReport.untracked)
    val boardGrader = board.gradingElements.head
    val misplaced = AssignmentState(Seq(Some(1), None))
    val judged = InteractionHistory.empty(AssignmentInteractionFormat).addState(InteractionState(misplaced, UpdateImportance.MAJOR, at(1)))
      .addGrading(GradingResult(boardGrader, misplaced, GradingFixtures.assessed(Verdict.Incorrect, at(1), data = Some(0))))
    assertEquals(CheckReport(board, judged), CheckReport(tracked = false, 0, solved = false, assessed = true, Set(0)))
  }

  test("wrong parts name wrong options, filled wrong cells and misplaced items only") {
    val choice = WorkbookContentChoiceInteraction.of(ElementId("choice"), id("q"), (0 until 3).map(index => id(s"o$index")),
      multiple = true, expected = Some(Seq(0)))
    val selected = (0 until 3).foldLeft(choice.defaultValue)((state, index) => choice.select(state, index, index != 1))
    assertEquals(choice.wrongParts(selected), Set(2))

    val table = AnswerTableInteraction(ElementId("table"), id("caption"), Seq(id("r1"), id("r2"), id("r3")), Seq(id("c")),
      Seq("1", "2", "3").map(value => Seq(EditableTableCell(Some(AcceptedAnswer.spellings(value))))))
    assertEquals(table.wrongParts(TableAnswer(Seq(" 1 ", "", "4"))), Set(2))

    val reorder = ReorderInteraction.texts(ElementId("reorder"), Seq("a", "b", "c", "d", "e").map(id))
    // Moving item 4 to the front shifts all others, but only item 4 is misplaced.
    assertEquals(reorder.wrongParts(ReorderInteractionState(Seq(4, 0, 1, 2, 3))), Set(4))
  }

  private val secondGrader = AssignmentGrader(Seq(1, 0, 1), 2)
  private val multiple = new AssignmentInteraction(ElementId("multiple-checks"), None, matching.items, matching.categories, matching.expected) {
    override val gradingElements = Seq(grader, secondGrader)
  }

  test("check completion uses the latest grader time and the earliest successful answer regardless of arrival order") {
    val earlyPass = answer(Some(0), Some(1), Some(0))
    val latePass = answer(Some(0), Some(1), None)
    val before = answer(Some(1), Some(0), None)
    val after = answer(Some(1), Some(0), Some(1))
    val initial = Seq(earlyPass, latePass, before, after).zipWithIndex.foldLeft(InteractionHistory.empty(AssignmentInteractionFormat)) {
      case (current, (value, index)) => current.addState(InteractionState(value, UpdateImportance.MAJOR, at(index)))
    }
    // Either answer can pass first; either grader can finish last.
    Seq(earlyPass -> latePass, latePass -> earlyPass).foreach { (firstPass, secondPass) =>
      val results = Seq(
        (firstPass, grader, Verdict.Correct, 3), (firstPass, secondGrader, Verdict.Correct, 6),
        (secondPass, grader, Verdict.Correct, 9), (secondPass, secondGrader, Verdict.Correct, 8),
        (before, grader, Verdict.Incorrect, 4), (before, secondGrader, Verdict.PartiallyCorrect, 5),
        (after, grader, Verdict.Incorrect, 6), (after, secondGrader, Verdict.Incorrect, 7))
      Seq(results, results.reverse, results.drop(3) ++ results.take(3)).foreach { order =>
        val stored = order.foldLeft(initial) { case (current, (value, entity, status, minute)) =>
          current.addGrading(GradingResult(entity, value, GradingFixtures.assessed(status, at(minute), data = Some(0))))
        }
        assertEquals(CheckReport(multiple, stored), CheckReport(tracked = true, 1, solved = true, assessed = true, Set(0, 1, 2)))
      }
    }
  }

  test("a partial or unfinished assessment is not counted as a failed check") {
    val wrong = answer(Some(1), Some(0), Some(1))
    val first = InteractionHistory.empty(AssignmentInteractionFormat)
      .addState(InteractionState(wrong, UpdateImportance.MAJOR, at(0)))
      .addGrading(GradingResult(grader, wrong, GradingFixtures.assessed(Verdict.Incorrect, at(1), data = Some(0))))
    assertEquals(CheckReport(multiple, first), CheckReport(tracked = true, 0, solved = false, assessed = false, Set.empty))
    Seq(GradingFixtures.NotRequested, GradingFixtures.pending(at(2)), GradingFixtures.failed("offline", at(2))).foreach { state =>
      val incomplete = first.addGrading(GradingResult(secondGrader, wrong, state))
      assertEquals(CheckReport(multiple, incomplete), CheckReport(tracked = true, 0, solved = false, assessed = false, Set.empty))
    }
    val complete = first.addGrading(GradingResult(secondGrader, wrong, GradingFixtures.assessed(Verdict.Incorrect, at(2), data = Some(0))))
    assertEquals(CheckReport(multiple, complete), CheckReport(tracked = true, 1, solved = false, assessed = true, Set(0, 1, 2)))
  }

  test("the required tests decide whether a check passed; a failed optional one still marks its wrong parts") {
    val optionalGrader = new AssignmentGrader(Seq(1, 0, 1), 2) { override val importance = GradingImportance.OPTIONAL_TEST }
    val exercise = new AssignmentInteraction(ElementId("optional-check"), None, matching.items, matching.categories, matching.expected) {
      override val gradingElements = Seq(grader, optionalGrader)
    }
    val value = answer(Some(0), Some(1), Some(1))
    val stored = InteractionHistory.empty(AssignmentInteractionFormat).addState(InteractionState(value, UpdateImportance.MAJOR, at(0)))
      .addGrading(GradingResult(grader, value, GradingFixtures.assessed(Verdict.Correct, at(1), data = Some(0))))
      .addGrading(GradingResult(optionalGrader, value, GradingFixtures.assessed(Verdict.Incorrect, at(1), data = Some(0))))
    val report = CheckReport(exercise, stored)
    assertEquals((report.failedChecks, report.attempts), (0, 1))
    assertEquals(report.wrongParts, Set(2))
  }

  test("a failed check finishing at the first pass time is not a failure before that pass") {
    val passed = answer(Some(0), Some(1), Some(0))
    val failed = answer(Some(1), Some(0), None)
    val stored = InteractionHistory.empty(AssignmentInteractionFormat)
      .addState(InteractionState(passed, UpdateImportance.MAJOR, at(0)))
      .addState(InteractionState(failed, UpdateImportance.MAJOR, at(1)))
      .addGrading(GradingResult(grader, passed, GradingFixtures.assessed(Verdict.Correct, at(4), data = Some(0))))
      .addGrading(GradingResult(grader, failed, GradingFixtures.assessed(Verdict.Incorrect, at(4), data = Some(0))))
    assertEquals(CheckReport(matching, stored), CheckReport(tracked = true, 0, solved = true, assessed = true, Set(0, 1)))
  }
}
