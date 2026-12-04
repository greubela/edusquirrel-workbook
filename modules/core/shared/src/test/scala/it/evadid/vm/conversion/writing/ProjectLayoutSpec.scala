package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateSnapScalaModel}
import munit.FunSuite
import scala.concurrent.ExecutionContext.Implicits.global

class ProjectLayoutSpec extends FunSuite {
  private val program: ProgrammingStateBeExpression = ProgrammingState.fromRaw(
    """class Counter {
      |    int value;
      |
      |    Counter(int initial) {
      |        this.value = initial;
      |    }
      |
      |    int next() {
      |        this.value = this.value + 1;
      |        return this.value;
      |    }
      |}
      |
      |class Main {
      |    public static void main(String[] args) {
      |        Counter counter = new Counter(3);
      |        System.out.println(counter.next());
      |    }
      |}""".stripMargin, Java).toBeExpression

  private val counter: BeEntityName = program.expression.subtree.collectFirst {
    case owner: it.evadid.vm.code.defining.BeDefineClass if owner.name.universalInterpretation() == "counter" => owner.name
  }.get

  private def source(kind: SourceKind) = ModuleFormat(kind, ModuleEncoding.Source)
  private val java = source(SourceKind.JavaCompilationUnit)
  private val python = source(SourceKind.PythonModule)
  private def archive(classes: ModuleFormat, global: ModuleFormat, splitting: ModuleSplitting = ModuleSplitting.OneModulePerClass,
      overrides: Map[BeEntityName, ModuleFormat] = Map.empty) =
    ProgrammingProjectFormat.Archive(ArchiveLayout(classes, overrides, global, None, splitting))

