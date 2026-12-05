package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.conversion.layer.{PipelineDiagnosticKind, StructurePath}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleId, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Converting what is no programming state yet ([[ProgrammingStateConverter.convert]]): raw text, a deployed GdP answer
  * and an editor's state, with what converting reports and the dependencies it yields; one module of a program in
  * another language ([[ProgrammingStateConverter.convertModule]]); pseudo states and dependencies as persisted.
  */
class ConvertibleReadingSpec extends FunSuite {
  private val turtle = Set(KnownDependencies.turtle)
  private val javaMain = "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}\n"
  private def module(path: String, kind: SourceKind, text: String) =
    TextBasedProgramModule(ModuleId(path), ModuleFormat(kind, ModuleEncoding.Source), text)

  test("raw text converts as converter 1 reads it, to the language asked for") {
    val raw = module("main.py", SourceKind.PythonModule, "forward(10)\n")
    val python = ProgrammingStateConverter.convert(raw, Python, turtle).orThrow
    assertEquals(python.state, ProgrammingState.fromRaw("forward(10)\n", Python, turtle))
    assertEquals(python.added, Set.empty[BeDependency])
    val java = ProgrammingStateConverter.convert(raw, Java, turtle).orThrow.state
    assertEquals(java.associatedLanguage, Java)
    assertEquals(java.toBeExpression.turtleCommandExecutionInfo.completedCommands, python.state.toBeExpression.turtleCommandExecutionInfo.completedCommands)
  }

  test("the dependencies a conversion yields: libraries called without depending on them") {
    val converted = ProgrammingStateConverter.convert(module("main.py", SourceKind.PythonModule, "forward(10)\n"), Python, Set.empty).orThrow
    assertEquals(converted.missing, turtle, "the program calls Turtle without depending on it")
  }

  test("several Java and Python modules stay text, each read by converter 1; a library's verbatim class is that library") {
    val helper = module("helper.py", SourceKind.PythonModule, "\n\ndef twice(x):\n    return 2 * x\n")
    val start = module("Main.java", SourceKind.JavaCompilationUnit, javaMain)
    val library = module("Turtle.java", SourceKind.JavaCompilationUnit, KnownDependencies.turtle.definition(Java).get)
    val blank = module("Empty.java", SourceKind.JavaCompilationUnit, "  \n")
    val converted = ProgrammingStateConverter.convert(project.RawProgram(Vector(start, helper, library, blank)), Java, Set.empty).orThrow
    val state = converted.state.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(state.modules.map(_.id.path), Vector("Main.java", "helper.py"), "the library's module and the blank one are left out")
    assertEquals(state.modules.map(_.text), Vector(javaMain.trim, "def twice(x):\n    return 2 * x"))
    assertEquals((state.availableDependencies, converted.added), (turtle, turtle))
  }

  test("Java statements and Snap beside other modules are read to the shared tree, with a notice; an Eva module is its state") {
    val loose = module("main.jsh", SourceKind.JavaStatements, "int x = 2;\nSystem.out.println(x * 3);\n")
    val tree = ProgrammingStateConverter.convert(loose, Java, Set.empty)
    assert(tree.stepDiagnostics.exists(_.step.id.value == "convertible-raw-text"), tree.stepDiagnostics.toString)
    val java = tree.orThrow.state.asInstanceOf[ProgrammingStateTextBased]
    assert(java.text.contains("class Main"), java.text)
    assertEquals(java.toBeExpression.programExecution.stdout, "6\n")
    val program = ProgrammingState.fromRaw("print(1)\n", Python).toBeExpression
    val eva = module("main.evacode", SourceKind.EvaExpression, ProgrammingState.serializer.serialize(program))
    assertEquals(ProgrammingStateConverter.convert(eva, it.evadid.core.datastructures.language.AppLanguage.EvaLanguage, turtle).orThrow.state,
      program.updateDependencies(_ ++ turtle), "its own libraries and those it is given")
    assert(ProgrammingStateConverter.convert(project.RawProgram(Vector(eva, loose)), Java, Set.empty).failure.nonEmpty, "an Eva module is read alone")
    assert(ProgrammingStateConverter.convert(project.RawProgram(Vector.empty), Java, Set.empty).failure.nonEmpty, "no modules, no program")
  }

