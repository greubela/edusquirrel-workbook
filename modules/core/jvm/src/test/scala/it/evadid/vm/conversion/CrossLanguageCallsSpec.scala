package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.*
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import it.evadid.core.datastructures.language.MapTexts.getInLanguage

/** A program's modules may call each other across languages: a Java class calls a Python function and constructs a
  * Python class, Python code calls a Java class's static method and constructs a Java class. The modules are read one by
  * one and resolved in the whole-program stage (binding); the program runs alike in the interpreter, as the Python it
  * is executed as, and written as one Java or one Python module.
  */
class CrossLanguageCallsSpec extends FunSuite {
  private def module(path: String, kind: SourceKind, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(kind, ModuleEncoding.Source), text)

  private def java(path: String, text: String) = module(path, SourceKind.JavaCompilationUnit, text)

  private def python(path: String, text: String) = module(path, SourceKind.PythonModule, text)

  private def output[A](result: PipelineResult[A]): A = result match {
    case PipelineResult.Succeeded(value, _) => value
    case failed: PipelineResult.Failed => fail(s"${failed.step.id.value}: ${failed.error.message.getInLanguage(English)}")
  }

  private def tree(raw: RawProgram): ProgrammingStateBeExpression =
    output(ProgrammingStateConverter.convert(raw, AppLanguage.EvaLanguage, Set.empty)).state match {
      case program: ProgrammingStateBeExpression => program
      case other => fail(s"not a tree: $other")
    }

  private def runPython(code: String): String = {
    val process = new ProcessBuilder("python3", "-I", "-c", code).redirectErrorStream(true).start()
    val printed = new String(process.getInputStream.readAllBytes(), UTF_8)
    assertEquals(process.waitFor(), 0, s"$printed\n$code")
    printed
  }

  /** The program's output as the Python it runs as (Pyodide's path, here in CPython), in the interpreter where it has no
    * objects (`interpreted`; the interpreter runs no object operations), and written as one module of each text
    * language, read again and run alike; all of them `expected`.
    */
  private def runsEverywhere(raw: RawProgram, expected: String, interpreted: Boolean): Unit = {
    def runs(program: ProgrammingStateBeExpression, clue: String): Unit = {
      if interpreted then assertEquals(program.startupRun.stdout.trim, expected, s"interpreter: $clue")
      if CPythonRuntime.available then
        assertEquals(runPython(output(WritingSteps.pythonForExecution(program.expression))).trim, expected, s"as Python: $clue")
    }

    val program = tree(raw)
    runs(program, "read")
    for language <- Seq(Java, Python) do {
      val written = output(ProgrammingStateConverter.convertToLanguage(program, language))
      runs(output(ProgrammingStateConverter.toBeExpression(written)), s"written as one $language module:\n$written")
      if language == Python && CPythonRuntime.available then written match {
        case text: ProgrammingStateTextBased => assertEquals(runPython(text.modules.map(_.text).mkString("\n")).trim, expected, "written Python")
        case other => fail(s"not text: $other")
      }
    }
  }

  private val shapes = python("shapes.py",
    """def twice(x: int) -> int:
      |    return 2 * x
      |
      |class Point:
      |    def __init__(self, x: int, y: int):
      |        self.x = x
      |        self.y = y
      |
      |    def total(self) -> int:
      |        return self.x + self.y
      |""".stripMargin)

  test("a Java class calls a Python function and constructs a Python class, calling its method") {
    val calc = java("Calc.java",
      """public class Calc {
        |    public static int quadruple(int x) {
        |        return twice(twice(x));
        |    }
        |}""".stripMargin)
    val main = java("Main.java",
      """public class Main {
        |    public static void main(String[] args) {
        |        Point p = new Point(1, 2);
        |        System.out.println(twice(p.total()));
        |        System.out.println(Calc.quadruple(p.x));
        |    }
        |}""".stripMargin)
    runsEverywhere(RawProgram.of(shapes, Vector(calc, main)), "6\n4", interpreted = false)
  }

  private val counter = java("Counter.java",
    """public class Counter {
      |    private int value;
      |
      |    public Counter(int start) {
      |        this.value = start;
      |    }
      |
      |    public int next() {
      |        this.value = this.value + 1;
      |        return this.value;
      |    }
      |
      |    public static int square(int x) {
      |        return x * x;
      |    }
      |}""".stripMargin)

  test("Python code calls a Java class's static method and constructs a Java class, calling its methods") {
    val main = python("main.py",
      """c = Counter(3)
        |c.next()
        |print(c.next() + Counter.square(4))
        |""".stripMargin)
    runsEverywhere(RawProgram.of(counter, Vector(main)), "21", interpreted = false)
  }

  test("a Python function calls a Java static method, and Java calls that function") {
    val helper = python("helper.py",
      """def area(side: int) -> int:
        |    return Counter.square(side)
        |""".stripMargin)
    val main = java("Main.java",
      """public class Main {
        |    public static void main(String[] args) {
        |        System.out.println(area(5));
        |    }
        |}""".stripMargin)
    runsEverywhere(RawProgram.of(counter, Vector(helper, main)), "25", interpreted = true)
  }

  test("a Java class's static method calls a Python function, which calls a Java static method, in the interpreter too") {
    val helper = python("helper.py",
      """def cube(x: int) -> int:
        |    return x * Counter.square(x)
        |""".stripMargin)
    val calc = java("Calc.java",
      """public class Calc {
        |    public static int volume(int side) {
        |        return cube(side) + 1;
        |    }
        |}""".stripMargin)
    val main = python("main.py", "print(Calc.volume(3))\n")
    runsEverywhere(RawProgram.of(calc, Vector(helper, counter, main)), "28", interpreted = true)
  }
}