  private def raw(format: ProgrammingProjectFormat, of: ProgrammingState = program): RawProgram =
    ProgrammingStateConverter.toRaw(of, format) match {
      case PipelineResult.Succeeded(output, _) => output
      case failed: PipelineResult.Failed => fail(failed.error.message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.English))
    }

  private def failure(format: ProgrammingProjectFormat, of: ProgrammingState = program): String = ProgrammingStateConverter.toRaw(of, format) match {
    case failed: PipelineResult.Failed => failed.error.message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.English)
    case PipelineResult.Succeeded(output, _) => fail(s"expected a failure, got $output")
  }

  test("a single file holds the whole program as its state prints it") {
    val written = raw(ProgrammingProjectFormat.SingleFile(java))
    assertEquals(written.modules.map(_.id.path), Vector("main.java"))
    assertEquals(written.modules.head.text, program.toJavaState.toString)
    assertEquals(raw(ProgrammingProjectFormat.SingleFile(python)).modules.head.text, program.toPythonState.toString)
  }

  test("an archive per class holds each class and the global code as modules") {
    val written = raw(archive(java, java))
    assertEquals(written.modules.map(_.id.path), Vector("Counter.java", "Main.java"))
    assert(written.modules.head.text.startsWith("class Counter"), written.modules.head.text)
    val pythonModules = raw(archive(python, python)).modules
    assertEquals(pythonModules.map(_.id.path), Vector("Counter.py", "main.py"))
    assert(pythonModules.last.text.contains("def main():"), pythonModules.last.text)
  }

  test("an archive per part groups the classes of one format") {
    assertEquals(raw(archive(java, python, ModuleSplitting.OneModulePerPart)).modules.map(_.id.path), Vector("classes.java", "main.py"))
  }

  test("a class override is keyed by the class's name in the program and mixes languages") {
    val written = raw(archive(java, java, overrides = Map(counter -> python)))
    assertEquals(written.modules.map(_.id.path), Vector("Counter.py", "Main.java"))
    assert(written.modules.head.text.startsWith("class Counter"), written.modules.head.text)
    assert(written.modules.head.text.contains("def next(self)"), written.modules.head.text)
    assertEquals(written.languages, Set[ProgrammingLanguage](Java, Python))
  }

  test("a Snap project is one module and cannot share the program with other kinds") {
    val snap = source(SourceKind.SnapProject)
    val turtle = ProgrammingState.fromRaw("for i in range(4):\n    print(i)\n", Python).toBeExpression
    assertEquals(raw(archive(snap, snap), turtle).modules.map(_.id.path), Vector("project.xml"))
    assertEquals(raw(archive(snap, snap), turtle).languages, Set[ProgrammingLanguage](SnapLanguage))
    assert(failure(archive(java, snap), turtle).contains("holds the whole program"))
  }

  test("the default layout writes classes as .java, the global code and the unused code as .jsh") {
    val written = raw(ProgrammingProjectFormat.Archive(ArchiveLayout.default))
    assertEquals(written.modules.map(_.id.path), Vector("Counter.java", "main.jsh"))
    assertEquals(written.modules.last.text, "Counter counter = new Counter(3);\nSystem.out.println(counter.next());")
  }

  /** Detached scripts, as converting Snap places them: the `unused_code` functions before the start. */
  private val detached = ProgrammingState.fromRaw(
    """count = 0
      |def helper():
      |    global count
      |    count = count + 1
      |def unused_code():
      |    helper()
      |    right(count)
      |def main():
      |    forward(1)
      |    helper()
      |main()
      |""".stripMargin, Python, KnownDependencies.libraries).toBeExpression
  private val fromSnap = ProgrammingStateSnapScalaModel.fromRaw(raw(ProgrammingProjectFormat.SingleFile(source(SourceKind.SnapProject)), detached)
    .modules.head.text).toBeExpression

  for (name, program) <- Seq("Java" -> program, "Python" -> detached, "Snap" -> fromSnap) do
    test(s"$name: the default layout's bytes read back as the program written as .java") {
      val format = ProgrammingProjectFormat.Archive(ArchiveLayout.default)
      val bytes = ProgrammingStateConverter.toBytes(program, format).toOption.get
      ProgrammingStateConverter.readProject(bytes, format).map { read =>
        val modules = read.toOption.get
        assertEquals(modules.modules.map(_.format.kind).toSet.contains(SourceKind.JavaStatements), true)
        val expression = ProgrammingStateConverter.toBeExpression(modules).toOption.get.expression
        assertEquals(expression, program.toJavaState.toBeExpression.expression)
        if name != "Java" then assert(modules.modules.exists(_.id.path == "UnusedCode.jsh"), modules.modules.map(_.id.path))
        else assertEquals(expression, program.expression)
      }
    }

  test("plain source drops meta information with a warning; an annotated module keeps it") {
    val visibilities = ProgrammingState.fromRaw(
      """class Box {
        |    int size;
        |}
        |
        |class Main {
        |    public static void main(String[] args) {
        |        System.out.println(new Box().size);
        |    }
        |}""".stripMargin, Java).toBeExpression
    ProgrammingStateConverter.toRaw(visibilities, ProgrammingProjectFormat.SingleFile(python)) match {
      case PipelineResult.Succeeded(output, warnings) =>
        assertEquals(output.modules.head.meta, ModuleMeta.empty)
        assert(warnings.nonEmpty)
      case failed: PipelineResult.Failed => fail(failed.toString)
    }
    val annotated = raw(ProgrammingProjectFormat.SingleFile(ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Annotated)), visibilities)
    assertNotEquals(annotated.modules.head.meta, ModuleMeta.empty)
  }

  test("written bytes read back as the written modules") {
    val format = archive(java, java, overrides = Map(counter -> python))
    val bytes = ProgrammingStateConverter.toBytes(program, format).toOption.get
    ProgrammingStateConverter.readProject(bytes, format).map(read => assertEquals(read, Right(raw(format))))
  }

  test("what storage cannot hold fails the packing step with a localized reason") {
    val huge = ProgrammingState.fromRaw("x" * (16 * 1024 * 1024 + 1), Java)
    ProgrammingStateConverter.toBytes(huge, ProgrammingProjectFormat.SingleFile(java)) match {
      case failed: PipelineResult.Failed =>
        assertEquals(failed.step.id.value, "write-project-bytes")
        assertEquals(failed.error.message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.German),
          "Das Projekt lässt sich nicht packen: A project file exceeds 16 MiB.")
      case succeeded => fail(s"expected a failure, got ${succeeded.toString.take(80)}")
    }
  }

  private val libraries = KnownDependencies.libraries

  test("a single file of the state's own kind holds the program as written; Eva's holds the shared tree's state") {
    val script = ProgrammingState.fromRaw("\n# Zählt.\nfor i in range(3):\n    print(i)   \n\n", Python, libraries)
    val written = raw(ProgrammingProjectFormat.SingleFile(python), script)
    assertEquals(written.modules.map(module => (module.id.path, module.text)), Vector("main.py" -> "# Zählt.\nfor i in range(3):\n    print(i)\n"))
    assertEquals(written.dependencies, Set.empty, "plain source keeps no libraries")
    val snap = ProgrammingStateSnapScalaModel.mini
    val project = raw(ProgrammingProjectFormat.SingleFile(source(SourceKind.SnapProject)), snap)
    assertEquals(project.modules.map(_.text), Vector(snap.projectXml))
    assertEquals(project.dependencies, Set.empty, "its scene header holds them")
    val eva = raw(ProgrammingProjectFormat.SingleFile(source(SourceKind.EvaExpression)), script)
    assertEquals(eva.modules.map(_.id.path), Vector("main.evacode"))
    assertEquals(ProgrammingState.serializer.deserialize(eva.modules.head.text), script.toBeExpression)
    assertEquals(raw(ProgrammingProjectFormat.SingleFile(java), script).modules.head.text, script.toJavaState.toString,
      "another language's file is written from the shared tree")
  }

  private val dogs = ProgrammingState.fromRaw(
    """package workbook;
      |import java.util.List;
      |import java.util.ArrayList;
      |
      |public class Main {
      |    public static void main(String[] args) {
      |        List<Hund> hunde = new ArrayList<>();
      |        hunde.add(new Hund("Bello"));
      |    }
      |}
      |
      |// Ein Hund mit Namen.
      |class Hund {
      |    private final String name;
      |    Hund(String name) { this.name = name; }
      |}
      |""".stripMargin, Java, libraries)

  private def blueJ(of: ProgrammingState): RawProgram = raw(ProgrammingProjectFormat.BlueJ("Hunde"), of)
  private def classFiles(of: ProgrammingState): Map[String, String] = blueJ(of).modules.map(module => module.id.path -> module.text).toMap

  test("a BlueJ project holds each class as written with all imports and its comments, without the package declaration") {
    val project = blueJ(dogs)
    val files = project.modules.map(module => module.id.path -> module.text).toMap
    assertEquals(project.modules.map(_.id.path), Vector("Main.java", "Hund.java"))
    files.values.foreach { text =>
      assert(text.startsWith("import java.util.List;\nimport java.util.ArrayList;"), text)
      assert(!text.contains("package workbook"), text)
    }
    assert(files("Main.java").contains("public class Main {") && !files("Main.java").contains("class Hund"), "classes are split, not repeated")
    assert(files("Hund.java").contains("// Ein Hund mit Namen.\n\nclass Hund {"), files("Hund.java"))
    assertEquals(project.dependencies, Set.empty)
  }

  test("a BlueJ project adds the library classes a program calls, as its dependencies, unless it defines that class") {
    val web = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n" +
      "        System.out.println(Web.fetchText(\"https://example.org\"));\n    }\n}", Java, libraries)
    val webProject = blueJ(web)
    val webFiles = webProject.modules.map(module => module.id.path -> module.text).toMap
    assert(webFiles("Web.java").contains("class Web"), webFiles.keySet)
    assertEquals(webProject.dependencies, Set(KnownDependencies.fetchText), "so the README names its class (ProjectCodecSpec)")
    val own = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n        Web.fetchText(\"x\");\n    }\n}\n\n" +
      "class Web {\n    static String fetchText(String url) { return url; }\n}", Java, libraries)
    val ownProject = blueJ(own)
    assert(ownProject.modules.exists(module => module.id.path == "Web.java" && module.text.contains("return url;")), "the student's own class is kept")
    assertEquals((ownProject.modules.size, ownProject.dependencies), (2, Set.empty))
  }

  test("the BlueJ turtle class answers to the spellings the program calls") {
    val turtle = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n        Turtle.forward(100);\n" +
      "        Turtle.right(90);\n        Turtle.fd(5);\n    }\n}", Java, libraries)
    val library = classFiles(turtle)("Turtle.java")
    assert(library.contains("public static void right(double angle) {\n        turnRight(angle);"), library)
    assert(library.contains("public static void fd(double distance) {\n        forward(distance);"), library)
    assert(!library.contains("public static void left("), "only the spellings the program calls")
  }

  test("other languages, unfinished and empty Java programs become BlueJ projects") {
    val sort = ProgrammingState.fromRaw("def sortiere(liste: list[int]):\n    n = len(liste)\n    for i in range(n):\n        for j in range(n - 1 - i):\n" +
      "            if liste[j] > liste[j + 1]:\n                gemerkt = liste[j]\n                liste[j] = liste[j + 1]\n                liste[j + 1] = gemerkt\n\n" +
      "sortiere([3, 1])\n", Python, libraries)
    assert(classFiles(sort).get("Main.java").exists(_.contains("sortiere(List<")), classFiles(sort))
    assert(classFiles(ProgrammingState.fromRaw("public class Main { void broken( }", Java, libraries))("Main.java").contains("void broken("),
      "unfinished code still exports, so the student can finish it in the IDE")
    assert(classFiles(ProgrammingState.fromRaw("", Java, libraries)).contains("Main.java"), "an empty program becomes an empty Main class")
  }
}
