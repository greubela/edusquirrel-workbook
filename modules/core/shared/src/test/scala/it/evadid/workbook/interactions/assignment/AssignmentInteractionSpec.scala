package it.evadid.workbook.interactions.assignment

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus}
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class AssignmentInteractionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def key(s: String) = LanguageMapContentId(s"test/$s")

  private def id(s: String) = WorkbookContent(key(s))

  // Three items, four categories; category 3 is a distractor and category 0 is used twice.
  private val matching = AssignmentInteraction.matching(ElementId("matching"), None, List(id("l0"), id("l1"), id("l2")),
    List(id("r0"), id("r1"), id("r2"), id("r3")), Some(List(0, 2, 0)))

  private val withReasons = AssignmentInteraction.sortingWithReason(ElementId("reasons"), List(id("f0"), id("f1")),
    List((id("i0"), 1, key("w0"), key("p0")), (id("i1"), 0, key("w1"), key("p1"))))

  private def grade(state: AssignmentState): Future[GradingResult[AssignmentState, Int]] =
    matching.gradingElements.head.gradeStateSafe(state, true, UpdateImportance.MAJOR, TestExecutionContext())

  private def answered(selection: Option[Int]*): AssignmentState = AssignmentState(selection)

  test("assigning replaces, removes and ignores assignments outside the task") {
    val first = matching.assign(matching.defaultValue, 0, Some(1))
    assertEquals(first, answered(Some(1), None, None))
    assertEquals(matching.assign(first, 0, Some(2)), answered(Some(2), None, None))
    assertEquals(matching.assign(first, 0, None), matching.defaultValue)
    assertEquals(matching.assign(first, 1, Some(9)), answered(Some(1), None, None))
    assertEquals(matching.assign(first, 5, Some(0)), answered(Some(1), None, None))
    assertEquals(matching.nextItem(first), Some(1))
    matching.validateState(first)
    intercept[IllegalArgumentException](matching.validateState(answered(Some(1))))
    intercept[IllegalArgumentException](matching.validateState(answered(Some(7), None, None)))
  }

  test("a stored answer with too few, too many or unknown entries is normalized to the task") {
    assertEquals(matching.categoriesOf(answered(Some(1))), Seq(Some(1), None, None))
    assertEquals(matching.categoriesOf(answered(Some(9), Some(2), None, Some(0))), Seq(None, Some(2), None))
    assertEquals(withReasons.reasonOf(AssignmentState(Seq(None, None)), 1), "")
  }

  test("grading counts correct assignments, distinguishes all, some and none and marks the wrong ones") {
    assertEquals(matching.gradingElements.size, 1)
    val states = List(answered(Some(0), Some(2), Some(0)), answered(Some(0), Some(3), None), matching.defaultValue,
      answered(Some(3), Some(3), Some(3)))
    assertEquals(states.map(matching.wrongParts), List(Set.empty, Set(1), Set.empty, Set(0, 1, 2)))
    Future.traverse(states)(grade).map { results =>
      assertEquals(results.map(_.additionalData), List(Some(3), Some(1), Some(0), Some(0)))
      assertEquals(results.map(_.gradingStatus),
        List(GradingStatus.Correct, GradingStatus.PartiallyCorrect, GradingStatus.Incorrect, GradingStatus.Incorrect))
    }
  }

  test("an item that needs a reason is assigned only once its reason is given") {
    val empty = withReasons.defaultValue
    assertEquals(withReasons.assign(empty, 0, Some(1)), empty)
    val reasoned = withReasons.withReason(empty, 0, "because")
    assertEquals(withReasons.assign(withReasons.withReason(empty, 0, "  "), 0, Some(1)).categoryByItem, Seq(None, None))
    val placed = withReasons.assign(reasoned, 0, Some(1))
    assertEquals(placed, AssignmentState(Seq(Some(1), None), Seq("because", "")))
    assertEquals(withReasons.nextItem(placed), Some(1))
    assertEquals(withReasons.gradingElements.map(_.runningBehavior),
      List(it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR))
  }

  test("tasks without expected answers are ungraded and inconsistent tasks are rejected") {
    val likert = AssignmentInteraction.likert(ElementId("likert"), None, List("s0", "s1").map(key), List("p0", "p1", "p2").map(key))
    assert(likert.gradingElements.isEmpty)
    intercept[IllegalArgumentException](AssignmentInteraction.matching(ElementId("short"), None, List(id("l0"), id("l1")), List(id("r0")), Some(List(0))))
    intercept[IllegalArgumentException](AssignmentInteraction.matching(ElementId("range"), None, List(id("l0")), List(id("r0")), Some(List(1))))
    intercept[IllegalArgumentException](AssignmentInteraction(ElementId("reasons"), None, List(AssignmentItem(id("l0"))), List(id("r0")),
      None, AssignmentFlow(reasons = true)))
  }

  test("tasks with program and drawing items and their answers round-trip") {
    import it.evadid.core.datastructures.language.AppLanguage.Python
    import it.evadid.vm.conversion.dependencies.KnownDependencies
    import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
    import it.evadid.vm.state.ProgrammingState
    import it.evadid.workbook.serialization.WorkbookElementFactory
    val program = ProgrammingState.fromRaw("forward(25)\n", Python, Set(KnownDependencies.turtle))
    val graphic = TurtleGraphic(Seq(TurtleCommand.Forward(25.0)))
    val rich = AssignmentInteraction.matching(ElementId("rich"), None,
      Seq(WorkbookContent.DerivedContent(id("program"), ContentView.Program(ProgramSource.Fixed(program))), id("text")),
      Seq(WorkbookContent.DerivedContent(id("drawing"), ContentView.Drawing(DrawingSource.Fixed(graphic)))), Some(Seq(0, 0)))
    val json = WorkbookElementFactory.serializerRefBasedJson
    assertEquals(json.deserialize(json.serialize(rich)), rich)
    assertEquals(json.deserialize(json.serialize(withReasons)), withReasons)
    val answer = AssignmentState(Seq(Some(1), None), Seq("because", ""))
    assertEquals(JsonText.read[AssignmentState](JsonText.write(answer)), answer)
  }
}