  test("a deployed GdP answer converts to its text read again, with a notice, only when asked") {
    val answer = GdpDeployedData.DeployedAnswer(ConvertibleToProgrammingState.LegacySource.Text(javaMain, Java), turtle, "sha256:deployed")
    val pseudo = PseudoProgrammingState.of(answer)
    assertEquals(pseudo.hash, "sha256:deployed")
    assertEquals(pseudo.associatedLanguage, Java)
    val converted = pseudo.converted
    assertEquals(converted.orThrow.state, ProgrammingState.fromRaw(javaMain, Java, turtle))
    assert(converted.notices.exists(_.message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.English).contains("earlier version")), converted.notices.toString)
    // Reading it (graders, runs) reads the conversion without writing it.
    assertEquals(ProgrammingState.readable(pseudo), converted.orThrow.state)
    assertEquals(ProgrammingState.settled(pseudo), pseudo)
    // Persisted in the current format, under its hash.
    val written = upickle.default.write[ProgrammingState](pseudo)
    assert(written.startsWith("{\"$type\":\"Pseudo\"") && written.contains("\"GdpDeployedAnswer\"") && !written.contains("usesDependencies"), written)
    assertEquals(upickle.default.read[ProgrammingState](written), pseudo)
    assertEquals(ProgrammingState.reference(pseudo).map(_.fingerprint), Some("sha256:deployed"))
  }

  test("an editor's state converts by committing its drafts; drafts that do not read are dropped with a loss") {
    val committed = ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle)
    val clean = CodeComponentEditorState.of(committed).withText(javaMain.replace("10", "20"))
    val converted = PseudoProgrammingState.of(clean).converted.orThrow
    assertEquals(converted.state, ProgrammingState.fromRaw(javaMain.replace("10", "20"), Java, turtle))
    val broken = CodeComponentEditorState.of(committed).withText(javaMain.replace("Turtle.forward(10);", "Turtle.forward(10"))
    val result = PseudoProgrammingState.of(broken).converted
    assertEquals(result.orThrow.state.associatedLanguage, Java)
    assert(result.diagnostics.exists(_.kind == PipelineDiagnosticKind.Loss) || result.orThrow.state != committed, result.diagnostics.toString)
    // A pseudo editor state settles to its conversion as the latest answer is committed.
    assertEquals(ProgrammingState.settled(PseudoProgrammingState.of(clean)), converted.state)
  }

  test("an editor's state persists inside a pseudo state, identified by the key of its JSON, and is restored on opening") {
    val committed = ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle)
    val editor = CodeComponentEditorState(committed, StructurePath.program, Map(StructurePath.program -> "class Main {"))
    val pseudo = PseudoProgrammingState.of(editor)
    val written = upickle.default.write[ProgrammingState](pseudo)
    assert(written.contains("\"CodeComponentEditorState\""), written)
    assertEquals(upickle.default.read[ProgrammingState](written), pseudo)
    assertEquals(PseudoProgrammingState.of(editor.copy()).hash, pseudo.hash)
    assertEquals(CodeComponentEditorState.opened(pseudo, committed), editor)
    assertEquals(CodeComponentEditorState.opened(pseudo, committed.withText(javaMain.replace("10", "30"))).uncommittedChanges, Map.empty)
    // Raw text is no persisted pseudo state: it becomes a state first.
    intercept[IllegalArgumentException](upickle.default.write[ProgrammingState](PseudoProgrammingState(committed.raw, "x")))
  }

  test("a dependency persists by its registry name, a custom one in full; an unknown name fails") {
    assertEquals(upickle.default.write[BeDependency](KnownDependencies.turtle), "\"Turtle\"")
    val custom = BeDependency(BeEntityName.fromCodeString("Helper"), Map(Python -> "def helper():\n    pass\n"))
    val written = upickle.default.write[BeDependency](custom)
    assert(written.startsWith("{"), written)
    assertEquals(upickle.default.read[BeDependency](written), custom)
    assertEquals(upickle.default.read[Set[BeDependency]](upickle.default.write[Set[BeDependency]](turtle + custom)), turtle + custom)
    intercept[Exception](upickle.default.read[BeDependency]("\"NoSuchLibrary\""))
  }

  test("one module of a program in several languages converts alone; the others stay") {
    val mixed = ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, javaMain),
      module("helper.py", SourceKind.PythonModule, "def helper():\n    forward(5)\n")), turtle)
    assertEquals(mixed.associatedLanguages, Set[it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage](Java, Python))
    assertEquals(mixed.modulesIn(Java).map(_.modules.map(_.id.path)), Some(Vector("main.java")))
    assertEquals(mixed.modulesNotIn(Java).map(_.id.path), Vector("helper.py"))
    val converted = ProgrammingStateConverter.convertModule(mixed, ModuleId("helper.py"), Java).orThrow.state match {
      case state: ProgrammingStateTextBased => state
      case other => fail(s"expected a text-based state, converted $other")
    }
    assertEquals(converted.modules.map(_.id.path), Vector("main.java", "helper.java"))
    assertEquals(converted.associatedLanguages, Set[it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage](Java))
    assertEquals(converted.modules.head, mixed.modules.head)
    assert(converted.modules(1).text.contains("helper"), converted.modules(1).text)
    // An editor of Java writes its modules back where they were; the Python module stays.
    val edited = mixed.modulesIn(Java).get.withText(javaMain.replace("10", "40"))
    assertEquals(mixed.withModulesIn(Java, edited).modules.map(_.id.path), Vector("main.java", "helper.py"))
    assert(ProgrammingStateConverter.convertModule(mixed, ModuleId("none.py"), Java).toOption.isEmpty)
  }
}
