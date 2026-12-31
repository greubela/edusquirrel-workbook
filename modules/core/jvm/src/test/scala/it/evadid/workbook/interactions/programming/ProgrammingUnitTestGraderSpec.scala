package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.MessageText
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.execution.unittest.{ProgrammingTestCommandComparison, ProgrammingTestInvocation}
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.execution.{ExecutionOutcome, FunctionReference, ProgramEntry, ProgramFile, ProgramValue, RunnableProgram}
import it.evadid.vm.execution.unittest.{AssertionComparison, BeTestResult, ComparisonOperator, CPythonRuntime, ProgrammingTestRunner, TestFailure}
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.vm.state.*
import it.evadid.workbook.content.test.CreateTestWorkbook
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

/** Unit-test grading end to end: the grader prepares each answer, the runner sends its Python test harness
  * to a worker, here a real CPython, and the reply becomes a grading status and the published details.
  */
class ProgrammingUnitTestGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  override def munitIgnore: Boolean = !CPythonRuntime.available

  private val python = CPythonRuntime.client

  private val square = ProgrammingState.fromRaw("for _ in range(4):\n    forward(20)\n    right(90)\n", Python, KnownDependencies.libraries)
  /** The expected commands as a literal, which lets a failure report the first differing command. */
  private val squareTest = "assert run_program()[\"commands\"] == " + List.fill(4)("""["forward", 20], ["right", 90]""").mkString("[", ", ", "]")

  private def grader(tests: String, importance: GradingImportance = GradingImportance.REQUIRED_TEST, observe: Boolean = false,
      invocation: Boolean = false, comparison: Boolean = false) =
    ProgrammingUnitTestGrader("square", tests, importance, publishProgramObservation = observe,
      publishInvocationArguments = invocation, publishCommandComparison = comparison)

  private def status(tests: String, state: ProgrammingState): Future[Verdict] =
    grader(tests).gradeState(state, python).map(_.verdict)

  /** Why grading `state` gave no verdict. */
  private def errorMessage(tests: String, state: ProgrammingState): Future[String] =
    status(tests, state).transform {
      case Failure(error) => Success(error.getMessage)
      case Success(verdict) => Failure(AssertionError(s"expected a failure, not $verdict"))
    }

  test("the same answer passes its unit test in Python and Java") {
    val answers = List(square, square.toJavaState)
    Future.traverse(answers)(answer => status(squareTest, answer)).map { results =>
      assertEquals(results, List.fill(answers.size)(Verdict.Correct), answers.map(_.associatedLanguage).toString)
    }
  }

  test("a staged Java exercise's tests call its methods by name: the start fails them, a solution passes every stage") {
    val stages = CreateTestWorkbook().createWorkbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element).collect { case stage: ProgrammingExerciseStage => stage }
    val exercise = stages.head.exercise
    val solution = ProgrammingState.fromRaw(
      """public class Limits {
        |  static int minimum(int a, int b) {
        |    if (a < b) {
        |      return a;
        |    }
        |    return b;
        |  }
        |
        |  static int maximum(int a, int b) {
        |    if (a > b) {
        |      return a;
        |    }
        |    return b;
        |  }
        |
        |  static int clamp(int value, int low, int high) {
        |    return maximum(low, minimum(value, high));
        |  }
        |
        |  public static void main(String[] args) {
        |    System.out.println(clamp(15, 0, 10));
        |  }
        |}
        |""".stripMargin, Java)
    val tests = exercise.graders.availableGraders.collect { case test: ProgrammingUnitTestGrader => test }
    assertEquals(stages.map(_.elementId), Seq(ElementId("limits-minimum-maximum"), ElementId("limits-clamp")))
    Future.traverse(tests)(test => test.gradeState(exercise.initProgram, python).map(_.verdict)).flatMap { start =>
      assertEquals(start, List.fill(tests.size)(Verdict.Incorrect))
      Future.traverse(tests)(test => test.gradeState(solution, python).map(_.verdict))
    }.map(solved => assertEquals(solved, List.fill(tests.size)(Verdict.Correct)))
  }

  test("answers importing the turtle library, also from a module of their own, run against the same recorded commands") {
    import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
    def module(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)
    val imports = List("from turtle import *\n", "from turtle import forward, right\n")
    // Python of several modules runs as written: the module code after the module it imports.
    val modules = ProgrammingStateTextBased(Vector(module("main.py", "from Shapes import side\n\nfor _ in range(4):\n    side()\n"),
      module("Shapes.py", "import turtle\n\ndef side():\n    turtle.forward(20)\n    turtle.right(90)\n")), KnownDependencies.libraries)
    val answers = imports.map(header => ProgrammingState.fromRaw(header + square.toPythonCode, Python, KnownDependencies.libraries)) :+
      ProgrammingState.fromRaw("import turtle\n\nfor _ in range(4):\n    turtle.forward(20)\n    turtle.right(90)\n", Python, KnownDependencies.libraries) :+
      modules
    assert(RunnableProgram.of(modules).testModule(shared = false).exists(_.asWritten))
    Future.traverse(answers)(answer => status(squareTest, answer)).map { results =>
      assertEquals(results, List.fill(answers.size)(Verdict.Correct))
    }
  }

  test("a student's syntax or runtime error fails the test, and so does a runaway program") {
    val cases = List("forward(" -> Verdict.Incorrect, "forward(1)\nx = 1 / 0\n" -> Verdict.Incorrect,
      "forward(1)\nundefined_name()\n" -> Verdict.Incorrect)
    Future.traverse(cases)((source, _) => status(squareTest, ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries))).flatMap { results =>
      assertEquals(results, cases.map(_._2))
      status(squareTest, ProgrammingState.fromRaw("while True:\n    pass\n", Python, KnownDependencies.libraries))
    }.map(result => assertEquals(result, Verdict.Incorrect))
  }

  test("tests that are not plain assertions are reported as an invalid definition") {
    Future.traverse(List("x = 1", "assert (", "import os\nassert True"))(tests => errorMessage(tests, square)).map { results =>
      results.foreach(result => assertEquals(result, "The unit-test definition is invalid."))
    }
  }

  test("a test reads what a run printed: as written, from a call, and in the shared Java program") {
    val greeting = ProgrammingState.fromRaw("def greet(name):\n    print(\"Hallo\", name)\n\nprint(\"Start\")\ngreet(\"Max\")\n", Python)
    val printing = ProgrammingUnitTestGrader.printing("greeting", "Start\nHallo Max")
    for {
      whole <- printing.gradeState(greeting, python)
      wrong <- ProgrammingUnitTestGrader.printing("greeting", "Hallo Max").gradeState(greeting, python)
      call <- status("""assert run_function("greet", ["Ana"])["output"] == "Hallo Ana\n"""", greeting.toJavaState)
      shared <- status("""assert run_program()["output"] == "Start\nHallo Max\n"""", greeting.toJavaState)
    } yield {
      assertEquals(whole.verdict, Verdict.Correct)
      assertEquals(wrong.verdict, Verdict.Incorrect)
      assert(wrong.data.flatMap(_.comparison).isDefined, "a failure shows what was expected and what was printed")
      assertEquals((call, shared), (Verdict.Correct, Verdict.Correct))
    }
  }

  test("a Java answer's methods can be invoked by name with arguments") {
    val java = ProgrammingState.fromRaw("class Drawing {\n    static void side(double length) {\n        Turtle.forward(length);\n        Turtle.turnRight(90);\n    }\n" +
      "    public static void main(String[] args) {\n        for (int i = 0; i < 4; i++) {\n            side(20);\n        }\n    }\n}\n", Java, KnownDependencies.libraries)
    val functions = RunnableProgram.of(java).testModule(shared = false).toOption.flatMap(_.shared).map(_.functions)
    assertEquals(functions, Some(Set("side")), "main is the whole program, not a function target")
    val sideTest = """assert run_function("side", [20])["commands"] == [["forward", 20], ["right", 90]]"""
    for {
      whole <- status(squareTest, java)
      side <- status(sideTest, java)
      wrongArgument <- status(sideTest.replace("[20]", "[10]"), java)
      unknown <- status("""assert run_function("missing", [])["commands"] == []""", java)
    } yield {
      assertEquals((whole, side, wrongArgument), (Verdict.Correct, Verdict.Correct, Verdict.Incorrect))
      assertEquals(unknown, Verdict.Incorrect, "an undefined function fails the assertion")
    }
  }

  test("shared unit tests invoke the same function and startup in Java, Python and Snap") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static final double EXTRA = 5.0;
        |    static void drawSide(double length) { draw(length + EXTRA); }
        |    static void draw(double length) { Turtle.forward(length); }
        |    public static void main(String[] args) { drawSide(15.0); }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val answers = List(java, java.toPythonState, java.toSnapStructured)
    val tests =
      """assert run_function("draw_side", [7])["commands"] == [["forward", 12]]
        |assert run_program()["commands"] == [["forward", 20]]
        |assert run_function("draw_side", [5])["commands"] == [["forward", 10]]""".stripMargin
    Future.traverse(answers) { answer =>
      val program = RunnableProgram.of(answer).testModule(shared = true)
        .fold(error => fail(error), identity)
      ProgrammingTestRunner.execute(program, tests, python)
    }.map(results => assertEquals(results.map(_.result), List.fill(answers.size)(BeTestResult.Passed)))
  }

  test("a shared named invocation initializes class fields without executing main") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static final double ANGLE = 120.0 / 2.0;
        |    static void side(double length) {
        |        System.out.println(length);
        |        Turtle.forward(length);
        |        Turtle.turnRight(ANGLE);
        |    }
        |    public static void main(String[] args) {
        |        while (true) { Turtle.turnRight(1.0); }
        |    }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val program = RunnableProgram.of(java).testModule(shared = true)
      .fold(error => fail(error), identity)
    val tests = """assert run_function("side", [25])["commands"] == [["forward", 25], ["right", 60]]"""
    val wrong = tests.replace("60", "90")
    for {
      named <- ProgrammingTestRunner.execute(program, tests, python)
      startup <- ProgrammingTestRunner.execute(program, "assert run_program()[\"commands\"] == []", python)
      missing <- ProgrammingTestRunner.execute(program, "assert run_function(\"missing\")[\"commands\"] == []", python,
        observeInvocation = true)
      arity <- ProgrammingTestRunner.execute(program, "assert run_function(\"side\")[\"commands\"] == []", python,
        observeInvocation = true)
      invalid <- ProgrammingTestRunner.execute(program, "assert run_function(\"side\", 25)[\"commands\"] == []", python)
      different <- ProgrammingTestRunner.execute(program, wrong, python,
        observeInvocation = true, observeComparison = true)
    } yield {
      assertEquals(named.result, BeTestResult.Passed)
      assertEquals(startup.result, BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.LimitExceeded)))
      assertEquals(missing.result, BeTestResult.Failed(TestFailure.Assertion))
      assertEquals(arity.result, BeTestResult.Failed(TestFailure.Assertion))
      assertEquals(missing.testInvocation.orElse(arity.testInvocation), None)
      assertEquals(invalid.result, BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable(MessageText.Untranslated("The program cannot be started as the test calls it.")))))
      assertEquals(different.result, BeTestResult.Failed(TestFailure.Assertion))
      assertEquals(different.testInvocation.map(_.entry).collect { case ProgramEntry.Call(function, _) => function.name }, Some("side"))
      assertEquals(different.testInvocation.flatMap(_.commandComparison).flatMap(_.actual), Some(TurtleCommand.Right(60.0)))
    }
  }

  test("a test starts a program at the main method it names, in Python as written and in the shared layout") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Spin {
        |    public static void main(String[] args) { while (true) { Turtle.turnRight(1.0); } }
        |}
        |class Square {
        |    public static void main(String[] args) { Turtle.forward(10.0); }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val script = ProgrammingState.fromRaw("def main():\n    forward(5)\n", Python, KnownDependencies.libraries)
    val shared = RunnableProgram.of(java).testModule(shared = true).fold(error => fail(error), identity)
    val written = RunnableProgram.of(script).testModule(shared = false).fold(error => fail(error), identity)
    val square = """assert run_program(main="Square.main")["commands"] == [["forward", 10]]"""
    for {
      chosen <- ProgrammingTestRunner.execute(shared, square, python)
      wrong <- ProgrammingTestRunner.execute(shared, square.replace("10]", "20]"), python, observeInvocation = true)
      unknown <- ProgrammingTestRunner.execute(shared, """assert run_program(main="Circle.main")["commands"] == []""", python)
      main <- ProgrammingTestRunner.execute(written, """assert run_program(main="main")["commands"] == [["forward", 5]]""", python)
      // Without a main, run_program() starts at the test's entry: here a main method, else a call of a function.
      entered <- ProgrammingTestRunner.execute(shared, """assert run_program()["commands"] == [["forward", 10]]""", python,
        entry = ProgramEntry.Startup(Some(shared.mains("Square.main").path)))
    } yield {
      assertEquals(shared.mains.keySet, Set("Spin.main", "Square.main"))
      assertEquals(chosen.result, BeTestResult.Passed)
      assertEquals(wrong.result, BeTestResult.Failed(TestFailure.Assertion))
      assertEquals(wrong.testInvocation.map(_.entry), Some(ProgramEntry.Startup(Some(shared.mains("Square.main").path))))
      assertEquals(unknown.result, BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable(MessageText.Untranslated("The program cannot be started as the test calls it.")))))
      assertEquals(main.result, BeTestResult.Passed)
      assertEquals(entered.result, BeTestResult.Passed)
    }
  }

  test("a test entering at a call runs that call for run_program()") {
    val koch = ProgrammingState.fromRaw("def side(length: int) -> None:\n    forward(length)\n\nside(1)\n", Python, KnownDependencies.libraries)
    def entered(code: String) = ProgrammingUnitTestGrader("call", code, sharedProgram = true,
      entry = ProgramEntry.call("side", ProgramValue.Integer(30))).gradeState(koch, python).map(_.verdict)
    for {
      call <- entered("""assert run_program()["commands"] == [["forward", 30]]""")
      start <- entered("""assert run_program()["commands"] == [["forward", 1]]""")
    } yield {
      assertEquals((call, start), (Verdict.Correct, Verdict.Incorrect), "the call runs without the startup code")
      intercept[IllegalArgumentException](ProgrammingUnitTestGrader("call", "assert True", entry = ProgramEntry.call("side")))
    }
  }

  test("a shared unit-test grader can check a returned value with more arguments than it publishes") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static double sideLength(double length, int a, int b, int c, int d, int e, int f, int g, int h) {
        |        return length / 3.0;
        |    }
        |    public static void main(String[] args) { return; }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val grader = ProgrammingUnitTestGrader("length",
      """assert run_function("side_length", [12, 1, 2, 3, 4, 5, 6, 7, 8])["value"] == 4""",
      publishInvocationArguments = true,
      sharedProgram = true)
    for {
      passed <- grader.gradeState(java, python)
      failed <- grader.copy(pythonTestCode = grader.pythonTestCode.replace("== 4", "== 5")).gradeState(java, python)
    } yield {
      assertEquals(passed.verdict, Verdict.Correct)
      assertEquals(failed.verdict, Verdict.Incorrect)
      assertEquals(failed.data.flatMap(_.testInvocation), None)
    }
  }

  test("a test records every turtle operation its arguments fit, and rejects arguments none fits") {
    val drawn = ProgrammingState.fromRaw("dot(5)\ncircle(10, 90)\nwrite('hi')\nforward(1)\n", Python, KnownDependencies.libraries)
    val recorded = """assert run_program()["commands"] == [["dot", 5], ["circle", 10, 90], ["write", "hi"], ["forward", 1]]"""
    for {
      all <- status(recorded, drawn)
      wrong <- status("assert run_program()[\"status\"] == 'Completed'", ProgrammingState.fromRaw("forward('ten')\n", Python, KnownDependencies.libraries))
    } yield {
      assertEquals(all, Verdict.Correct)
      assertEquals(wrong, Verdict.Incorrect)
    }
  }

  test("a test runs a converted program that Snap could not show, such as one with a set") {
    val python = ProgrammingState.fromRaw("seen = {1, 2}\nforward(len(seen))\n", Python, KnownDependencies.libraries)
    status("""assert run_program()["commands"] == [["forward", 2]]""", python.toJavaState).map(verdict => assertEquals(verdict, Verdict.Correct))
  }

  test("a call test counts the calls of a function from its entry and compares the first ones") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static void steps(int n) { if (n == 0) { return; } Turtle.forward(10); steps(n - 1); }
        |    public static void main(String[] args) { steps(4); }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val loop = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static void steps(int n) { for (int i = 0; i < n; i++) { Turtle.forward(10); } }
        |    public static void main(String[] args) { steps(4); }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    def callTest(total: Int, first: Seq[Seq[Double]], entry: ProgramEntry = ProgramEntry.call("steps", ProgramValue.Integer(3))) =
      ProgrammingUnitTestGrader.calls("steps", entry, "steps", total, first)
    for {
      recursive <- callTest(4, Seq(Seq(3), Seq(2), Seq(1))).gradeState(java, python)
      fromStart <- callTest(5, Seq(Seq(4), Seq(3)), ProgramEntry.start).gradeState(java, python)
      otherFirst <- callTest(4, Seq(Seq(3), Seq(1))).gradeState(java, python)
      otherTotal <- callTest(3, Seq(Seq(3))).gradeState(java, python)
      looped <- callTest(4, Seq(Seq(3), Seq(2), Seq(1))).gradeState(loop, python)
    } yield {
      assertEquals(List(recursive, fromStart, otherFirst, otherTotal, looped).map(_.verdict),
        List(Verdict.Correct, Verdict.Correct, Verdict.Incorrect, Verdict.Incorrect, Verdict.Incorrect))
    }
  }

  test("a shared test can trace which function calls produced the drawing") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static void side(double length) { branch(1, length); }
        |    static void branch(int level, double length) {
        |        if (level == 0) { Turtle.forward(length); return; }
        |        branch(level - 1, length / 2); Turtle.turnRight(90); branch(level - 1, length / 2);
        |    }
        |    public static void main(String[] args) { Turtle.forward(1); side(12); side(4); }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val testCode =
      """assert [(c["name"], c["parent"], c["arguments"], c["start"], c["end"])
        |        for c in run_function("side", [12], trace_calls=True)["calls"]] == [
        |    ("side", None, (12,), 0, 3), ("branch", 0, (1, 12), 0, 3),
        |    ("branch", 1, (0, 6), 0, 1), ("branch", 1, (0, 6), 2, 3)]
        |assert [(c["start"], c["end"]) for c in run_program(trace_calls=True)["calls"] if c["name"] == "side"] == [(1, 4), (4, 7)]
        |assert run_function("side", [12], trace_calls=True)["recursiveCallCount"] == 2
        |assert run_program(trace_calls=True)["recursiveCallCount"] == 4
        |assert "calls" not in run_function("side", [12])
        |assert "calls" not in run_program()""".stripMargin
    val grader = ProgrammingUnitTestGrader("branches", testCode, sharedProgram = true)
    grader.gradeState(java, python).map(passed => assertEquals(passed.verdict, Verdict.Correct))
  }

  test("a drawing check finds ink outside the required method") {
    import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.DrawingTest
    val source =
      """class Drawing {
        |    static int count(int n) { if (n == 0) { return 1; } return 1 + count(n - 1); }
        |    static void side(int n) { Turtle.forward(count(n)); }
        |    public static void main(String[] args) { side(2); }
        |}""".stripMargin
    val owner = ProgrammingUnitTestGrader("owner", """assert run_program()["status"] == 'Completed'""",
      sharedProgram = true, drawingTest = Some(DrawingTest.DrawnBy("side")))
    val student = ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)
    for {
      owned <- owner.gradeState(student, python)
      extra <- owner.gradeState(ProgrammingStateTextBased.fromRaw(source.replace("side(2);", "Turtle.forward(1); side(2);"), Java, KnownDependencies.libraries), python)
    } yield {
      assertEquals(owned.verdict, Verdict.Correct)
      assertEquals(extra.verdict, Verdict.Incorrect)
    }
  }

  test("shared tests reject functions whose names coincide after conversion") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Drawing {
        |    static int sideLength() { return 1; }
        |    static int side_length() { return 2; }
        |    public static void main(String[] args) { }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val program = RunnableProgram.of(java).testModule(shared = true)
    assertEquals(program.left.toOption, Some("Two functions have the same name after conversion to Python."))
  }

  test("Snap answers run as their reading to the shared tree, as every language, loops included") {
    val straight = ProgrammingState.fromRaw("forward(20)\nright(90)\n" * 4, Python, KnownDependencies.libraries)
    Future.traverse(List(straight.toSnapStructured, square.toSnapStructured))(answer => status(squareTest, answer))
      .map(results => assertEquals(results, List.fill(2)(Verdict.Correct)))
  }

  test("Java pen controls appear in public evidence as the shared turtle commands") {
    def drawing(commands: String) = ProgrammingState.fromRaw(
      s"class Drawing { public static void main(String[] args) { $commands } }", Java, KnownDependencies.libraries)

    val bothPenControls = drawing("Turtle.penUp(); Turtle.forward(20); Turtle.penDown();")
    val onlyPenDown = drawing("Turtle.forward(20); Turtle.penDown();")
    val matching = """assert run_program()["commands"] == [["penup"], ["forward", 20], ["pendown"]]"""
    val forward = """assert run_program()["commands"] == [["forward", 20]]"""
    val wrongDistance = matching.replace("20", "19")
    val invalidPenSlot = wrongDistance.replace("""["penup"]""", """["penup", 1]""")
    for {
      same <- grader(matching, observe = true).gradeState(bothPenControls, python)
      up <- grader(forward, invocation = true, comparison = true).gradeState(bothPenControls, python)
      down <- grader(forward, invocation = true, comparison = true).gradeState(onlyPenDown, python)
      distance <- grader(wrongDistance, invocation = true, comparison = true).gradeState(bothPenControls, python)
      invalid <- grader(invalidPenSlot, invocation = true, comparison = true).gradeState(bothPenControls, python)
    } yield {
      assert(same.verdict.isCorrect, same.verdict)
      val commands = same.data.flatMap(_.programObservation).getOrElse(fail("no output")).commands
      assertEquals(commands.toList, List(TurtleCommand.PenUp, TurtleCommand.Forward(20.0), TurtleCommand.PenDown))
      val differences = List(up, down, distance).map(_.data.flatMap(_.testInvocation)
        .flatMap(_.commandComparison).getOrElse(fail("no comparison")))
      assertEquals(differences.map(_.commandIndex), List(0, 1, 1))
      val expected: List[Option[TurtleCommand[Double]]] = List(Some(TurtleCommand.PenUp), Some(TurtleCommand.PenDown), Some(TurtleCommand.Forward(20.0)))
      assertEquals(differences.map(_.actual), expected)
      assertEquals(invalid.data.flatMap(_.testInvocation).flatMap(_.commandComparison), None)
    }
  }

  test("a failed test publishes the observed drawing only when the test is visible") {
    val wrong = ProgrammingState.fromRaw("forward(10)\nright(90)\n", Python, KnownDependencies.libraries)
    for {
      visible <- grader(squareTest, observe = true).gradeState(wrong, python)
      hidden <- grader(squareTest, GradingImportance.HIDDEN_TEST, observe = true).gradeState(wrong, python)
    } yield {
      assertEquals(visible.verdict, Verdict.Incorrect)
      val observation = visible.data.flatMap(_.programObservation).getOrElse(fail("no observation"))
      assertEquals(observation.commandCount, 2)
      assertEquals(observation.commands.map(_.name.universalInterpretation()), Seq("forward", "right"))
      assertEquals(hidden.verdict, Verdict.Incorrect)
      assertEquals(hidden.data, None, "a hidden test reveals nothing about the program")
    }
  }

  test("a failed test publishes the invocation and the first differing command when allowed") {
    val wrong = ProgrammingState.fromRaw("forward(20)\nright(45)\n", Python, KnownDependencies.libraries)
    for {
      detailed <- grader(squareTest, invocation = true, comparison = true).gradeState(wrong, python)
      plain <- grader(squareTest).gradeState(wrong, python)
      hidden <- grader(squareTest, GradingImportance.HIDDEN_TEST, invocation = true, comparison = true).gradeState(wrong, python)
    } yield {
      val invocation = detailed.data.flatMap(_.testInvocation).getOrElse(fail("no invocation"))
      assertEquals(invocation.entry, ProgramEntry.start, "the whole program ran")
      val difference = invocation.commandComparison.getOrElse(fail("no comparison"))
      assertEquals((difference.actualCount, difference.expectedCount, difference.commandIndex), (2, 8, 1))
      assertEquals(difference.actual.map(_.args), Some(List(45.0)))
      assertEquals(difference.expected.map(_.args), Some(List(90.0)))
      assertEquals(plain.data.flatMap(_.testInvocation), None, "invocations are published only when allowed")
      assertEquals(hidden.data, None)
    }
  }

  /** A runner fixture: a raw Python program, optionally shared with its startup and callable functions. */
  private def runnerProgram(source: String, shared: Boolean = false) = RunnableProgram.TestModule(Vector(ProgramFile("main.py", source)),
    Option.when(shared)(RunnableProgram.SharedModule("start", Set("draw"))))

  private val sharedSource = "def draw(distance):\n    forward(distance)\ndef start():\n    draw(1)\n"

  test("the runner publishes the invocation of a failed single-call assertion without changing the grade") {
    val cases: List[(RunnableProgram.TestModule, String, BeTestResult, Option[ProgrammingTestInvocation])] = List(
      (runnerProgram("forward(1)"), "assert run_program()['commands'] == []", BeTestResult.Failed(TestFailure.Assertion),
        Some(ProgrammingTestInvocation(ProgramEntry.start))),
      (runnerProgram(sharedSource, shared = true), "assert run_function('draw', [3])['commands'] == []", BeTestResult.Failed(TestFailure.Assertion),
        Some(ProgrammingTestInvocation(ProgramEntry.call("draw", ProgramValue.Integer(3))))),
      (runnerProgram(sharedSource, shared = true), "assert run_function('draw', [-0.0])['commands'] == []", BeTestResult.Failed(TestFailure.Assertion),
        Some(ProgrammingTestInvocation(ProgramEntry.call("draw", ProgramValue.Number(-0.0))))),
      // An assertion message, or several calls, leave the invocation unpublished.
      (runnerProgram("forward(1)"), "assert run_program()['commands'] == [], 'private message'", BeTestResult.Failed(TestFailure.Assertion), None),
      (runnerProgram("forward(1)"), "assert run_program() == run_program() == {}", BeTestResult.Failed(TestFailure.Assertion), None),
      (runnerProgram("def f(): return 1"), "assert f() == 1", BeTestResult.Passed, None),
      // A program replacing what the runner itself uses does not change how it grades.
      (runnerProgram("import ast\ntouched=False\ndef poisoned_walk(node):\n    global touched\n    touched=True\n    return ()\n" +
        "ast.walk=poisoned_walk\ndef f(): return touched"), "assert f() == False", BeTestResult.Passed, None),
      (runnerProgram("import sys\ndef poisoned_frame(depth):\n    raise KeyboardInterrupt('private')\nsys._getframe=poisoned_frame\nforward(1)"),
        "assert run_program()['commands'] == [['forward',1]]", BeTestResult.Passed, None))
    Future.traverse(cases) { (program, tests, _, _) =>
      for {
        plain <- ProgrammingTestRunner.execute(program, tests, python)
        published <- ProgrammingTestRunner.execute(program, tests, python, observeInvocation = true)
      } yield (plain, published)
    }.map { results =>
      results.zip(cases).foreach { case ((plain, published), (_, tests, grade, invocation)) =>
        assertEquals(plain.copy(run = None, comparison = None), ProgrammingTestRunner.Result(grade), tests)
        assertEquals(published.copy(run = None, comparison = None), ProgrammingTestRunner.Result(grade, testInvocation = invocation), tests)
        assertEquals(plain.run.isDefined, grade != BeTestResult.Passed, s"a failed test holds the run it called: $tests")
      }
      // The record of the run the failed assertion called: where it started, how it ended and what it drew.
      assertEquals(results.head._1.run.map(run => (run.request.entry, run.outcome, run.turtleCommands)),
        Some((ProgramEntry.start, ExecutionOutcome.Completed, List(TurtleCommand.Forward(1.0)))))
      assertEquals(results(1)._1.run.map(run => (run.request.entry, run.outcome)),
        Some((ProgramEntry.call("draw", ProgramValue.Integer(3)), ExecutionOutcome.Completed)))
    }
  }

  test("the runner compares commands only for a failed comparison of a run with a literal list of numeric commands") {
    val forward8 = runnerProgram("forward(8)")

    def compared(actual: Option[Double], expected: Option[Double], counts: (Int, Int)) =
      Some(ProgrammingTestCommandComparison(counts._1, counts._2, 0, actual.map(TurtleCommand.Forward(_)), expected.map(TurtleCommand.Forward(_))))

    val cases: List[(RunnableProgram.TestModule, String, BeTestResult, Option[ProgrammingTestCommandComparison])] = List(
      (forward8, "assert run_program()['commands'] == [['forward',10]]", BeTestResult.Failed(TestFailure.Assertion), compared(Some(8), Some(10), (1, 1))),
      (forward8, "assert [['forward',10]] == run_program()['commands']", BeTestResult.Failed(TestFailure.Assertion), compared(Some(8), Some(10), (1, 1))),
      (runnerProgram("pass"), "assert run_program()['commands'] == [['forward',8]]", BeTestResult.Failed(TestFailure.Assertion), compared(None, Some(8), (0, 1))),
      (forward8, "assert run_program()['commands'] == []", BeTestResult.Failed(TestFailure.Assertion), compared(Some(8), None, (1, 0))),
      (runnerProgram(sharedSource, shared = true), "assert run_function('draw', [8])['commands'] == [['forward',10]]",
        BeTestResult.Failed(TestFailure.Assertion), compared(Some(8), Some(10), (1, 1))),
      (forward8, "assert run_program()['commands'] == [['forward',8]]", BeTestResult.Passed, None),
      (forward8, "assert run_program()['commands'] == [['forward',True]]", BeTestResult.Failed(TestFailure.Assertion), None),
      (forward8, "assert run_program()['commands'] == [['forward',1e309]]", BeTestResult.Failed(TestFailure.Assertion), None),
      (forward8, "assert run_program()['commands'] != [['forward',8]]", BeTestResult.Failed(TestFailure.Assertion), None),
      (forward8, "assert run_program()['commands'] == [], 'private'", BeTestResult.Failed(TestFailure.Assertion), None),
      (forward8, "assert run_program()['commands'] + run_program()['commands'] == []", BeTestResult.Failed(TestFailure.Assertion), None),
      (forward8, "assert run_program()['commands'] == [['forward',2+8]]", BeTestResult.Failed(TestFailure.Assertion), None),
      (forward8, "assert run_program()['commands'] == " + List.fill(129)("['forward',1]").mkString("[", ",", "]"), BeTestResult.Failed(TestFailure.Assertion), None))
    Future.traverse(cases) { (program, tests, _, _) =>
      for {
        plain <- ProgrammingTestRunner.execute(program, tests, python, observeProgram = true, observeInvocation = true)
        compared <- ProgrammingTestRunner.execute(program, tests, python, observeProgram = true, observeInvocation = true,
          observeComparison = true)
      } yield (plain, compared)
    }.map(_.zip(cases).foreach { case ((plain, compared), (_, tests, grade, comparison)) =>
      assertEquals(compared.result, grade, tests)
      assertEquals(compared.testInvocation.flatMap(_.commandComparison), comparison, tests)
      assertEquals(compared.copy(testInvocation = compared.testInvocation.map(_.copy(commandComparison = None))), plain,
        s"comparing changes neither the grade nor other observations: $tests")
    })
  }

  test("a failed assertion of one comparison reports both values, each evaluated once") {
    val counter = RunnableProgram.of(ProgrammingState.fromRaw(
      "calls = []\ndef add(a, b):\n    calls.append(1)\n    return a + b + len(calls) - 1\n", Python, KnownDependencies.libraries))
      .testModule(shared = false).fold(error => fail(error), identity)
    def run(test: String) = ProgrammingTestRunner.execute(counter, test, python).map(_.comparison)
    for {
      equal <- run("assert add(1, 2) == 4")
      literalLeft <- run("assert 4 < add(1, 2)")
      contained <- run("assert add(1, 1) in [3, 4]")
      later <- run("assert add(1, 2) == 3\nassert len(calls) > 1")
      plain <- run("assert add(1, 2) == 3\nassert not calls")
      chained <- run("assert 0 < add(1, 2) < 2")
      passed <- run("assert add(1, 2) == 3")
    } yield {
      assertEquals(equal, Some(AssertionComparison(ComparisonOperator.Eq, "4", "3", expectedLeft = false)))
      assertEquals(literalLeft, Some(AssertionComparison(ComparisonOperator.Lt, "4", "3", expectedLeft = true)))
      assertEquals(contained, Some(AssertionComparison(ComparisonOperator.In, "[3, 4]", "2", expectedLeft = false)))
      assertEquals(later, Some(AssertionComparison(ComparisonOperator.Gt, "1", "1", expectedLeft = false)))
      assertEquals(plain, None)
      assertEquals(chained, None)
      assertEquals(passed, None)
    }
  }
}
