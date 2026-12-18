package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Python}
import it.evadid.vm.BeProgram
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.*
import it.evadid.vm.editing.tree.BeFreeScripts
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}
import munit.FunSuite
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.core.datastructures.language.MapTexts.english

/** An archive's unused code ([[ArchiveLayout.unusedCode]]): a module of its own that reads back as the `unused_code`
  * functions.
  */
class UnusedCodeLayoutSpec extends FunSuite {
  private def source(kind: SourceKind) = ModuleFormat(kind, ModuleEncoding.Source)

  private val java = source(SourceKind.JavaCompilationUnit)
  private val python = source(SourceKind.PythonModule)
  private val jsh = source(SourceKind.JavaStatements)

  private def archive(format: ModuleFormat, unused: Option[ModuleFormat]) =
    ProgrammingProjectFormat.Archive(ArchiveLayout(format, Map.empty, format, unused, ModuleSplitting.OneModulePerClass))

  /** Detached scripts where converting Snap places them: after the other definitions, before the start. */
  private val detached: ProgrammingStateBeExpression = ProgrammingState.fromRaw(
    """count = 0
      |def helper():
      |    global count
      |    count = count + 1
      |def unused_code():
      |    helper()
      |    right(count)
      |def unused_code_2():
      |    forward(3)
      |def main():
      |    forward(1)
      |    helper()
      |main()
      |""".stripMargin, Python, KnownDependencies.libraries).toBeExpression

  private def written(format: ProgrammingProjectFormat): PipelineResult[RawProgram] = ProgrammingStateConverter.toRaw(detached, format)

  private def modules(format: ProgrammingProjectFormat): Vector[TextBasedProgramModule] = written(format) match {
    case PipelineResult.Succeeded(raw, _) => raw.modules
    case failed => fail(failed.toString)
  }

  test("an archive writes the unused code as its last module, in the layout's format, and leaves it out of the program") {
    val javaModules = modules(archive(java, Some(java)))
    assertEquals(javaModules.map(_.id.name), Vector("Main.java", "UnusedCode.java"))
    assert(javaModules.last.text.contains("class UnusedCode {\n    public static void unusedCode() {\n        helper();"), javaModules.last.text)
    assert(javaModules.last.text.contains("public static void unusedCode2()"), javaModules.last.text)
    assert(!javaModules.head.text.contains("unusedCode"), javaModules.head.text)
    val pythonModules = modules(archive(python, Some(python)))
    assertEquals(pythonModules.map(_.id.name), Vector("main.py", "unused_code.py"))
    assert(pythonModules.last.text.contains("def unused_code():\n    helper()\n    turtle.right(count)"), pythonModules.last.text)
    assert(!pythonModules.head.text.contains("unused_code"), pythonModules.head.text)
    assertEquals(modules(archive(java, Some(python))).map(_.id.name), Vector("Main.java", "unused_code.py"))
    val jshModules = modules(archive(jsh, Some(jsh)))
    assertEquals(jshModules.map(_.id.name), Vector("main.jsh", "UnusedCode.jsh"))
    assert(jshModules.last.text.startsWith("static void unusedCode() {\n    helper();"), jshModules.last.text)
  }

  test("without an unused code format, an archive leaves the unused code out with a warning") {
    written(archive(python, None)) match {
      case PipelineResult.Succeeded(raw, warnings) =>
        assertEquals(raw.modules.map(_.id.name), Vector("main.py"))
        assert(!raw.modules.exists(_.text.contains("unused_code")))
        assert(warnings.flatMap(_.diagnostics).exists(_.english.contains("detached scripts")), warnings.toString)
      case failed => fail(failed.toString)
    }
  }

  test("a single file keeps the unused code as the functions") {
    assert(ProgrammingStateConverter.toRaw(detached, ProgrammingProjectFormat.SingleFile(java)).toOption.get.modules.head.text
      .contains("static void unusedCode()"))
  }

  for (format, language) <- Seq(python -> "Python", java -> "Java", jsh -> "Java statements") do
    test(s"$language: the unused code module reads back as the unused_code functions, as a single file does") {
      val single = if format == python then detached.toPythonState.toBeExpression else detached.toJavaState.toBeExpression
      val project = archive(format, Some(format))
      val bytes = ProgrammingStateConverter.toBytes(detached, project).toOption.get
      ProgrammingStateConverter.readProject(bytes, project).map { read =>
        val program = ProgrammingStateConverter.convert(read.toOption.get, EvaLanguage, Set.empty).map(_.state.toBeExpression) match {
          case PipelineResult.Succeeded(value, _) => value
          case failed => fail(failed.toString)
        }
        assertEquals(program.expression, single.expression)
        assertEquals(BeFreeScripts.of(BeProgram(program.expression)).size, 2)
      }
    }

  test("Python writes back what it read: the archive's program is the original one") {
    assertEquals(detached.toPythonState.toBeExpression.expression, detached.expression)
  }

  test("modules named for unused code hold it") {
    assert(Seq("UnusedCode.java", "unused_code.py", "src/unused_code_2.py", "UnusedCode2.java").forall(ModuleIdPathBased(_).holdsUnusedCode))
    assert(!Seq("Main.java", "main.py", "unused.py", "UnusedCodes.java").exists(ModuleIdPathBased(_).holdsUnusedCode))
  }
}
