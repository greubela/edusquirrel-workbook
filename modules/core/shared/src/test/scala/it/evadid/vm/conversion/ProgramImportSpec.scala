package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, Java, Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ProgrammingProjectFormat, SourceKind}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation,
  ProgrammingStateSnapScalaModel}
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.ExecutionContext.Implicits.global

class ProgramImportSpec extends FunSuite {
  private val javaClass = "public class Main {\n  public static void main(String[] args) {\n    int x = 3;\n    System.out.println(x * 2);\n  }\n}"
  private val python = "def square(x):\n    return x * x\n\nprint(square(4))\n"
  private def file(kind: SourceKind) = ProgrammingProjectFormat.SingleFile(ModuleFormat(kind, ModuleEncoding.Source))
  private lazy val snapXml = new String(ProgrammingStateConverter.toBytes(ProgrammingStateSnapScalaModel.mini, file(SourceKind.SnapProject)).orThrow, UTF_8)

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
    assert(ProgramImport.plan(ProgramImport.text(whileElse, Python), Set.empty, Python).unsupported.exists(!_.unreadable),
      "while-else parses, but has no shared form")
    assertEquals(ProgramImport.detect(whileElse, Java), Python)
  }

  test("ambiguous text goes to the answer's language, then to Java") {
    assertEquals(ProgramImport.detect("", Python), Python)
    assertEquals(ProgramImport.detect("hello world this is text", Python), Python)
    assertEquals(ProgramImport.detect("hello world this is text", Java), Java)
    assertEquals(ProgramImport.detect("hello world this is text", SnapLanguage), Java)
  }

  test("pasted Python imported into a Java answer is converted to Java with the answer's libraries") {
    val plan = ProgramImport.plan(ProgramImport.text("forward(100)\nright(90)\n", Python), Set(KnownDependencies.turtle), Java)
    assertEquals((plan.language, plan.unsupported, plan.notAllowed), (Python, Vector.empty, Set.empty))
    val answer = plan.answer.getOrElse(fail(s"imports: ${plan.converted.failure}"))
    assertEquals((answer.associatedLanguage, answer.availableDependencies), (Java, Set(KnownDependencies.turtle)))
    assert(answer.asInstanceOf[ProgrammingStateInternalRepresentation].text.contains("forward(100)"), answer)
  }

  test("an overridden language reads the text as that language, its unreadable parts reported") {
    val plan = ProgramImport.plan(ProgramImport.text(python, Java), Set.empty, Java)
    assertEquals(plan.language, Java)
    assert(plan.unsupported.nonEmpty && plan.unsupported.forall(_.unreadable), plan.unsupported)
  }

  test("libraries the program uses but the answer does not depend on are reported and left out") {
    val plan = ProgramImport.plan(ProgramImport.text("forward(100)\n", Python), Set.empty, Python)
    assertEquals(plan.notAllowed, Set(KnownDependencies.turtle))
    assertEquals(plan.answer.map(_.availableDependencies), Some(Set.empty))
  }

  test("a program that does not convert to the answer's language is not imported") {
    val plan = ProgramImport.plan(ProgramImport.text("forward(\n", Python), Set(KnownDependencies.turtle), Java)
    assert(plan.conversion.isInstanceOf[TargetConversion.Blocked], plan.conversion)
    assertEquals(plan.answer, None)
  }

  test("files are read in the format their name gives; unknown extensions are refused") {
    for {
      unknown <- ProgramImport.readFile("notes.txt", "x".getBytes(UTF_8))
      java <- ProgramImport.readFile("Main.java", javaClass.getBytes(UTF_8))
      snap <- ProgramImport.readFile("Project.xml", snapXml.getBytes(UTF_8))
    } yield {
      assert(unknown.swap.exists(_.getInLanguage(English).contains("notes.txt cannot be imported")), unknown)
      val fromJava = ProgramImport.plan(java.toOption.get, Set.empty, Python)
      assertEquals((fromJava.language, fromJava.answer.map(_.associatedLanguage)), (Java, Some(Python)))
      val fromSnap = ProgramImport.plan(snap.toOption.get, Set(KnownDependencies.turtle), SnapLanguage)
      assertEquals((fromSnap.language, fromSnap.conversion), (SnapLanguage, TargetConversion.Lossless))
      assertEquals(fromSnap.notAllowed, Set.empty)
    }
  }

  test("a .jsh file is read as loose code and imported into a Java answer as its class Main") {
    val script = "static int calls = 0;\nint twice(int x) {\n    calls = calls + 1;\n    return 2 * x;\n}\nSystem.out.println(twice(3) + calls);\n"
    ProgramImport.readFile("script.jsh", script.getBytes(UTF_8)).map { raw =>
      val plan = ProgramImport.plan(raw.toOption.get, Set.empty, Java)
      assertEquals(plan.language, Java)
      assert(plan.reading.toOption.exists(_.isInstanceOf[ProgrammingStateBeExpression]), "loose code is read to the shared tree")
      val answer = plan.answer.getOrElse(fail(s"imports: ${plan.converted.failure}")).asInstanceOf[ProgrammingStateInternalRepresentation]
      assert(answer.text.contains("class Main {\n    static int calls = 0;"), answer.text)
      assertEquals(answer.toBeExpression.programExecution.stdout, "7\n")
    }
  }

  test("a downloaded BlueJ project imports its classes; the library class it carries is its library") {
    val state = ProgrammingState.fromRaw("public class Main {\n  public static void main(String[] args) {\n    Turtle.forward(Helper.twice(5));\n  }\n}\n" +
      "class Helper {\n  static int twice(int x) { return 2 * x; }\n}", Java, Set(KnownDependencies.turtle))
    val bytes = ProgrammingStateConverter.toBytes(state, ProgrammingProjectFormat.BlueJ("Drawing")).orThrow
    ProgramImport.readFile("Drawing.zip", bytes).map { raw =>
      val read = raw.toOption.get
      assert(read.modules.exists(_.id.path == "Turtle.java"), read.modules.map(_.id))
      val plan = ProgramImport.plan(read, Set(KnownDependencies.turtle), Java)
      assertEquals((plan.language, plan.notAllowed), (Java, Set.empty))
      assert(plan.reading.toOption.exists(_.isInstanceOf[ProgrammingStateBeExpression]), "several classes are read to the shared tree")
      val answer = plan.answer.getOrElse(fail(s"imports: ${plan.converted.failure}")).asInstanceOf[ProgrammingStateInternalRepresentation]
      assertEquals(answer.definedClasses.keySet, Set("Main", "Helper").map(it.evadid.vm.naming.BeEntityName.fromCodeString), answer.text)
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
      assertEquals((evaPlan.language, evaPlan.answer.map(_.associatedLanguage)), (EvaLanguage, Some(Python)))
    }
  }
}
