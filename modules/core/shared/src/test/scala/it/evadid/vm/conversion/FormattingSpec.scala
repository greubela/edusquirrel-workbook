package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.layer.{PipelineResult, StructurePath}
import it.evadid.vm.conversion.roundtrip.{JavaCorpus, PythonCorpus, RoundTripCase}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased.SingleModule
import it.evadid.workbook.support.DesignDecision

/** Formatting ([[ProgrammingStateConverter.formatted]]) lays out the whitespace between tokens and nothing else. */
class FormattingSpec extends munit.FunSuite {
  private def formatting(text: String, language: ProgrammingLanguage, at: StructurePath = StructurePath.program): PipelineResult[String] =
    ProgrammingStateConverter.formatted(SingleModule.of(language, text, Set.empty), at).map(_.text)

  private def formatted(text: String, language: ProgrammingLanguage, at: StructurePath = StructurePath.program): String =
    formatting(text, language, at) match {
      case PipelineResult.Succeeded(output, _) => output
      case failed: PipelineResult.Failed => fail(s"${failed.error.text}\n--- source:\n$text")
    }

  test("Java is laid out with braces on their header's line, one statement per line and spaced operators".tag(DesignDecision)) {
    val written = """public class Main
                    |{
                    |  /* counts
                    |   * things */
                    |  static int   count=0; // trailing
                    |
                    |
                    |  public static void main(String[] args){
                    |    // a line comment
                    |    for(int i=0;i<3;i++){ count+=i; }
                    |    if (count>2) System.out.println("big"); else { System.out.println(-count); }
                    |    int[] values = {1,2};
                    |    switch (count) { case 1: count++; break; default: count--; }
                    |  }
                    |}""".stripMargin
    assertEquals(formatted(written, Java),
      """public class Main {
        |    /* counts
        |     * things */
        |    static int count = 0; // trailing
        |
        |    public static void main(String[] args) {
        |        // a line comment
        |        for (int i = 0; i < 3; i++) {
        |            count += i;
        |        }
        |        if (count > 2) System.out.println("big");
        |        else {
        |            System.out.println(-count);
        |        }
        |        int[] values = {1, 2};
        |        switch (count) {
        |            case 1:
        |                count++;
        |                break;
        |            default:
        |                count--;
        |        }
        |    }
        |}""".stripMargin)
  }

  test("Python is laid out as PEP 8 recommends, its line breaks kept".tag(DesignDecision)) {
    val written = """import math
                    |def add(a,b = 1, *rest):
                    |  total=a+b   # sum
                    |  for x in rest :
                    |     total += x
                    |  return total
                    |
                    |
                    |
                    |x=add(1 ,b=2)
                    |items = [i**2 for i in range(3)][0:2]
                    |if x>1 and not items:
                    |  print(-x , end='')""".stripMargin
    assertEquals(formatted(written, Python),
      """import math
        |def add(a, b=1, *rest):
        |    total = a + b  # sum
        |    for x in rest:
        |        total += x
        |    return total
        |
        |
        |x = add(1, b=2)
        |items = [i ** 2 for i in range(3)][0:2]
        |if x > 1 and not items:
        |    print(-x, end='')""".stripMargin)
  }

  private val corpora: Seq[(ProgrammingLanguage, RoundTripCase)] =
    JavaCorpus.cases.map(Java -> _) ++ PythonCorpus.cases.map(Python -> _)

  private def readable(example: RoundTripCase) = !example.expected.isInstanceOf[RoundTripCase.Expected.Unparsable]

  test("every readable program of the corpora formats, keeping its tokens and program, and formatting again changes nothing") {
    corpora.filter((_, example) => readable(example)).foreach { (language, example) =>
      val once = formatted(example.source, language)
      assertEquals(formatted(once, language), once, s"${example.name}\n--- formatted once:\n$once")
    }
  }

  test("what the writers write is formatted already") {
    val changed = for {
      (language, example) <- corpora if example.expected == RoundTripCase.Expected.Supported
      target <- Seq(Java, Python)
      state <- ProgrammingStateConverter.readState(example.source, language).toOption.toSeq
      written <- StateConversion.rewritten(target)(state).toOption.collect { case text: ProgrammingStateTextBased => text }.toSeq
      module <- written.singleModules if formatted(module.text, target) != module.text
    } yield s"${example.name} written in $target:\n${module.text}\n--- formatted:\n${formatted(module.text, target)}"
    assertEquals(changed.mkString("\n\n"), "")
  }

  test("formatting a definition leaves the rest of the module as written") {
    val written = "public class Main {\n  static int  kept( ) { return 1 ; }\n  static int laidOut( ){ return 2 ; }\n}"
    val state = ProgrammingStateTextBased.single(Java, written, Set.empty)
    val path = ProgrammingStateConverter.definitionPaths(state).toOption.toVector.flatMap(_.values.flatMap(_._2))
      .map(_.path).find(_.definitions.lastOption.exists(_.identifierGiven == "laidOut")).getOrElse(fail("no definition laidOut"))
    assertEquals(formatted(written, Java, path),
      "public class Main {\n  static int  kept( ) { return 1 ; }\n  static int laidOut() {\n      return 2;\n  }\n}")
  }

  test("unreadable code is not formatted") {
    assert(formatting("public class Main {\n  void f( { }\n}", Java).isInstanceOf[PipelineResult.Failed])
    assert(formatting("def f(:\n  pass", Python).isInstanceOf[PipelineResult.Failed])
  }
}
