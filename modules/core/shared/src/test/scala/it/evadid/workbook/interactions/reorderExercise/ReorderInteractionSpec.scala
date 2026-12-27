package it.evadid.workbook.interactions.reorderExercise

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.support.OfflineController
import it.evadid.workbook.sync.{UpdateImportance}

import it.evadid.core.datastructures.language.AppLanguage.Python
import munit.FunSuite
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*

/** Drag-and-drop ordering and its correctness rules, shared by the reorder and sketch-download renderers. */
class ReorderInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def correct(exercise: ReorderInteraction, state: ReorderInteractionState): Future[Boolean] =
    exercise.gradingElements.head.gradeStateSafe(state, true, UpdateImportance.MAJOR, TestExecutionContext()).map(_.gradingStatus.isCorrect)

  private val lines = List("a = 1", "b = a + 1", "print(b)")

  private def state(order: Int*) = ReorderInteractionState(order)

  private val exercise = ReorderInteraction.codeLines(ElementId("order"), lines, Python)

  test("dropping an element inserts it before the target position, as the drag gesture shows") {
    val start = state(0, 1, 2)
    assertEquals(start.moved(0, 3, 3).order, List(1, 2, 0), "to the end")
    assertEquals(start.moved(2, 0, 3).order, List(2, 0, 1), "to the front")
    assertEquals(start.moved(0, 2, 3).order, List(1, 0, 2), "down by one")
    assertEquals(start.moved(1, 1, 3).order, List(0, 1, 2), "onto itself")
    assertEquals(start.moved(1, 2, 3).order, List(0, 1, 2), "just after itself")
  }

  test("out-of-range drops are clamped and unknown elements leave the order unchanged") {
    val start = state(2, 0, 1)
    assertEquals(start.moved(1, -5, 3).order, List(1, 2, 0))
    assertEquals(start.moved(2, 99, 3).order, List(0, 1, 2))
    assert(start.moved(7, 0, 3) eq start)
  }

  test("a seed shuffles the lines into the same permutation every time") {
    val first = ReorderInteractionState.shuffled(lines.size, 42)
    assertEquals(ReorderInteractionState.shuffled(lines.size, 42), first)
    assertEquals(first.order.sorted, lines.indices.toList)
    assertEquals(exercise.defaultValue, ReorderInteractionState.shuffled(lines.size, 0))
  }

  test("without constraints only the authored order is correct") {
    for {
      right <- correct(exercise, state(0, 1, 2))
      wrong <- correct(exercise, state(1, 0, 2))
    } yield {
      assert(right); assert(!wrong)
    }
  }

  test("with constraints every order that respects them is correct") {
    // Only the assignment of `a` must come before its use; the print may move freely relative to `a`.
    val constrained = exercise.copy(orderConstraints = List(0 -> 1, 1 -> 2))
    val loose = exercise.copy(orderConstraints = List(0 -> 1))
    for {
      right <- correct(constrained, state(0, 1, 2))
      wrong <- correct(constrained, state(0, 2, 1))
      alternatives <- Future.traverse(List(state(0, 1, 2), state(2, 0, 1), state(0, 2, 1), state(1, 0, 2)))(correct(loose, _))
    } yield {
      assert(right); assert(!wrong); assertEquals(alternatives, List(true, true, true, false))
    }
  }

  test("orders that are not a permutation of the lines are rejected") {
    intercept[IllegalArgumentException](exercise.validateState(state(0, 0, 1)))
    intercept[IllegalArgumentException](exercise.validateState(state(0, 1)))
    assertEquals(state(0, 0, 2).sanitized(3), lines.indices, "a malformed order falls back to the listed order")
  }

  test("a moved state round-trips its serialized form") {
    val moved = state(2, 0, 1).moved(1, 0, 3)
    assertEquals(read[ReorderInteractionState](write(moved)), moved)
  }

  test("manual grading records a serializable result rather than renderer-only feedback") {
    val answer = state(0, 1, 2)
    val answers = OfflineController.of(exercise)
    answers.setStateFromUserInteraction(exercise, answer, UpdateImportance.MAJOR)
    answers.feedback(exercise).getOrCalculateGrading().flatMap { _ =>
      answers.feedback(exercise).getOrCalculateGrading(true)
    }.map { result =>
      assert(result.testsWithResults.forall(_.gradingStatus.isCorrect))
      val history = answers.currentHistory(exercise)
      val serializer = exercise.interactionFormat.historySerializer
      assertEquals(serializer.deserialize(serializer.serialize(history)), history)
    }
  }
}
