package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.vm.execution.{ProgramRun, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.SourceIdentity

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.state.*
import munit.FunSuite
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.execution.ExecutionOutcome
import it.evadid.vm.diagnostics.{DiagnosticKind, UnsupportedReason}

class ProgramAnalysisSpec extends FunSuite {
  test("Python runs as written; other languages are converted to Python for dynamic execution") {
    val python = "forward(10)\nprint('x', end='')\n"
    assertEquals(ProgramAnalysis.of(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries)).python.map(_.map(_.text).mkString), Right(python.trim))
    val java = ProgramAnalysis.of(ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] a) { System.out.println(1); } }", Java, KnownDependencies.libraries))
    assert(java.python.map(_.map(_.text).mkString).exists(_.contains("print(1)")), java.python.map(_.map(_.text).mkString))
  }

  test("a run goes as far as the program does: Java's unsupported and unreadable parts raise where it reaches them (D7)") {
    val source = "class Base {}\nclass Bad extends Base {}\nclass Main {\n  static void main(String[] args) {\n    forward(10);\n" +
      "    System.out.println(args);\n    x +;\n    forward(20);\n  }\n}"
    val python = ProgramAnalysis.of(ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)).python.map(_.map(_.text).mkString)
    assert(python.isRight, python)
    val written = python.toOption.get
    assert(written.startsWith("class EvaNotSupported(Exception):"), written)
    // Each part raises with its first line, in order between what runs before and after it.
    val order = Seq("turtle.forward(10)", "_eva_not_supported(\"args\")", "_eva_not_supported(\"x +;\")", "turtle.forward(20)")
      .map(written.indexOf)
    assert(order.forall(_ >= 0) && order == order.sorted, written)
    // An unsupported class raises once it is constructed.
    assert(written.contains("class Bad:\n    def __init__(self, *args, **kwargs):\n        _eva_not_supported(\"class Bad extends Base {}\")"), written)
    // A program without such parts is written as before.
    val plain = ProgramAnalysis.of(ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] a) { forward(1); } }", Java,
      KnownDependencies.libraries)).python.map(_.map(_.text).mkString)
    assert(plain.exists(!_.contains("EvaNotSupported")), plain)
  }

  test("the static run also goes up to source it cannot read, and stops there (D7)") {
    val source = "public class Main {\n  public static void main(String[] args) {\n    forward(50);\n    int y = = ;\n    forward(20);\n  }\n}"
    val run = it.evadid.vm.execution.ProgramRun.of(ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries),
      it.evadid.vm.execution.ProgramRunRequest())
    assertEquals(run.turtleCommands.map(_.args), List(Seq(50.0)))
    assertEquals(run.failure, Some(MessageText.Untranslated(it.evadid.vm.execution.BeProgramInterpreter.stoppedAt + "int y = = ;")))
  }

  test("Python that cannot be read has no run, as it would not start; Python with unsupported parts runs as written") {
    assert(ProgramAnalysis.of(ProgrammingState.fromRaw("forward(1)\nx +\n", Python, KnownDependencies.libraries)).python.isLeft)
    assert(ProgramAnalysis.of(ProgrammingState.fromRaw("forward(1)\n", Python, KnownDependencies.libraries)).python.isRight)
  }

  test("comment-only Java blocks remain runnable Python suites") {
    val source =
      """class Marker {}
        |class Main {
        |  static void later() {
        |    // TODO
        |    // keep both comments
        |  }
        |  static void main(String[] args) {
        |    if (true) { // then
        |    } else if (false) { // next
        |    } else { // otherwise
        |    }
        |    for (int i = 0; i < 1; i++) { // loop
        |    }
        |    while (false) { // waiting
        |    }
        |    later();
        |    System.out.println("#done");
        |  }
        |}""".stripMargin
    val python = ProgramAnalysis.of(ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)).python.map(_.map(_.text).mkString).fold(fail(_), identity)
    assert(python.contains("class Marker:\n    pass"), python)
    // Main's static methods are global functions.
    assert(python.contains("def later():\n    # TODO\n    # keep both comments\n    pass"), python)
    Seq("then", "next", "otherwise", "loop", "waiting").foreach { comment =>
      assert(python.contains(s"        # $comment\n        pass"), python)
    }
    assertEquals(python.linesIterator.count(_.trim == "pass"), 7)
    assert(python.contains("    later()\n    print(\"#done\")"), python)
  }

  test("static facts come from the shared BeExpression") {
    val drawing = ProgramAnalysis.of(ProgrammingState.fromRaw("for _ in range(2):\n    forward(10)\n    right(90)\n", Python, KnownDependencies.libraries))
    assertEquals(drawing.drawing.map(_.size), Right(4))
    assertEquals(drawing.unknownDependency, None)
    val unknown = ProgramAnalysis.of(ProgrammingState.fromRaw("helper(3)\n", Python, KnownDependencies.libraries))
    assertEquals(unknown.unknownDependency.map(_.definedFunctions.map(_.functionTypeInfo.displayName.spelling())), Some(List("helper")))
  }

  test("the startup run keeps the commands of an early stop with its status") {
    val state = ProgrammingState.fromRaw("forward(10)\nwhile True:\n    right(1)\n", Python, KnownDependencies.libraries)
    val analysis = ProgramAnalysis.of(state)
    val run = analysis.run
    assertEquals(run.outcome, ExecutionOutcome.LimitExceeded)
    assertEquals(run.turtleCommands.head, TurtleCommand.Forward(10.0))
    assertEquals(run, ProgramRun.of(state), "the analysis holds the program's one startup run")
    assert(analysis.completedCommands.isLeft)
    assertEquals(upickle.default.read[ProgramAnalysis](upickle.default.write(analysis)), analysis)
  }

  test("a run places its calls in the reading its tree comes from, also when later readings evicted it from the cache") {
    val runnable = RunnableProgram.of(ProgrammingState.fromRaw("forward(17)\nright(23)\nforward(29)\n", Python, KnownDependencies.libraries))
    val program = runnable.expression.fold(fail(_), _.expression)
    (1 to 40).foreach(n => ProgrammingStateConverter.toBeExpression(ProgrammingState.fromRaw(s"forward($n)\n", Python, KnownDependencies.libraries)))
    assertEquals(program.subtree.flatMap(node => runnable.sites.get(SourceIdentity(node)).map(_.line)).distinct.sorted, Seq(1, 2, 3))
  }

  test("unknown calls, reads and writes in Java are located by the parser") {
    val source = "class Main {\n  static void main(String[] a) {\n    System.out2.println(1);\n    Object x = Config.screen.limit;\n" +
      "    Config.screen.limit = 3;\n    helper(2);\n    System.out.println(x);\n  }\n}"

    def located(state: ProgrammingState) = ProgramAnalysis.of(state).diagnostics.map(warning =>
      (warning.subject *: warning.range(source)))

    val expected = Seq(("System.out2.println", 3, 5, 3, 24), ("Config.screen.limit", 4, 16, 4, 35),
      ("Config.screen.limit", 5, 5, 5, 24), ("helper", 6, 5, 6, 11))
    assertEquals(located(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)), expected)
    assertEquals(located(ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)), expected)
    assertEquals(ProgramAnalysis.of(ProgrammingState.fromRaw("helper(3)\n", Python, KnownDependencies.libraries)).diagnostics.map(w => w.subject *: w.range("helper(3)")), Seq(("helper", 1, 1, 1, 7)))
    val warned = ProgramAnalysis.of(ProgrammingState.fromRaw("class Main {\n  static void main(String[] a) {\n    int x = 1;\n" +
      "    assert x > 0;\n    x +;\n  }\n}", Java, KnownDependencies.libraries)).diagnostics
    assertEquals(warned.map(warning => (warning.kind, warning.startLine)),
      Seq((DiagnosticKind.Unreadable, 5), (DiagnosticKind.Unsupported(UnsupportedReason.Construct("assert")), 4)))
  }

  test("unsupported source blocks the static drawing but not dynamic execution") {
    val analysis = ProgramAnalysis.of(ProgrammingState.fromRaw("print('a', sep='')\nforward(1)\n", Python, KnownDependencies.libraries))
    assertEquals(analysis.unsupportedSource.size, 1)
    assert(analysis.drawing.isLeft)
    assert(analysis.completedCommands.isLeft, "the interpreter stops at the unsupported line, as graders see it")
    assert(analysis.python.isRight)
    assertEquals(upickle.default.read[ProgramAnalysis](upickle.default.write(analysis)), analysis)
  }
}
