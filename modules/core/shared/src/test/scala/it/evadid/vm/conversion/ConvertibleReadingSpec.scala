package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.{BeDependency, LibraryFile}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.*
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.core.datastructures.language.MapTexts.english

/** Converting what is no programming state yet ([[ProgrammingStateConverter.convert]]): raw text, a deployed GdP answer
  * and an editor's state, with what converting reports and the dependencies it yields; one module of a program in
  * another language ([[ProgrammingStateConverter.convertModule]]); all modules merged into one
  * ([[ProgrammingStateConverter.mergeModules]]); pseudo states and dependencies as persisted.
  */
class ConvertibleReadingSpec extends FunSuite {
  private val turtle = Set(KnownDependencies.turtle)
  private val javaMain = "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}\n"

  private def module(path: String, kind: SourceKind, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(kind, ModuleEncoding.Source), text)

  test("raw text converts as converter 1 reads it, to the language asked for") {
    val raw = module("main.py", SourceKind.PythonModule, "from turtle import *\n\nforward(10)\n")
    val python = ProgrammingStateConverter.convert(raw, Python, turtle).orThrow
    assertEquals(python.state, ProgrammingState.fromRaw("from turtle import *\n\nforward(10)\n", Python, turtle))
    assertEquals(python.added, Set.empty[BeDependency])
    val java = ProgrammingStateConverter.convert(raw, Java, turtle).orThrow.state
    assertEquals(java.associatedLanguage, Java)
    assertEquals(drawing(java), drawing(python.state))
  }

  test("the dependencies a conversion yields: libraries called without depending on them") {
    val converted = ProgrammingStateConverter.convert(module("main.py", SourceKind.PythonModule, "from turtle import *\nforward(10)\n"), Python, Set.empty).orThrow
    assertEquals(converted.missing, turtle, "the program calls Turtle without depending on it")
  }

  test("several Java and Python modules stay text, each read by converter 1; a library's verbatim class is that library") {
    val helper = module("helper.py", SourceKind.PythonModule, "\n\ndef twice(x):\n    return 2 * x\n")
    val start = module("Main.java", SourceKind.JavaCompilationUnit, javaMain)
    val library = module("Turtle.java", SourceKind.JavaCompilationUnit, KnownDependencies.turtle.delivered(Java).head.text)
    val blank = module("Empty.java", SourceKind.JavaCompilationUnit, "  \n")
    val converted = ProgrammingStateConverter.convert(project.RawProgram.of(start, Vector(helper, library, blank)), Java, Set.empty).orThrow
    val state = converted.state.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(state.modules.map(_.id.name), Vector("Main.java", "helper.py"), "the library's module and the blank one are left out")
    assertEquals(state.modules.map(_.text), Vector(javaMain.trim, "def twice(x):\n    return 2 * x"))
    assertEquals((state.availableDependencies, converted.added), (turtle, turtle))
  }

  test("several modules of one language stay a text-based state of those modules, their texts as written") {
    val start = module("Main.java", SourceKind.JavaCompilationUnit,
      "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(Helper.twice(5));\n    }\n}\n")
    val helper = module("Helper.java", SourceKind.JavaCompilationUnit, "// Doubles.\nclass Helper {\n    static int twice(int x) { return 2 * x; }\n}\n")
    val converted = ProgrammingStateConverter.convert(project.RawProgram.of(start, Vector(helper)), Java, turtle)
    assert(!converted.stepDiagnostics.exists(_.step.id.value == "convertible-raw-text"), converted.stepDiagnostics.toString)
    val state = converted.orThrow.state.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(state.modules.map(module => module.id.name -> module.text), Vector("Main.java" -> start.text.trim, "Helper.java" -> helper.text.trim))
    assertEquals(drawing(state).size, 1)
    val python = ProgrammingStateConverter.convert(project.RawProgram.of(module("box.py", SourceKind.PythonModule, "class Box:\n    side = 2\n"),
      Vector(module("main.py", SourceKind.PythonModule, "print(Box.side)\n"))), Python, Set.empty).orThrow.state.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(python.modules.map(_.id.name), Vector("box.py", "main.py"))
    assertEquals(python.toBeExpression.startupRun.stdout, "2\n")
  }

