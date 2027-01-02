package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, English, EvaLanguage, Java, Python, Scala, SnapLanguage}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.state.{
  ProgrammingState, ProgrammingStateTextBased,
  ProgrammingStateSnapStructured
}
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.vm.naming.BeEntityName
import java.util.Base64
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.vm.diagnostics.DiagnosticKind

class ProgramImportSpec extends FunSuite {
  private val javaClass = "public class Main {\n  public static void main(String[] args) {\n    int x = 3;\n    System.out.println(x * 2);\n  }\n}"
  private val python = "def square(x):\n    return x * x\n\nprint(square(4))\n"

  private def file(kind: SourceKind) = ProgrammingProjectFormat.SingleFile(ModuleFormat(kind, ModuleEncoding.Source))

  private lazy val snapXml = new String(ProgrammingStateConverter.toBytes(ProgrammingStateSnapStructured.mini, file(SourceKind.SnapProject)).orThrow, UTF_8)

  test("detection picks the language whose parse leaves the fewest unparsable nodes, Snap XML by its content") {
    assertEquals(ProgramImport.detect(javaClass, Python), Java)
    assertEquals(ProgramImport.detect("int x = 3;\nSystem.out.println(x);", Python), Java)
    assertEquals(ProgramImport.detect(python, Java), Python)
    assertEquals(ProgramImport.detect("class A:\n    def __init__(self):\n        self.x = 1\n", Java), Python)
    assertEquals(ProgramImport.detect("x = 1", Java), Python, "Java cannot read a statement without its semicolon")
    assertEquals(ProgramImport.detect(snapXml, Java), SnapLanguage)
    assertEquals(ProgramImport.detect("<b>not Snap</b>", Python), Python, "text that only starts like XML is read as code")
  }

  test("only the parse counts: parts that parse but have no shared form do not count against a language") {
    val whileElse = "x = 3\nwhile x > 0:\n    x -= 1\nelse:\n    print(x)\n"
    assert(ProgramImport.plan(ProgramImport.text(whileElse, Python), Set.empty, Python).unsupported.exists(_.kind != DiagnosticKind.Unreadable),
      "while-else parses, but has no shared form")
    assertEquals(ProgramImport.detect(whileElse, Java), Python)
  }

  test("text that declares something in Scala's words is read as Scala") {
    assertEquals(ProgramImport.detect("def double(n: Int): Int = n * 2\n\n@main def main(): Unit = {\n    println(double(4))\n}", Python), Scala)
    assertEquals(ProgramImport.detect("class Hund(var name: String)\n\nval hund = new Hund(\"Rex\")", Java), Scala)
  }

  test("ambiguous text goes to the answer's language, then to Java") {
    assertEquals(ProgramImport.detect("", Python), Python)
    assertEquals(ProgramImport.detect("hello world this is text", Python), Python)
    assertEquals(ProgramImport.detect("hello world this is text", Java), Java)
    assertEquals(ProgramImport.detect("hello world this is text", SnapLanguage), Java)
  }

  test("pasted Python imported into a Java answer is converted to Java with the answer's libraries") {
    val plan = ProgramImport.plan(ProgramImport.text("forward(100)\nright(90)\n", Python), Set(KnownDependencies.turtle), Java)
    assertEquals((plan.languages, plan.unsupported, plan.notAllowed), (Vector(Python), Vector.empty, Set.empty))
    val answer = plan.answer.getOrElse(fail(s"imports: ${plan.conversion.failure}"))
    assertEquals((answer.associatedLanguage, answer.availableDependencies), (Java, Set(KnownDependencies.turtle)))
    assert(answer.asInstanceOf[ProgrammingStateTextBased].moduleTexts.head.contains("forward(100)"), answer)
    val converted = plan.conversion.orThrow
    assertEquals((converted.added, converted.missing), (Set.empty, Set.empty), "the answer depends on the exercise's libraries")
  }

  test("an overridden language reads the text as that language, its unreadable parts reported") {
    val plan = ProgramImport.plan(ProgramImport.text(python, Java), Set.empty, Java)
    assertEquals(plan.languages, Vector(Java))
    assert(plan.unsupported.nonEmpty && plan.unsupported.forall(_.kind == DiagnosticKind.Unreadable), plan.unsupported)
  }

