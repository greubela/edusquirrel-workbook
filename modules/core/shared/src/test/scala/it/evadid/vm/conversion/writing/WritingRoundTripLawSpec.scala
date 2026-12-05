package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.{Pipelines, ProgrammingStateConverter}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.snapcode.SnapFrontend
import it.evadid.vm.conversion.layer.AppliedPattern
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateSnapStructured}
import munit.FunSuite

/** The round-trip law of each writer: reading a writer's output up to Normalized gives that output again.
  *
  *  - Writers write the Normalized form: no normalizing pattern rewrites any part a writer writes, alone or as the whole
  *    program (Java's Normalized form keeps `equals` for text; the adjusting step makes it the shared operator). A
  *    pattern whose change is not relevant (moving Java's `main` to global code) is no rewrite.
  *
  * That writing what was read gives the same program again is checked for the corpus
  * ([[it.evadid.vm.conversion.roundtrip.CorpusRoundTripSpec]]).
  */
class WritingRoundTripLawSpec extends FunSuite {
  private val JavaWriter = it.evadid.vm.conversion.javacode.JavaWriter
  private val JavaStatementsWriter = it.evadid.vm.conversion.javacode.JavaStatementsWriter
  private val PythonWriter = it.evadid.vm.conversion.pythoncode.PythonWriter
  private val SnapWriter = it.evadid.vm.conversion.snapcode.SnapWriter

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

  private def rewrites(text: String, kind: SourceKind): Vector[AppliedPattern] = {
    val reading = Pipelines.textReading(kind.language).getOrElse(fail(s"no reading of $kind"))
    val result: PipelineResult[?] = reading.normalized(reading.frontend.single(text))
    result match {
      case PipelineResult.Succeeded(_, warnings) => AppliedPattern.from(warnings).filter(_.relevant)
      case failed: PipelineResult.Failed => fail(s"reading failed: $failed\n$text")
    }
  }

  test("reading detects the shorthands the law excludes") {
    assert(rewrites("x = 0\nx += 1\n", SourceKind.PythonModule).nonEmpty)
  }

  for (name, source, language) <- programs; writer <- Seq(JavaWriter, JavaStatementsWriter, PythonWriter) do
    test(s"$name: ${writer.kind.persistedName} output reads up to Normalized unchanged") {
      val written = writer.write(ProgrammingState.fromRaw(source, language).toBeExpression, English)
      (written.parts.map(part => writer.module(written, Vector(part))) :+ writer.whole(written)).foreach { text =>
        assertEquals(rewrites(text, writer.kind), Vector.empty, text)
      }
    }

  for writer <- Seq(JavaWriter, JavaStatementsWriter, PythonWriter) do
    test(s"unused code written apart: ${writer.kind.persistedName} modules read up to Normalized unchanged") {
      val program = ProgrammingState.fromRaw("def helper():\n    print(1)\ndef unused_code():\n    total = 0\n    total += 2\n    helper()\n" +
        "def main():\n    helper()\nmain()\n", Python).toBeExpression
      val written = writer.writeWithUnusedCodeApart(program, English)
      assert(written.unusedCode.nonEmpty)
      written.parts.map(part => writer.module(written, Vector(part))).foreach(text => assertEquals(rewrites(text, writer.kind), Vector.empty, text))
    }

  private val detached = ProgrammingState.fromRaw("count = 0\ndef helper():\n    global count\n    count = count + 1\n" +
    "def unused_code():\n    helper()\n    right(count)\ndef main():\n    forward(1)\n    helper()\nmain()\n", Python, KnownDependencies.libraries)

  /** `.jsh` holds Java's global code as loose code: it reads back as the program `.java` gives, and a program read from
    * Java as that program.
    */
  for (name, program, language) <- programs.map((name, source, language) => (name, ProgrammingState.fromRaw(source, language), language)) :+
      ("unused code", detached, Python) do
    test(s"$name: global code written as .jsh reads back as written as .java") {
      val expression = program.toBeExpression
      val raw = ProgrammingStateConverter.toRaw(expression, ProgrammingProjectFormat.SingleFile(ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source)))
        .toOption.get
      assert(!raw.modules.head.text.contains("class Main"), raw.modules.head.text)
      val read = ProgrammingStateConverter.convert(raw, EvaLanguage, expression.availableDependencies).toOption.get.state.toBeExpression
      assertEquals(read.expression, expression.toJavaState.toBeExpression.expression, raw.modules.head.text)
      if language == Java then assertEquals(read.expression, expression.expression)
    }

  for (name, source, language) <- programs.filter(_._3 == Python) do
    test(s"$name: Snap output reads up to Normalized unchanged") {
      val xml = SnapWriter.whole(SnapWriter.write(ProgrammingState.fromRaw(source, language).toBeExpression, English))
      val state = ProgrammingStateSnapStructured.fromRaw(xml)
      val parsed = SnapFrontend.parse((state.model, state.metaInformation)).toOption.get
      val normalized = SnapFrontend.normalize(parsed).toOption.get
      assertEquals(normalized.project, parsed.project)
    }

}
