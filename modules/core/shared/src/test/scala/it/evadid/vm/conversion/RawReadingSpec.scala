package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Java}
import it.evadid.vm.conversion.project.*
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression}
import munit.FunSuite

/** Reading Layer 0 to the shared tree through the public API (raw text converted to Eva's tree,
  * [[ProgrammingStateConverter.convert]]): each language's modules by its frontend, merged at the language-independent
  * layer, then bound (each language's part by its builder).
  */
class RawReadingSpec extends FunSuite {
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

  private def source(kind: SourceKind) = ModuleFormat(kind, ModuleEncoding.Source)
  private def single(kind: SourceKind) = ProgrammingProjectFormat.SingleFile(source(kind))
  private def perClass(kind: SourceKind) =
    ProgrammingProjectFormat.Archive(ArchiveLayout(source(kind), Map.empty, source(kind), None, ModuleSplitting.OneModulePerClass))

  private def output[A](result: PipelineResult[A]): A = result match {
    case PipelineResult.Succeeded(value, _) => value
    case failed: PipelineResult.Failed => fail(s"${failed.step.id.value}: ${failed.error.message.getInLanguage(English)}")
  }

  /** `raw` converted to the shared tree. */
  private def tree(raw: RawProgram): PipelineResult[ProgrammingStateBeExpression] =
    ProgrammingStateConverter.convert(raw, it.evadid.core.datastructures.language.AppLanguage.EvaLanguage, Set.empty).map(_.state match {
      case program: ProgrammingStateBeExpression => program
      case other => fail(s"not a tree: $other")
    })

  private def written(format: ProgrammingProjectFormat, of: ProgrammingStateBeExpression = program): RawProgram =
    output(ProgrammingStateConverter.toRaw(of, format))

  /** `raw` read and written again as one file of `kind`, as a layout-free program. */
  private def readAgain(raw: RawProgram, kind: SourceKind) =
    output(Pipelines.rawComparable(written(single(kind), output(tree(raw)))))

  for kind <- Seq(SourceKind.JavaCompilationUnit, SourceKind.PythonModule) do
    test(s"a ${kind.persistedName} archive with a module per class reads as the program it was written from") {
      val archive = written(perClass(kind))
      assert(archive.modules.size > 1, archive.modules.map(_.id.name))
      assertEquals(readAgain(archive, kind), output(Pipelines.rawComparable(written(single(kind)))))
    }

  test("a Snap project module reads as its state does") {
    val script = ProgrammingState.fromRaw("total = 0\nfor i in range(3):\n    total = total + i\nprint(total)\n", it.evadid.core.datastructures.language.AppLanguage.Python)
      .toBeExpression
    val project = written(single(SourceKind.SnapProject), script)
    val state = it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapStructured.fromRaw(project.modules.head.text).toBeExpression
    assertEquals(readAgain(project, SourceKind.PythonModule), output(Pipelines.rawComparable(written(single(SourceKind.PythonModule), state))))
  }

  test("reading is kept per program") {
    val raw = written(single(SourceKind.PythonModule))
    val first = output(tree(raw))
    assert(output(tree(raw)) eq first)
  }

  test("modules of several languages are bound part by part in one context") {
    val helper = TextBasedProgramModule(ModuleIdPathBased("helper.py"), source(SourceKind.PythonModule), "def twice(x: int) -> int:\n    return 2 * x\n")
    val start = TextBasedProgramModule(ModuleIdPathBased("main.jsh"), source(SourceKind.JavaStatements), "System.out.println(twice(3));\n")
    val mixed = RawProgram(Vector(helper, start))
    val program = output(tree(mixed))
    assertEquals(program.programExecution.stdout.trim, "6")
    val python = written(single(SourceKind.PythonModule), program).modules.head.text
    assert(python.contains("def twice(x: int) -> int:") && python.contains("print(twice(3))"), python)
    assertEquals(tree(mixed).stepDiagnostics.filterNot(_.step.id.value == "convertible-raw-text").flatMap(_.diagnostics)
      .filter(_.kind == it.evadid.vm.conversion.layer.PipelineDiagnosticKind.Message), Vector.empty)
    assert(tree(mixed).stepDiagnostics.exists(_.step.id.value == "convertible-raw-text"), "converting reports that a .jsh is read to the tree")
  }

  test("loose Java statements (.jsh) read as global code") {
    val statements = RawProgram(Vector(TextBasedProgramModule(ModuleIdPathBased("main.jsh"), source(SourceKind.JavaStatements), "int x = 1;\nSystem.out.println(x + 1);\n")))
    val python = written(single(SourceKind.PythonModule), output(tree(statements))).modules.head.text
    assert(python.contains("print(x + 1)"), python)
  }

  test("a .jsh module's static fields and methods are module code, its other statements the body of main") {
    val script = RawProgram(Vector(TextBasedProgramModule(ModuleIdPathBased("main.jsh"), source(SourceKind.JavaStatements),
      """import java.util.List;
        |static int count = 0;
        |// Counts its calls.
        |int twice(int x) {
        |    count = count + 1;
        |    return 2 * x;
        |}
        |int y = twice(3);
        |System.out.println(y + count);
        |""".stripMargin)))
    val program = output(tree(script))
    assertEquals(program.programExecution.stdout, "7\n")
    assertEquals(written(single(SourceKind.PythonModule), program).modules.head.text.trim,
      """count: int = 0
        |# Counts its calls.
        |def twice(x: int) -> int:
        |    global count
        |    count = count + 1
        |    return 2 * x
        |def main():
        |    y: int = twice(3)
        |    print(y + count)
        |main()""".stripMargin)
  }

  test("visibilities Python's text cannot show are lost with a warning: the written text is all that is read back") {
    val visible = ProgrammingState.fromRaw(
      """class Box {
        |    int size = 3;
        |}
        |
        |class Main {
        |    public static void main(String[] args) {
        |        System.out.println(new Box().size);
        |    }
        |}""".stripMargin, Java).toBeExpression
    val writing = ProgrammingStateConverter.toRaw(visible, ProgrammingProjectFormat.SingleFile(ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Annotated)))
    assert(writing.appliedPatterns.exists(_.patternId.value == "python-package-members-public"), writing.toString)
    def visibilities(program: ProgrammingStateBeExpression) = it.evadid.vm.code.defining.BeVisibility.ofMembers(program.expression)
    val size = it.evadid.vm.code.defining.BeVisibility.memberKey(it.evadid.vm.naming.BeEntityName.fromCodeString("Box"),
      it.evadid.vm.naming.BeEntityName.fromCodeString("size"))
    assertEquals(visibilities(visible)(size), it.evadid.vm.code.defining.BeVisibility.Package)
    assertEquals(visibilities(output(tree(output(writing))))(size), it.evadid.vm.code.defining.BeVisibility.Public)
  }
}