  test("Java statements (.jsh) stay text, as written; an Eva module is its state") {
    val loose = module("main.jsh", SourceKind.JavaStatements, "int x = 2;\nSystem.out.println(x * 3);\n")
    val read = ProgrammingStateConverter.convert(loose, Java, Set.empty)
    assert(!read.stepDiagnostics.exists(_.step.id.value == "convertible-raw-text"), read.stepDiagnostics.toString)
    val java = read.orThrow.state.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(java.modules, Vector(loose), "no class wraps the statements")
    assertEquals(java.toBeExpression.startupRun.stdout, "6\n")
    val beside = ProgrammingStateConverter.convert(project.RawProgram.of(module("Helper.java", SourceKind.JavaCompilationUnit,
      "class Helper {\n    static int twice(int x) { return 2 * x; }\n}\n"), Vector(module("main.jsh", SourceKind.JavaStatements,
      "System.out.println(Helper.twice(4));\n"))), Java, Set.empty).orThrow.state.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(beside.modules.map(_.id.name), Vector("Helper.java", "main.jsh"))
    assertEquals(beside.toBeExpression.startupRun.stdout, "8\n")
    val program = ProgrammingState.fromRaw("print(1)\n", Python).toBeExpression
    val eva = module("main.evacode", SourceKind.EvaExpression, ProgrammingState.serializer.serialize(program))
    assertEquals(ProgrammingStateConverter.convert(eva, AppLanguage.EvaLanguage, turtle).orThrow.state,
      program.updateDependencies(_ ++ turtle), "its own libraries and those it is given")
    assert(ProgrammingStateConverter.convert(project.RawProgram.of(eva, Vector(loose)), Java, Set.empty).failure.nonEmpty, "an Eva module is read alone")
    assertEquals(project.RawProgram.fromModules(Vector.empty), None, "no modules, no program")
  }

  test("a deployed GdP answer converts to its text read again, with a notice, only when asked") {
    val answer = GdpDeployedProgram.DeployedAnswer(javaMain, Java, turtle, "sha256:deployed")
    val pseudo = PseudoProgrammingState.of(answer)
    assertEquals(pseudo.hash, "sha256:deployed")
    assertEquals(pseudo.associatedLanguage, Java)
    val converted = pseudo.converted
    assertEquals(converted.orThrow.state, ProgrammingState.fromRaw(javaMain, Java, turtle))
    assert(converted.notices.exists(_.message.getInLanguage(AppLanguage.English).contains("earlier version")), converted.notices.toString)
    // Reading it (graders, runs) reads the conversion without writing it.
    assertEquals(ProgrammingState.readable(pseudo), converted.orThrow.state)
    assertEquals(ProgrammingState.settled(pseudo), pseudo)
    // Persisted in the current format, under its hash.
    val written = upickle.default.write[ProgrammingState](pseudo)
    assert(written.startsWith("{\"$type\":\"Pseudo\"") && written.contains("\"GdpDeployedAnswer\"") && !written.contains("usesDependencies"), written)
    assertEquals(upickle.default.read[ProgrammingState](written), pseudo)
    assertEquals(InteractionFormat.programReference(pseudo).map(_.fingerprint), Some("sha256:deployed"))
  }

  test("a deployed answer's turtle calls without an import, in any notation and by withdrawn names, still draw") {
    def read(text: String, language: ProgrammingLanguage) =
      ProgrammingState.readable(PseudoProgrammingState.of(GdpDeployedProgram.DeployedAnswer(text, language, turtle, "sha256:deployed")))

    val python = read("def right(x):\n    print(x)\n\nfor i in range(2):\n    forward(10); turn(90)\nright(1)\nfd(5)", Python)
    assert(python.toString.startsWith("import turtle\n"), python)
    val java = read("public class Main {\n    static void right(int x) { System.out.println(x); }\n    public static void main(String[] args) {\n" +
      "        for (int i = 0; i < 2; i++) { forward(10); Turtle.turn(90); }\n        right(1);\n        Turtle.fd(5);\n    }\n}", Java)
    Seq(python, java).foreach(state => assertEquals(ProgramFixtures.drawing(state).map(_.toString),
      ProgramFixtures.drawing(ProgramFixtures.python("from turtle import *\nfor i in range(2):\n    forward(10.0); right(90.0)\nforward(5.0)\n")).map(_.toString)))
    // A word that ends the line before a call does not declare it.
    val afterWords = read("import math\nweite = 10\nx = weite\nforward(x)\nstift = True\nright(90)", Python)
    assertEquals(ProgramFixtures.drawing(afterWords).map(_.toString),
      ProgramFixtures.drawing(ProgramFixtures.python("from turtle import *\nforward(10.0); right(90.0)\n")).map(_.toString))
    // An answer that imports the turtle keeps its text, also an unfinished one.
    Seq("from turtle import *\nfd(1)\n", "import turtle\nturtle.fd(1\n", "print(1)\n").foreach(text => assertEquals(read(text, Python).toString.trim, text.trim))
  }