  test("libraries the program uses but the answer does not depend on are reported and left out") {
    val plan = ProgramImport.plan(ProgramImport.text("forward(100)\n", Python), Set.empty, Python)
    assertEquals(plan.notAllowed, Set(KnownDependencies.turtle))
    assertEquals(plan.answer.map(_.availableDependencies), Some(Set.empty))
    assertEquals(plan.conversion.orThrow.missing, Set(KnownDependencies.turtle), "the report lists them as called without a dependency")
  }

  test("an Arduino sketch brings its library, also into a Python answer") {
    val sketch = "void setup() {\n  pinMode(LED_BUILTIN, OUTPUT);\n}\n\nvoid loop() {\n  digitalWrite(LED_BUILTIN, HIGH);\n}\n"
    val plan = ProgramImport.plan(ProgramImport.text(sketch, ArduinoC), Set.empty, Python)
    assertEquals((plan.languages, plan.notAllowed), (Vector(ArduinoC), Set.empty))
    assertEquals(plan.answer.map(_.availableDependencies), Some(Set(KnownDependencies.arduino)))
  }

  test("a program that does not convert to the answer's language is not imported") {
    val plan = ProgramImport.plan(ProgramImport.text("forward(\n", Python), Set(KnownDependencies.turtle), Java)
    assert(plan.conversion.failure.nonEmpty, plan.conversion)
    assertEquals(plan.answer, None)
  }

  /** `tar --format=pax -czf` of `Project/Main.java` (printing 7) beside a macOS resource fork `Project/._Main.java`. */
  private val tarGz = Base64.getDecoder.decode("H4sIAAAAAAAAA+3Xy2rCQBQG4Kx9ilnqJiYzmUykdN9NQXBZSpnGIBFjJJmIpfjuPREDEry1JNHi/20megIzXv5ziD0c681LpKdRlg/HWTqPQmM1zCG+5+1WUl8dV3DLlcJRSvmC032u63uOxTZNH+SYIjc6o6N0sdcdEg5LTJxEz64aKS4DT3I78IWQIxXwHlX12Wp4unrrTwbX2Ed+2OYeZcaVlCfzX17X8s/L/Ms2D1Wp8p+l6dnGd6n+T1W//8EUsD9edby053qtm9nj9/1fSFrQ/zuA/v/Yqvw3HvoDl/JPHaCef1cJi3WSyQfv/530WLhbR+Z/443gD/OfXmD+dwHz/7FV+W9v+l+Rf1l//uN0gfnfhVXxuYhDFi50nrPyT8C+e4zs36cvx9CyTuMpS6jan5gsXs7e3pnOZvlgf3Np8pWbKLHTwtgrusUsln01eNqVt70tugEAAAAAAAAAAMAN/AAMuWv4ACgAAA==")

  test("files are read in the format their name gives; unknown extensions are refused") {
    for {
      unknown <- ProgramImport.readFile("notes.txt", "x".getBytes(UTF_8))
      java <- ProgramImport.readFile("Main.java", javaClass.getBytes(UTF_8))
      snap <- ProgramImport.readFile("Project.xml", snapXml.getBytes(UTF_8))
      archived <- ProgramImport.readFile("Project.tar.gz", tarGz)
    } yield {
      val fromTarGz = archived.toOption.get
      assertEquals(fromTarGz.modules.map(_.text.trim), Vector("public class Main {\n    public static void main(String[] args) {\n" +
        "        System.out.println(7);\n    }\n}"), "the resource fork is left out")
      assert(unknown.swap.exists {
        case ProgramImport.Unreadable.Reason(message) => message.getInLanguage(English).contains("notes.txt cannot be imported")
        case ProgramImport.Unreadable.NoProgram => false
      }, unknown)
      val fromJava = ProgramImport.plan(java.toOption.get, Set.empty, Python)
      assertEquals((fromJava.languages, fromJava.answer.map(_.associatedLanguage)), (Vector(Java), Some(Python)))
      val fromSnap = ProgramImport.plan(snap.toOption.get, Set(KnownDependencies.turtle), SnapLanguage)
      assertEquals(fromSnap.languages, Vector(SnapLanguage))
      assertEquals(fromSnap.conversion.diagnostics.filter(_.kind != DiagnosticKind.Notice), Vector.empty, "nothing changes")
      assertEquals(fromSnap.notAllowed, Set.empty)
    }
  }

