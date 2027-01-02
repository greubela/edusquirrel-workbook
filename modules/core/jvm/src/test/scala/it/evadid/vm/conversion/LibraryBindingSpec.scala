package it.evadid.vm.conversion

import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.{BeDependency, BeIntrinsic, BeUnknownDependency}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.*
import munit.FunSuite
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}

/** Library calls bind to the libraries the state itself depends on; nothing outside the state changes its meaning. */
class LibraryBindingSpec extends FunSuite {

  import KnownDependencies.{fetchText, system, turtle}

  private def intrinsics(state: ProgrammingState) =
    state.toBeExpression.expression.subtree.collect { case call: BeFunctionCall => call.signature.intrinsic }.flatten.toSet

  private def unknown(state: ProgrammingState) = state.toBeExpression.unknownDependency

  /** The unknown modules' and classes' functions, by their full names. */
  private def methods(dependency: BeUnknownDependency): Seq[String] =
    dependency.rootClasses.flatMap(owner => owner.methods.map(method => s"${owner.name.spelling()}.${method.signature.name.spelling()}"))

  private def python(text: String, dependencies: Set[BeDependency]) = ProgrammingState.fromRaw(text, Python, dependencies)

  test("calls into libraries the state depends on bind to them; other library calls become unknown") {
    val text = "from web import fetch_text\nfrom turtle import *\nforward(10)\nprint(1)\nprint(fetch_text(\"x\"))\n"
    assertEquals(intrinsics(python(text, KnownDependencies.libraries)), Set(BeIntrinsic.Turtle, BeIntrinsic.Print, BeIntrinsic.FetchText))
    assertEquals(unknown(python(text, KnownDependencies.libraries)), None)
    val turtleOnly = python(text, Set(turtle))
    assertEquals(intrinsics(turtleOnly), Set(BeIntrinsic.Turtle, BeIntrinsic.Print))
    assertEquals(unknown(turtleOnly).toSeq.flatMap(methods), Seq("web.fetch_text"))
    // Text read without a context depends on nothing: `turtle.forward` is an unknown function.
    assertEquals(unknown(ProgrammingState.fromRaw("from turtle import *\n\nforward(10)\n", Python)).toSeq.flatMap(methods), Seq("turtle.forward"))
  }

  test("Java turtle calls follow the state's dependencies with their written paths") {
    val text = "class Main { static void main(String[] a) { Turtle.forward(10); System.out.println(1); } }"
    val withoutTurtle = ProgrammingState.fromRaw(text, Java, Set(system))
    assertEquals(intrinsics(withoutTurtle), Set(BeIntrinsic.Print))
    assertEquals(unknown(withoutTurtle).get.rootClasses.map(root => root.name.spelling() -> root.methods.map(_.signature.name.spelling())),
      List("Turtle" -> List("forward")))
    assertEquals(intrinsics(ProgrammingState.fromRaw(text, Java, Set(turtle))), Set(BeIntrinsic.Turtle, BeIntrinsic.Print))
  }

  test("language built-ins always exist") {
    assertEquals(unknown(python("x = max(1, int('2'))\nprint(x)\n", Set.empty)), None)
  }

  test("a library's name is known only as the program's imports give it") {
    import it.evadid.vm.diagnostics.UnsupportedReason.MissingImport
    import it.evadid.vm.code.errors.BeExpressionUnsupported
    def missing(text: String) = python(text, KnownDependencies.all.toSet).toBeExpression.expression.subtree
      .collect { case BeExpressionUnsupported(_, _, reason: MissingImport, _) => reason.name }.toList

    Seq("from math import sqrt\nprint(sqrt(2), math.pi)" -> "math.pi", "import math as m\nprint(m.pi)\nprint(math.sqrt(2))" -> "math.sqrt",
      "from turtle import forward\nforward(1)\nturtle.left(90)" -> "turtle.left", "import robot\nrobot.Robot.move()\nRobot.move()" -> "Robot.move")
      .foreach((text, name) => assertEquals(missing(text), List(name), text))
    Seq("import math, random\nprint(math.pi, random.random())", "from math import *\nimport math\nprint(sqrt(2), math.pi)",
      "from turtle import *\nfor i in range(2):\n    forward(1)").foreach(text => assertEquals(missing(text), Nil, text))
  }

  test("a program's own names bring no library along") {
    import it.evadid.vm.conversion.dependencies.LibraryFilesUsed
    def files(text: String, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage) = LibraryFilesUsed.in(text, language).map(_.name)

    Seq("robot = Spieler()\nrobot.laufe()", "class Robot:\n    pass\n\nRobot()", "def f(robot):\n    robot.laufe()", "from spieler import Robot\nRobot()")
      .foreach(text => assertEquals(files(text, Python), Vector.empty, text))
    assertEquals(files("robot = Spieler()\nrobot.laufe()\nRobot.move()", Python), Vector("robot"))
    assertEquals(files("class Robot { }\nclass Main { Robot r = new Robot(); }", Java), Vector.empty)
  }

  test("exercise types give their starting answers default dependencies; content can override them") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
    import it.evadid.vm.execution.turtle.TurtleGraphic
    import it.evadid.workbook.interactions.programming.programmingExerciseRegular.SortListTests
    val shape = ProgrammingExercise.recreateTurtleShape(ElementId("shape"), ProgrammingState.fromRaw("from turtle import *\n\nforward(10)", Python), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0")))
    assertEquals(shape.defaultValue.availableDependencies, ProgrammingExercise.defaultDependencies)
    val sort = ProgrammingExercise.sortList(ElementId("sort"), ProgrammingState.fromRaw("def s():\n    pass", Python), "s")
    assertEquals(sort.defaultValue.availableDependencies, SortListTests.defaultDependencies.toSet)
    assertEquals(ProgrammingExercise.recreateTurtleShape(ElementId("system-shape"), ProgrammingState.fromRaw("from turtle import *\n\nforward(10)", Python), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0")), editorConfig = ProgrammingEditorConfig.beginnerTurtle.copy(allowedDependencies = Set(system).toSeq)).defaultValue.availableDependencies, Set(system))
  }

  test("graders read the program with the state's own dependencies") {
    import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, ShapeTarget}
    import it.evadid.vm.execution.turtle.TurtleGraphic
    import scala.concurrent.Await
    import scala.concurrent.duration.*
    val grader = RecreateShapeGrader(ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0")), GradingImportance.REQUIRED_TEST)

    def grade(state: ProgrammingState) = Await.result(grader.resultFor(state,
      ExecutionContextInformation.default), 10.seconds).verdict

    assertEquals(grade(python("from turtle import *\n\nforward(10)\n", Set(turtle))), Some(Verdict.Correct))
    // Without the turtle library, `forward` is undefined code: the program fails and the grader gives no verdict.
    assertEquals(grade(python("from turtle import *\n\nforward(10)\n", Set(system, fetchText))), None)
  }
}
