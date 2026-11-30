package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

class PrivateMemberUsesSpec extends FunSuite {
  private def privateUses(source: String, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage) =
    ProgramAnalysis.of(ProgrammingState.fromRaw(source, language)).warnings.filter(_.kind == SourceWarning.Kind.PrivateAccess)

  test("Java warns about private members used outside their class, at the use, but not inside it") {
    val warnings = privateUses("public class Main {\n  public static void main(String[] args) {\n    Robot r = new Robot();\n" +
      "    r.secret = 2;\n    r.hide();\n    r.show();\n  }\n}\nclass Robot {\n  private int secret = 1;\n  private void hide() {}\n" +
      "  public void show() { hide(); secret = 3; }\n}", Java)
    assertEquals(warnings.map(warning => warning.subject -> warning.startLine), Seq("robot.secret" -> 4, "robot.hide" -> 5))
  }

  test("Python warns about double-underscore members used outside their class") {
    val state = ProgrammingState.fromRaw("class Robot:\n    def __init__(self):\n        self.__secret = 1\n    def show(self):\n" +
      "        return self.__secret\nr = Robot()\nprint(r.__secret)\n", Python)
    val warnings = ProgramAnalysis.of(state).warnings.filter(_.kind == SourceWarning.Kind.PrivateAccess)
    // Lines of the state's text, whose classes precede its module code.
    assertEquals(warnings.map(warning => warning.subject -> state.toString.linesIterator.toSeq(warning.startLine - 1).trim),
      Seq("robot.secret" -> "print(r.__secret)"))
  }
}