  test("an editor's state converts by committing its drafts; drafts that do not read are dropped with a loss") {
    val committed = ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle)
    val clean = CodeComponentEditorState.of(committed).withText(javaMain.replace("10", "20"))
    val converted = PseudoProgrammingState.of(clean).converted.orThrow
    assertEquals(converted.state, ProgrammingState.fromRaw(javaMain.replace("10", "20"), Java, turtle))
    val broken = CodeComponentEditorState.of(committed).withText(javaMain.replace("Turtle.forward(10);", "Turtle.forward(10"))
    val result = PseudoProgrammingState.of(broken).converted
    assertEquals(result.orThrow.state.associatedLanguage, Java)
    assert(result.diagnostics.exists(_.kind == DiagnosticKind.Loss) || result.orThrow.state != committed, result.diagnostics.toString)
    // A pseudo editor state settles to its conversion as the latest answer is committed.
    assertEquals(ProgrammingState.settled(PseudoProgrammingState.of(clean)), converted.state)
  }

  test("an editor's state persists inside a pseudo state, identified by the key of its JSON, and is restored on opening") {
    val committed = ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle)
    val editor = CodeComponentEditorState(committed, committed.modules.head.id, StructurePath.program, Map(StructurePath.program -> "class Main {"))
    val pseudo = PseudoProgrammingState.of(editor)
    val written = upickle.default.write[ProgrammingState](pseudo)
    assert(written.contains("\"CodeComponentEditorState\""), written)
    assertEquals(upickle.default.read[ProgrammingState](written), pseudo)
    assertEquals(PseudoProgrammingState.of(editor.copy()).hash, pseudo.hash)
    assertEquals(CodeComponentEditorState.opened(pseudo, committed), editor)
    assertEquals(CodeComponentEditorState.opened(pseudo, ProgrammingStateTextBased.fromRaw(javaMain.replace("10", "30"), Java, committed.availableDependencies)).uncommittedChanges, Map.empty)
    // Raw text is no persisted pseudo state: it becomes a state first.
    intercept[IllegalArgumentException](upickle.default.write[ProgrammingState](PseudoProgrammingState(committed.raw, "x")))
  }

  test("a dependency persists by its registry name, a custom one in full; an unknown name fails") {
    assertEquals(upickle.default.write[BeDependency](KnownDependencies.turtle), "\"Turtle\"")
    val custom = BeDependency(BeEntityName.fromCodeString("Helper"), Map(Python -> Seq(LibraryFile("helper", "def helper():\n    pass\n", LibraryFile.Origin.Delivered))))
    val written = upickle.default.write[BeDependency](custom)
    assert(written.startsWith("{"), written)
    assertEquals(upickle.default.read[BeDependency](written), custom)
    assertEquals(upickle.default.read[Set[BeDependency]](upickle.default.write[Set[BeDependency]](turtle + custom)), turtle + custom)
    intercept[Exception](upickle.default.read[BeDependency]("\"NoSuchLibrary\""))
  }

  test("one module of a program in several languages converts alone; the others stay") {
    val mixed = ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, javaMain),
      module("helper.py", SourceKind.PythonModule, "from turtle import *\ndef helper():\n    forward(5)\n")), turtle)
    assertEquals(mixed.associatedLanguages, Set[AppLanguage.ProgrammingLanguage](Java, Python))
    assertEquals(mixed.modulesIn(Java).map(_.modules.map(_.id.name)), Some(Vector("main.java")))
    assertEquals(mixed.modulesNotIn(Java).map(_.id.name), Vector("helper.py"))
    val converted = ProgrammingStateConverter.convertModule(mixed, ModuleIdPathBased("helper.py"), Java).orThrow.state match {
      case state: ProgrammingStateTextBased => state
      case other => fail(s"expected a text-based state, converted $other")
    }
    assertEquals(converted.modules.map(_.id.name), Vector("main.java", "helper.java"))
    assertEquals(converted.associatedLanguages, Set[AppLanguage.ProgrammingLanguage](Java))
    assertEquals(converted.modules.head, mixed.modules.head)
    assert(converted.modules(1).text.contains("helper"), converted.modules(1).text)
    // An editor of Java writes its modules back where they were; the Python module stays.
    val edited = ProgrammingStateTextBased.fromRaw(javaMain.replace("10", "40"), Java, mixed.availableDependencies)
    assertEquals(mixed.withModulesIn(Java, edited).modules.map(_.id.name), Vector("main.java", "helper.py"))
    assert(ProgrammingStateConverter.convertModule(mixed, ModuleIdPathBased("none.py"), Java).toOption.isEmpty)
  }

  private val callingMain = "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n        helper();\n    }\n}\n"

  private def merged(state: ProgrammingStateTextBased, language: ProgrammingLanguage) = ProgrammingStateConverter.mergeModules(state, language)

  private def textBased(state: ProgrammingState) = state match {
    case value: ProgrammingStateTextBased => value
    case other => fail(s"expected a text-based state, merged $other")
  }

  test("modules merge into one module of a language, modules of definitions first; the merged program runs as before") {
    val mixed = ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, callingMain),
      module("helper.py", SourceKind.PythonModule, "from turtle import *\ndef helper():\n    forward(5)\n")), turtle)
    val result = merged(mixed, Java)
    val java = textBased(result.orThrow.state)
    assertEquals(java.modules.map(_.id.name), Vector("main.java"), "the path of the language's module")
    assertEquals(java.availableDependencies, turtle)
    assert(java.moduleTexts.head.indexOf("void helper()") < java.moduleTexts.head.indexOf("main(String[]"), java.moduleTexts.head)
    assert(java.moduleTexts.head.contains("Turtle.forward(5);") && java.moduleTexts.head.contains("Turtle.forward(10);"), java.moduleTexts.head)
    assertEquals(drawing(java), drawing(mixed))
    assertEquals(result.notices.map(_.english), Vector("helper.py is merged into main.java by the Java writer."))
    val python = merged(mixed, Python)
    assertEquals(textBased(python.orThrow.state).modules.map(_.id.name), Vector("helper.py"))
    assert(python.notices.exists(_.english == "main.java is merged into helper.py by the Python writer."), python.notices.map(_.english).toString)
    assertEquals(drawing(python.orThrow.state), drawing(mixed))
    // Into a language without a module: the first module's path with the target's extension.
    val written = merged(ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, javaMain)), turtle), Python)
    assertEquals(textBased(written.orThrow.state).modules.map(_.id.name), Vector("main.py"))
    assert(written.notices.exists(_.english == "main.java is written as main.py by the Python writer."), written.notices.map(_.english).toString)
    // A Java class merges into a Python module before its code.
    val classes = ProgrammingStateTextBased(Vector(module("main.py", SourceKind.PythonModule, "from turtle import *\ndef main():\n    forward(10)\n    Helper.twice(3)\n\nmain()\n"),
      module("helper.java", SourceKind.JavaCompilationUnit, "class Helper {\n    static int twice(int x) {\n        return 2 * x;\n    }\n}\n")), turtle)
    val intoPython = textBased(merged(classes, Python).orThrow.state)
    assertEquals(intoPython.modules.map(_.id.name), Vector("main.py"))
    assert(intoPython.moduleTexts.head.indexOf("class Helper") < intoPython.moduleTexts.head.indexOf("def main"), intoPython.moduleTexts.head)
    // One module of the language stays as it is.
    val single = ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle)
    assertEquals(merged(single, Java).orThrow.state, single)
  }

  test("modules with statements of their own merge in the program's order") {
    val mixed = ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, javaMain),
      module("more.py", SourceKind.PythonModule, "from turtle import *\nforward(5)\n")), turtle)
    val java = textBased(merged(mixed, Java).orThrow.state)
    assertEquals(java.modules.map(_.id.name), Vector("main.java"))
    assertEquals(drawing(java), drawing(mixed))
    assert(java.moduleTexts.head.indexOf("forward(10)") < java.moduleTexts.head.indexOf("forward(5)"), java.moduleTexts.head)
  }

  test("a class or function several modules define refuses the merge, naming them and their modules") {
    val functions = ProgrammingStateTextBased(Vector(module("main.py", SourceKind.PythonModule, "from turtle import *\ndef helper():\n    forward(10)\n\nhelper()\n"),
      module("helper.java", SourceKind.JavaCompilationUnit, "class Main {\n    static void helper() {\n        Turtle.forward(5);\n    }\n\n" +
        "    public static void main(String[] args) {\n    }\n}\n")), turtle)
    assertEquals(merged(functions, Python).failure.map(_.english),
      Some[String]("Several modules define helper() (main.py, helper.java); rename them before merging the modules."))
    val classes = ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, javaMain +
      "\nclass Shape {\n    int size() {\n        return 1;\n    }\n}\n"),
      module("shape.py", SourceKind.PythonModule, "class Shape:\n    def area(self) -> int:\n        return 2\n")), turtle)
    assert(merged(classes, Java).failure.exists(_.english.contains("define Shape (main.java, shape.py)")), merged(classes, Java).diagnostics.map(_.english).toString)
    // Functions of different numbers of parameters are overloads, no clash.
    val overloads = ProgrammingStateTextBased(Vector(module("main.py", SourceKind.PythonModule, "from turtle import *\ndef helper():\n    forward(10)\n\nhelper()\n"),
      module("helper.java", SourceKind.JavaCompilationUnit, "class Main {\n    static void helper(int x) {\n        Turtle.forward(x);\n    }\n\n" +
        "    public static void main(String[] args) {\n    }\n}\n")), turtle)
    assert(!merged(overloads, Python).failure.exists(_.english.contains("Several modules define")))
    assert(merged(functions, AppLanguage.SnapLanguage).toOption.isEmpty, "only Java and Python have modules")
  }
}
