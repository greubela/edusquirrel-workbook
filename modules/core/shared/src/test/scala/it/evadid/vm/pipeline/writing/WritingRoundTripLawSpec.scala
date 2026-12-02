package it.evadid.vm.pipeline.writing

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.pipeline.{ControllerPipelines, PipelineResult}
import it.evadid.vm.pipeline.snapcode.SnapFrontend
import it.evadid.vm.pipeline.patterns.AppliedPattern
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateSnapScalaModel}
import munit.FunSuite

/** The round-trip law of each writer: reading a writer's output up to Normalized gives that output again.
  *
  *  - Writers write the Normalized form: no normalizing pattern rewrites any part a writer writes, alone or as the whole
  *    program (Java's Normalized form keeps `equals` for text; the adjusting step makes it the shared operator). Moving
  *    Java's `main` to global code is how reading classifies `Main`, not a rewrite.
  *  - Writing what was read up to Normalized gives the same Normalized program.
  */
class WritingRoundTripLawSpec extends FunSuite {
  private val JavaWriter = it.evadid.vm.pipeline.javacode.JavaWriter
  private val PythonWriter = it.evadid.vm.pipeline.pythoncode.PythonWriter
  private val SnapWriter = it.evadid.vm.pipeline.snapcode.SnapWriter

  private val programs: Seq[(String, String, ProgrammingLanguage)] = Seq(
    ("shorthand updates and loops",
      """total = 0
        |for i in range(1, 6):
        |    total += i
        |count = 0
        |while 1 < count + 3 < 10:
        |    count += 1
        |print(total + count)
        |""".stripMargin, Python),
    ("objects and text",
      """class Counter {
        |    int value;
        |
        |    Counter(int initial) {
        |        this.value = initial;
        |    }
        |
        |    int next() {
        |        this.value += 1;
        |        return this.value;
        |    }
        |}
        |
        |class Main {
        |    public static void main(String[] args) {
        |        Counter counter = new Counter(3);
        |        int i = 0;
        |        i++;
        |        String name = "Ada";
        |        if (name.equals("Ada")) {
        |            System.out.println(counter.next() + i);
        |        }
        |    }
        |}""".stripMargin, Java),
    ("lists and functions",
      """def square(size: int) -> int:
        |    return size * size
        |
        |values = [1, 2, 3]
        |values.append(square(4))
        |print(values)
        |""".stripMargin, Python))

  private val reclassification = "java-move-main-methods-to-global-code"

  private def rewrites(text: String, kind: SourceKind): Vector[AppliedPattern] = {
    val result = kind match {
      case SourceKind.JavaCompilationUnit => ControllerPipelines.java.normalized(it.evadid.vm.pipeline.javacode.JavaFrontend.single(text))
      case SourceKind.PythonModule => ControllerPipelines.python.normalized(it.evadid.vm.pipeline.pythoncode.PythonFrontend.single(text))
      case other => fail(s"no reading of $other")
    }
    result match {
      case PipelineResult.Succeeded(_, warnings) => AppliedPattern.from(warnings)
        .filterNot(_.patternId == reclassification)
      case failed: PipelineResult.Failed => fail(s"reading failed: $failed\n$text")
    }
  }

  test("reading detects the shorthands the law excludes") {
    assert(rewrites("x = 0\nx += 1\n", SourceKind.PythonModule).nonEmpty)
  }

  for (name, source, language) <- programs; writer <- Seq(JavaWriter, PythonWriter) do
    test(s"$name: ${writer.kind.persistedName} output reads up to Normalized unchanged") {
      val written = writer.write(ProgrammingState.fromRaw(source, language).toBeExpression, English)
      (written.parts.map(part => writer.module(written, Vector(part))) :+ writer.whole(written)).foreach { text =>
        assertEquals(rewrites(text, writer.kind), Vector.empty, text)
      }
      val whole = writer.whole(written)
      val again = writer.whole(writer.write(ProgrammingState.fromRaw(whole, writer.kind.language).toBeExpression, English))
      assertEquals(normalized(again, writer.kind), normalized(whole, writer.kind))
    }

  private def normalized(text: String, kind: SourceKind): it.evadid.vm.pipeline.views.LayoutFreeProgram =
    (if kind == SourceKind.JavaCompilationUnit then ControllerPipelines.java.comparable else ControllerPipelines.python.comparable)(if kind == SourceKind.JavaCompilationUnit then it.evadid.vm.pipeline.javacode.JavaFrontend.single(text) else it.evadid.vm.pipeline.pythoncode.PythonFrontend.single(text))
      .toOption.getOrElse(fail(s"reading failed:\n$text"))

  for (name, source, language) <- programs.filter(_._3 == Python) do
    test(s"$name: Snap output reads up to Normalized unchanged") {
      val xml = SnapWriter.whole(SnapWriter.write(ProgrammingState.fromRaw(source, language).toBeExpression, English))
      val state = ProgrammingStateSnapScalaModel.fromRaw(xml)
      val parsed = SnapFrontend.parse((state.model, state.metaInformation)).toOption.get
      val normalized = SnapFrontend.normalize(parsed).toOption.get
      assertEquals(normalized.project, parsed.project)
    }

}
