package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.project.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression}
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

  private def raw(format: ProgrammingProjectFormat, of: ProgrammingStateBeExpression = program): RawProgram =
    ProgrammingStateConverter.toRaw(of, format) match {
      case PipelineResult.Succeeded(output, _) => output
      case failed: PipelineResult.Failed => fail(failed.error.message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.English))
    }

  private def failure(format: ProgrammingProjectFormat, of: ProgrammingStateBeExpression = program): String = ProgrammingStateConverter.toRaw(of, format) match {
    case failed: PipelineResult.Failed => failed.error.message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.English)
    case PipelineResult.Succeeded(output, _) => fail(s"expected a failure, got $output")
  }

  test("a single file holds the whole program as its state prints it") {
    val written = raw(ProgrammingProjectFormat.SingleFile(java))
    assertEquals(written.modules.map(_.id.path), Vector("main.java"))
    assertEquals(written.modules.head.text, program.toJavaStructured.toString)
    assertEquals(raw(ProgrammingProjectFormat.SingleFile(python)).modules.head.text, program.toPythonStructured.toString)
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

  test("Java loose code is not written yet") {
    assert(failure(ProgrammingProjectFormat.Archive(ArchiveLayout.default)).contains(".jsh"))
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
}
