package it.evadid.workbook.elements.interactionElements.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands.{RunPythonResult, runPython}
import it.evadid.vm.conversion.unittest.ProgramForUnitTestExecution
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.test.{BeTestResult, CPythonRuntime, ProgrammingTestRunner}
import it.evadid.workbook.abstractions.grading.{GradingImportance, GradingStatus}
import it.evadid.workbook.elements.interactionElements.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.elements.interactionElements.programming.state.*
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

/** Unit-test grading end to end: the grader prepares each answer, the runner sends its Python test harness
  * to a worker, here a real CPython, and the reply becomes a grading status and the published details.
  */
class ProgrammingUnitTestGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  override def munitIgnore: Boolean = !CPythonRuntime.available
  private val python = Seq(CPythonRuntime.client)

  private val square = ProgrammingStateRaw(Python, "for _ in range(4):\n    forward(20)\n    right(90)\n")
  /** The expected commands as a literal, which lets a failure report the first differing command. */
  private val squareTest = "assert run_program()[\"commands\"] == " + List.fill(4)("""["forward", 20], ["right", 90]""").mkString("[", ", ", "]")
  private def grader(tests: String, importance: GradingImportance = GradingImportance.REQUIRED_TEST, observe: Boolean = false,
      invocation: Boolean = false, comparison: Boolean = false) =
    ProgrammingUnitTestGrader("square", tests, importance, publishProgramObservation = observe,
      publishInvocationArguments = invocation, publishCommandComparison = comparison)
  private def status(tests: String, state: ProgrammingState, clients: Seq[ExecutionClient] = python): Future[GradingStatus] =
    grader(tests).gradeState(state, clients).map(_.gradingStatus)
  private def every(state: ProgrammingStateRaw): List[ProgrammingState] =
    List(state, ProgrammingStatePythonStructured(state.code), state.toJava, ProgrammingStateJavaStructured(state.toJava.asInstanceOf[ProgrammingStateRaw].code))
  private def errorMessage(result: GradingStatus): String = result match {
    case GradingStatus.TestError(error) => error.msg
    case other => fail(s"expected a test error, not $other")
  }

  test("the same answer passes its unit test in Python and Java, raw and structured") {
    val answers = every(square)
    Future.traverse(answers)(answer => status(squareTest, answer)).map { results =>
      assertEquals(results, List.fill(answers.size)(GradingStatus.Correct), answers.map(_.associatedLanguage).toString)
    }
  }

  test("answers importing the turtle library run against the same recorded commands") {
    val imports = List("from turtle import *\n", "from turtle import forward, right\n")
    val answers = imports.map(header => ProgrammingStateRaw(Python, header + square.code)) :+
      ProgrammingStateRaw(Python, "import turtle\n\nfor _ in range(4):\n    turtle.forward(20)\n    turtle.right(90)\n")
    Future.traverse(answers)(answer => status(squareTest, answer)).map { results =>
      assertEquals(results, List.fill(answers.size)(GradingStatus.Correct))
    }
  }

  test("a wrong answer fails its unit test in every language") {
    val answers = every(ProgrammingStateRaw(Python, "for _ in range(3):\n    forward(20)\n    right(90)\n"))
    Future.traverse(answers)(answer => status(squareTest, answer)).map { results =>
      assertEquals(results, List.fill(answers.size)(GradingStatus.Incorrect))
    }
  }

  test("a student's syntax or runtime error fails the test; a runaway program is a limit error") {
    val cases = List("forward(" -> GradingStatus.Incorrect, "forward(1)\nx = 1 / 0\n" -> GradingStatus.Incorrect,
      "forward(1)\nundefined_name()\n" -> GradingStatus.Incorrect)
    Future.traverse(cases)((source, _) => status(squareTest, ProgrammingStateRaw(Python, source))).flatMap { results =>
      assertEquals(results, cases.map(_._2))
      status(squareTest, ProgrammingStateRaw(Python, "while True:\n    pass\n"))
    }.map(result => assertEquals(errorMessage(result), "The unit-test execution exceeded its limits."))
  }

  test("tests that are not plain assertions are reported as an invalid definition") {
    Future.traverse(List("x = 1", "assert (", "import os\nassert True"))(tests => status(tests, square)).map { results =>
      results.foreach(result => assertEquals(errorMessage(result), "The unit-test definition is invalid."))
    }
  }

  test("a Java answer's methods can be invoked by name with arguments") {
    val java = ProgrammingStateRaw(Java, "class Drawing {\n    static void side(double length) {\n        Turtle.forward(length);\n        Turtle.turnRight(90);\n    }\n" +
      "    public static void main(String[] args) {\n        for (int i = 0; i < 4; i++) {\n            side(20);\n        }\n    }\n}\n")
    val methods = ProgramForUnitTestExecution.fromState(java).toOption.flatMap(_.commandEntryPoint).map(_.methodIdsByName.keySet)
    assertEquals(methods, Some(Set("side")), "main is the whole program, not a method target")
    val sideTest = """assert run_java("side", [20])["commands"] == [["forward", 20], ["right", 90]]"""
    for {
      whole <- status(squareTest, java)
      side <- status(sideTest, java)
      wrongArgument <- status(sideTest.replace("[20]", "[10]"), java)
      unknown <- status("""assert run_java("missing", [])["commands"] == []""", java)
    } yield {
      assertEquals((whole, side, wrongArgument), (GradingStatus.Correct, GradingStatus.Correct, GradingStatus.Incorrect))
      assertEquals(errorMessage(unknown), "The program invocation did not complete.")
    }
  }

  test("shared unit tests invoke the same function and startup in Java, Python and Snap") {
    val java = ProgrammingStateJavaStructured("""class Drawing {
      |    static final double EXTRA = 5.0;
      |    static void drawSide(double length) { draw(length + EXTRA); }
      |    static void draw(double length) { Turtle.forward(length); }
      |    public static void main(String[] args) { drawSide(15.0); }
      |}""".stripMargin)
    val answers = List(java, java.toPython, java.toSnapXml)
    val tests = """assert run_function("draw_side", [7])["commands"] == [["forward", 12]]
      |assert run_program()["commands"] == [["forward", 20]]
      |assert run_function("draw_side", [5])["commands"] == [["forward", 10]]""".stripMargin
    Future.traverse(answers) { answer =>
      val program = ProgramForUnitTestExecution.fromSharedExpression(answer, ProgrammingEnvironment.all)
        .fold(error => fail(error.message), identity)
      ProgrammingTestRunner.execute(program, tests, python)
    }.map(results => assertEquals(results.map(_.result), List.fill(answers.size)(BeTestResult.Passed)))
  }

  test("a shared named invocation initializes class fields without executing main") {
    val java = ProgrammingStateJavaStructured("""class Drawing {
      |    static final double ANGLE = 120.0 / 2.0;
      |    static void side(double length) {
      |        System.out.println(length);
      |        Turtle.forward(length);
      |        Turtle.turnRight(ANGLE);
      |    }
      |    public static void main(String[] args) {
      |        while (true) { Turtle.turnRight(1.0); }
      |    }
      |}""".stripMargin)
    val program = ProgramForUnitTestExecution.fromSharedExpression(java, ProgrammingEnvironment.all)
      .fold(error => fail(error.message), identity)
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
      hidden <- ProgrammingUnitTestGrader("side-hidden", wrong, GradingImportance.HIDDEN_TEST,
        publishInvocationArguments = true, publishCommandComparison = true,
        sharedProgramEnvironment = Some(ProgrammingEnvironment.all)).gradeState(java, python)
    } yield {
      assertEquals(named.result, BeTestResult.Passed)
      assertEquals(startup.result, BeTestResult.Error("The unit-test execution exceeded its limits."))
      assertEquals(missing.result, BeTestResult.Failed)
      assertEquals(arity.result, BeTestResult.Failed)
      assertEquals(missing.testInvocation.orElse(arity.testInvocation), None)
      assertEquals(invalid.result, BeTestResult.Error("The program invocation did not complete."))
      assertEquals(different.result, BeTestResult.Failed)
      assertEquals(different.testInvocation.flatMap(_.target), Some("side"))
      assertEquals(different.testInvocation.flatMap(_.commandComparison).flatMap(_.actual), Some(TurtleCommand.Right(60.0)))
      assertEquals(hidden.gradingStatus, GradingStatus.Incorrect)
      assertEquals(hidden.additionalData, None)
    }
  }

  test("a shared unit-test grader can check a returned value with more arguments than it publishes") {
    val java = ProgrammingStateJavaStructured("""class Drawing {
      |    static double sideLength(double length, int a, int b, int c, int d, int e, int f, int g, int h) {
      |        return length / 3.0;
      |    }
      |    public static void main(String[] args) { return; }
      |}""".stripMargin)
    val grader = ProgrammingUnitTestGrader("length",
      """assert run_function("side_length", [12, 1, 2, 3, 4, 5, 6, 7, 8])["value"] == 4""",
      publishInvocationArguments = true,
      sharedProgramEnvironment = Some(ProgrammingEnvironment.all))
    for {
      passed <- grader.gradeState(java, python)
      failed <- grader.copy(pythonTestCode = grader.pythonTestCode.replace("== 4", "== 5")).gradeState(java, python)
    } yield {
      assertEquals(passed.gradingStatus, GradingStatus.Correct)
      assertEquals(failed.gradingStatus, GradingStatus.Incorrect)
      assertEquals(failed.additionalData.flatMap(_.testInvocation), None)
    }
  }

  test("a drawing test checks one named call and shares only a failed public invocation") {
    import it.evadid.workbook.elements.interactionElements.programming.programmingExerciseTurtle.TurtleGraphic
    val source = ProgrammingStateRaw(Python, "def side(n):\n    forward(n / 2)\n    forward(n / 2)\n")
    val testCode = """assert run_function("side", [12])["status"] == 'Completed'"""
    def testFor(length: Double) = ProgrammingUnitTestGrader("side", testCode, publishInvocationArguments = true,
      sharedProgramEnvironment = Some(ProgrammingEnvironment.all),
      drawingTest = Some(ProgrammingUnitTestGrader.DrawingTest.Matches(TurtleGraphic(List(TurtleCommand.Forward(length))))))
    for {
      correct <- testFor(12).gradeState(source, python)
      wrong <- testFor(40).gradeState(source, python)
      hidden <- testFor(40).copy(importance = GradingImportance.HIDDEN_TEST).gradeState(source, python)
      twice <- testFor(12).copy(pythonTestCode = testCode + "\n" + testCode).gradeState(source, python)
    } yield {
      assertEquals(correct.gradingStatus, GradingStatus.Correct)
      assertEquals(correct.additionalData, None)
      assert(!wrong.gradingStatus.isCorrect && !wrong.gradingStatus.isError)
      assertEquals(wrong.additionalData.flatMap(_.testInvocation).flatMap(_.target), Some("side"))
      assertEquals(hidden.gradingStatus, wrong.gradingStatus)
      assertEquals(hidden.additionalData, None)
      assert(twice.gradingStatus.isError)
    }
  }

  test("a shared test can trace which function calls produced the drawing") {
    val java = ProgrammingStateJavaStructured("""class Drawing {
      |    static void side(double length) { branch(1, length); }
      |    static void branch(int level, double length) {
      |        if (level == 0) { Turtle.forward(length); return; }
      |        branch(level - 1, length / 2); Turtle.turnRight(90); branch(level - 1, length / 2);
      |    }
      |    public static void main(String[] args) { Turtle.forward(1); side(12); side(4); }
      |}""".stripMargin)
    val testCode = """assert [(c["name"], c["parent"], c["arguments"], c["start"], c["end"])
      |        for c in run_function("side", [12], trace_calls=True)["calls"]] == [
      |    ("side", None, (12,), 0, 3), ("branch", 0, (1, 12), 0, 3),
      |    ("branch", 1, (0, 6), 0, 1), ("branch", 1, (0, 6), 2, 3)]
      |assert [(c["start"], c["end"]) for c in run_program(trace_calls=True)["calls"] if c["name"] == "side"] == [(1, 4), (4, 7)]
      |assert run_function("side", [12], trace_calls=True)["recursiveCallCount"] == 2
      |assert run_program(trace_calls=True)["recursiveCallCount"] == 4
      |assert "calls" not in run_function("side", [12])
      |assert "calls" not in run_program()""".stripMargin
    val grader = ProgrammingUnitTestGrader("branches", testCode, sharedProgramEnvironment = Some(ProgrammingEnvironment.all))
    for {
      passed <- grader.gradeState(java, python)
      hidden <- grader.copy(pythonTestCode = """assert run_program(trace_calls=True)["calls"] == []""",
        importance = GradingImportance.HIDDEN_TEST, publishInvocationArguments = true).gradeState(java, python)
    } yield {
      assertEquals(passed.gradingStatus, GradingStatus.Correct)
      assertEquals(hidden.gradingStatus, GradingStatus.Incorrect)
      assertEquals(hidden.additionalData, None)
    }
  }

  test("drawing checks distinguish an unused recursive result and ink outside the required method") {
    import it.evadid.workbook.elements.interactionElements.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.DrawingTest
    import it.evadid.workbook.elements.interactionElements.programming.programmingExerciseTurtle.TurtleGraphic
    val source = """class Drawing {
      |    static int count(int n) { if (n == 0) { return 1; } return 1 + count(n - 1); }
      |    static void side(int n) { Turtle.forward(count(n)); }
      |    public static void main(String[] args) { side(2); }
      |}""".stripMargin
    val recursive = ProgrammingUnitTestGrader("recursive", """assert run_function("side", [2])["status"] == 'Completed'""",
      sharedProgramEnvironment = Some(ProgrammingEnvironment.all),
      drawingTest = Some(DrawingTest.Matches(TurtleGraphic(List(TurtleCommand.Forward(3.0))), requireRecursion = true)))
    val owner = recursive.copy(pythonTestCode = """assert run_program()["status"] == 'Completed'""",
      drawingTest = Some(DrawingTest.DrawnBy("side")))
    val student = ProgrammingStateJavaStructured(source)
    for {
      used <- recursive.gradeState(student, python)
      ignored <- recursive.gradeState(ProgrammingStateJavaStructured(source.replace("Turtle.forward(count(n));", "count(n); Turtle.forward(3);")), python)
      owned <- owner.gradeState(student, python)
      extra <- owner.gradeState(ProgrammingStateJavaStructured(source.replace("side(2);", "Turtle.forward(1); side(2);")), python)
    } yield {
      assertEquals(used.gradingStatus, GradingStatus.Correct)
      assertEquals(ignored.gradingStatus, GradingStatus.Incorrect)
      assertEquals(owned.gradingStatus, GradingStatus.Correct)
      assertEquals(extra.gradingStatus, GradingStatus.Incorrect)
    }
  }

  test("shared tests reject functions whose names coincide after conversion") {
    val java = ProgrammingStateJavaStructured("""class Drawing {
      |    static int sideLength() { return 1; }
      |    static int side_length() { return 2; }
      |    public static void main(String[] args) { }
      |}""".stripMargin)
    val program = ProgramForUnitTestExecution.fromSharedExpression(java, ProgrammingEnvironment.all)
    assertEquals(program.left.toOption.map(_.message), Some("Two functions have the same name after conversion to Python."))
  }

  test("Snap answers run as straight-line turtle blocks; other Snap programs are reported as unsupported") {
    val straight = ProgrammingStateRaw(Python, "forward(20)\nright(90)\n" * 4)
    val answers = List[ProgrammingState](straight.toSnapXml, straight.toSnapScalaModel.toOption.get)
    for {
      passed <- Future.traverse(answers)(answer => status(squareTest, answer))
      loop <- status(squareTest, square.toSnapXml)
    } yield {
      assertEquals(passed, List.fill(answers.size)(GradingStatus.Correct))
      assertEquals(errorMessage(loop), "These Snap blocks do not yet have a verified unit-test translation.")
    }
  }

  test("Java pen controls have canonical arity in public evidence") {
    def drawing(commands: String) = ProgrammingStateRaw(Java,
      s"class Drawing { public static void main(String[] args) { $commands } }")
    val bothPenControls = drawing("Turtle.penUp(); Turtle.forward(20); Turtle.penDown();")
    val onlyPenDown = drawing("Turtle.forward(20); Turtle.penDown();")
    val matching = """assert run_program()["commands"] == [["penup", 0], ["forward", 20], ["pendown", 0]]"""
    val forward = """assert run_program()["commands"] == [["forward", 20]]"""
    val wrongDistance = matching.replace("20", "19")
    val invalidPenSlot = wrongDistance.replace("0]", "1]")
    for {
      same <- grader(matching, observe = true).gradeState(bothPenControls, python)
      up <- grader(forward, invocation = true, comparison = true).gradeState(bothPenControls, python)
      down <- grader(forward, invocation = true, comparison = true).gradeState(onlyPenDown, python)
      distance <- grader(wrongDistance, invocation = true, comparison = true).gradeState(bothPenControls, python)
      invalid <- grader(invalidPenSlot, invocation = true, comparison = true).gradeState(bothPenControls, python)
      privateResult <- grader(forward, GradingImportance.HIDDEN_TEST, observe = true, invocation = true, comparison = true)
        .gradeState(bothPenControls, python)
    } yield {
      assert(same.gradingStatus.isCorrect)
      val commands = same.additionalData.flatMap(_.programObservation).getOrElse(fail("no output")).commands
      assertEquals(commands.toList, List(TurtleCommand.PenUp, TurtleCommand.Forward(20.0), TurtleCommand.PenDown))
      val differences = List(up, down, distance).map(_.additionalData.flatMap(_.testInvocation)
        .flatMap(_.commandComparison).getOrElse(fail("no comparison")))
      assertEquals(differences.map(_.commandIndex), List(0, 1, 1))
      val expected: List[Option[TurtleCommand[Double]]] = List(Some(TurtleCommand.PenUp), Some(TurtleCommand.PenDown), Some(TurtleCommand.Forward(20.0)))
      assertEquals(differences.map(_.actual), expected)
      assertEquals(invalid.additionalData.flatMap(_.testInvocation).flatMap(_.commandComparison), None)
      assertEquals(privateResult.additionalData, None)
    }
  }

  test("a failed test publishes the observed drawing only when the test is visible") {
    val wrong = ProgrammingStateRaw(Python, "forward(10)\nright(90)\n")
    for {
      visible <- grader(squareTest, observe = true).gradeState(wrong, python)
      hidden <- grader(squareTest, GradingImportance.HIDDEN_TEST, observe = true).gradeState(wrong, python)
    } yield {
      assertEquals(visible.gradingStatus, GradingStatus.Incorrect)
      val observation = visible.additionalData.flatMap(_.programObservation).getOrElse(fail("no observation"))
      assertEquals(observation.commandCount, 2)
      assertEquals(observation.commands.map(_.name.universalInterpretation()), Seq("forward", "right"))
      assertEquals(hidden.gradingStatus, GradingStatus.Incorrect)
      assertEquals(hidden.additionalData, None, "a hidden test reveals nothing about the program")
    }
  }

  test("a failed test publishes the invocation and the first differing command when allowed") {
    val wrong = ProgrammingStateRaw(Python, "forward(20)\nright(45)\n")
    for {
      detailed <- grader(squareTest, invocation = true, comparison = true).gradeState(wrong, python)
      plain <- grader(squareTest).gradeState(wrong, python)
      hidden <- grader(squareTest, GradingImportance.HIDDEN_TEST, invocation = true, comparison = true).gradeState(wrong, python)
    } yield {
      val invocation = detailed.additionalData.flatMap(_.testInvocation).getOrElse(fail("no invocation"))
      assertEquals(invocation.target, None, "the whole program ran")
      val difference = invocation.commandComparison.getOrElse(fail("no comparison"))
      assertEquals((difference.actualCount, difference.expectedCount, difference.commandIndex), (2, 8, 1))
      assertEquals(difference.actual.map(_.args), Some(List(45.0)))
      assertEquals(difference.expected.map(_.args), Some(List(90.0)))
      assertEquals(plain.additionalData, None)
      assertEquals(hidden.additionalData, None)
    }
  }

  test("without a Python worker, or with an unexpected reply, the test reports an error rather than a grade") {
    val chatty = runPython.toLocalExecutionClient((request, _) => Future(CPythonRuntime.run(request)).map(_.copy(stdout = "noise")))
    val broken = runPython.toLocalExecutionClient((_, _) => Future.successful(RunPythonResult(ujson.Obj("status" -> "maybe"), "", "", Nil)))
    for {
      missing <- status(squareTest, square, Nil)
      noisy <- status(squareTest, square, Seq(chatty))
      invalid <- status(squareTest, square, Seq(broken))
    } yield {
      assertEquals(errorMessage(missing), "Unit-test execution is unavailable.")
      assertEquals(errorMessage(noisy), "The unit-test service returned an invalid result.")
      assertEquals(errorMessage(invalid), "The unit-test service returned an invalid result.")
    }
  }
}
