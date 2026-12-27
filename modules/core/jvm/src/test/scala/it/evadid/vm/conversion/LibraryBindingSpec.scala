package it.evadid.vm.conversion

import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.{BeDependency, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.*
import munit.FunSuite
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.workbook.sync.UpdateImportance

/** Library calls bind to the libraries the state itself depends on; nothing outside the state changes its meaning. */
class LibraryBindingSpec extends FunSuite {

  import KnownDependencies.{fetchText, system, turtle}

  private def intrinsics(state: ProgrammingState) =
    state.toBeExpression.expression.subtree.collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet

  private def unknown(state: ProgrammingState) = state.toBeExpression.unknownDependency

  private def python(text: String, dependencies: Set[BeDependency]) = ProgrammingState.fromRaw(text, Python, dependencies)

  test("calls into libraries the state depends on bind to them; other library calls become unknown") {
    val text = "forward(10)\nprint(1)\nprint(fetch_text(\"x\"))\n"
    assertEquals(intrinsics(python(text, KnownDependencies.libraries)), Set(BeIntrinsic.Turtle, BeIntrinsic.Print, BeIntrinsic.FetchText))
    assertEquals(unknown(python(text, KnownDependencies.libraries)), None)
    val turtleOnly = python(text, Set(turtle))
    assertEquals(intrinsics(turtleOnly), Set(BeIntrinsic.Turtle, BeIntrinsic.Print))
    assertEquals(unknown(turtleOnly).get.definedFunctions.map(_.functionTypeInfo.displayName.spelling()).toSet, Set("fetch_text"))
    // Text read without a context depends on nothing: `forward` is an unknown function.
    assertEquals(unknown(ProgrammingState.fromRaw("forward(10)\n", Python)).get.definedFunctions.map(_.functionTypeInfo.displayName.spelling()),
      List("forward"))
  }

  test("Java turtle calls follow the state's dependencies with their written paths") {
    val text = "class Main { static void main(String[] a) { Turtle.forward(10); System.out.println(1); } }"
    val withoutTurtle = ProgrammingState.fromRaw(text, Java, Set(system))
    assertEquals(intrinsics(withoutTurtle), Set(BeIntrinsic.Print))
    assertEquals(unknown(withoutTurtle).get.rootClasses.map(root => root.name.spelling() -> root.methods.map(_.functionTypeInfo.displayName.spelling())),
      List("Turtle" -> List("forward")))
    assertEquals(intrinsics(ProgrammingState.fromRaw(text, Java, Set(turtle))), Set(BeIntrinsic.Turtle, BeIntrinsic.Print))
  }

  test("language built-ins always exist") {
    assertEquals(unknown(python("x = max(1, int('2'))\nprint(x)\n", Set.empty)), None)
  }

  test("exercise types give their starting answers default dependencies; content can override them") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
    import it.evadid.vm.execution.turtle.TurtleGraphic
    import it.evadid.workbook.interactions.programming.programmingExerciseRegular.SortListTests
    val shape = ProgrammingExercise.recreateTurtleShape(ElementId("shape"), ProgrammingState.fromRaw("forward(10)", Python), TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0"))
    assertEquals(shape.defaultValue.availableDependencies, ProgrammingExercise.defaultDependencies)
    val sort = ProgrammingExercise.sortList(ElementId("sort"), ProgrammingState.fromRaw("def s():\n    pass", Python), "s")
    assertEquals(sort.defaultValue.availableDependencies, SortListTests.defaultDependencies.toSet)
    assertEquals(ProgrammingExercise.recreateTurtleShape(ElementId("system-shape"), ProgrammingState.fromRaw("forward(10)", Python), TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0"), editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedDependencies = Set(system).toSeq)).defaultValue.availableDependencies, Set(system))
  }

  test("graders read the program with the state's own dependencies") {
    import it.evadid.workbook.abstractions.grading.{GradingImportance, GradingStatus}
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
    import it.evadid.vm.execution.turtle.TurtleGraphic
    import scala.concurrent.Await
    import scala.concurrent.duration.*
    val grader = RecreateShapeGrader(TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0"), GradingImportance.REQUIRED_TEST)

    def grade(state: ProgrammingState) = Await.result(grader.gradeStateSafe(state, true, UpdateImportance.MAJOR,
      ExecutionContextInformation.default), 10.seconds).gradingStatus

    assertEquals(grade(python("forward(10)\n", Set(turtle))), GradingStatus.Correct)
    // Without the turtle library, `forward` is undefined code and draws nothing.
    assertNotEquals(grade(python("forward(10)\n", Set(system, fetchText))), GradingStatus.Correct)
  }
}