  test("an archive without modules holds no program") {
    val emptyZip = Array[Byte](0x50, 0x4b, 0x05, 0x06) ++ Array.fill[Byte](18)(0)
    ProgramImport.readFile("empty.zip", emptyZip).map(read => assertEquals(read, Left(ProgramImport.Unreadable.NoProgram)))
  }

  test("a .jsh file is imported into a Java answer as its loose statements, as written") {
    val script = "static int calls = 0;\nint twice(int x) {\n    calls = calls + 1;\n    return 2 * x;\n}\nSystem.out.println(twice(3) + calls);\n"
    ProgramImport.readFile("script.jsh", script.getBytes(UTF_8)).map { raw =>
      val plan = ProgramImport.plan(raw.toOption.get, Set.empty, Java)
      assertEquals(plan.languages, Vector(Java))
      assert(!plan.conversion.stepDiagnostics.exists(_.step.id.value == "convertible-raw-text"), "the loose code stays text")
      val answer = plan.answer.getOrElse(fail(s"imports: ${plan.conversion.failure}")).asInstanceOf[ProgrammingStateTextBased]
      assertEquals(answer.modules.map(module => module.format.kind -> module.text), Vector(SourceKind.JavaStatements -> script))
      assertEquals(answer.toBeExpression.startupRun.stdout, "7\n")
    }
  }

  test("a downloaded BlueJ project imports its classes; the library class it carries is its library") {
    val state = ProgrammingState.fromRaw("public class Main {\n  public static void main(String[] args) {\n    Turtle.forward(Helper.twice(5));\n  }\n}\n" +
      "class Helper {\n  static int twice(int x) { return 2 * x; }\n}", Java, Set(KnownDependencies.turtle))
    val bytes = ProgrammingStateConverter.toBytes(state, ProgrammingProjectFormat.BlueJ("Drawing")).orThrow
    ProgramImport.readFile("Drawing.zip", bytes).map { raw =>
      val read = raw.toOption.get
      assert(read.modules.exists(_.id.name == "Turtle.java"), read.modules.map(_.id))
      val plan = ProgramImport.plan(read, Set(KnownDependencies.turtle), Java)
      assertEquals((plan.languages, plan.notAllowed), (Vector(Java), Set.empty))
      assert(!plan.conversion.stepDiagnostics.exists(_.step.id.value == "convertible-raw-text"), "several classes stay text")
      val answer = plan.answer.getOrElse(fail(s"imports: ${plan.conversion.failure}")).asInstanceOf[ProgrammingStateTextBased]
      assertEquals(answer.modules.map(_.id.name), Vector("Main.java", "Helper.java"), "one module per class file, the library class left out")
      assertEquals(answer.modules.flatMap(module => ProgrammingStateTextBased(Vector(module), Set.empty).definedClasses.keys).toSet,
        Set("Main", "Helper").map(BeEntityName.fromCodeString))
      assertEquals(drawing(answer).size, 1)
      val withoutTurtle = ProgramImport.plan(read, Set.empty, Java)
      assertEquals(withoutTurtle.notAllowed, Set(KnownDependencies.turtle))
    }
  }

  test("an archive with its manifest and an Eva program read back") {
    val state = ProgrammingState.fromRaw("print(1)\n", Python)
    val archive = ProgrammingStateConverter.writeProject(ProgrammingStateConverter.toRaw(state, file(SourceKind.PythonModule)).orThrow,
      ProgrammingProjectFormat.Archive(project.ArchiveLayout.default))
    val eva = ProgrammingStateConverter.toBytes(state.toBeExpression, file(SourceKind.EvaExpression)).orThrow
    for {
      fromArchive <- ProgramImport.readFile("project.zip", archive)
      fromEva <- ProgramImport.readFile("program.evacode", eva)
    } yield {
      assertEquals(ProgramImport.plan(fromArchive.toOption.get, Set.empty, Python).answer, Some(state))
      val evaPlan = ProgramImport.plan(fromEva.toOption.get, Set.empty, Python)
      assertEquals((evaPlan.languages, evaPlan.answer.map(_.associatedLanguage)), (Vector(EvaLanguage), Some(Python)))
    }
  }
}
