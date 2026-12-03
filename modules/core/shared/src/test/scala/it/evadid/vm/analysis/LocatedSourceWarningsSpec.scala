package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

class LocatedSourceWarningsSpec extends FunSuite {
  test("identical unknown calls in nested Python blocks have distinct original positions") {
    val text = "\r\n\tdef f():\r\n\t\tmissing(1)\r\n\t\tmissing(1)\r\n"
    // Positions are in the state's text, which is trimmed.
    val warnings = PythonSourceWarnings.of(ProgrammingStateInternalRepresentation.fromRaw(text, Python), Set(Seq("missing")))
    assertEquals(warnings.map(w => (w.startLine, w.startColumn, w.endColumn)), Seq((2, 3, 10), (3, 3, 10)))
  }

  test("unreadable Python and adapter-unsupported expressions are marked at their occurrences") {
    val bad = ProgramAnalysis.of(ProgrammingState.fromRaw("def f():\n    broken =\n    broken =\n", Python))
    assertEquals(bad.warnings.filter(_.kind == SourceWarning.Kind.Unreadable).map(_.startLine), Seq(2, 3))
    val unsupported = ProgramAnalysis.of(ProgrammingState.fromRaw("values = \"abc\"\na = values[0:1]\nb = values[0:1]\n", Python))
    assertEquals(unsupported.warnings.filter(_.kind == SourceWarning.Kind.Unsupported).map(_.startLine), Seq(2, 3))
  }

  test("valid Java the model cannot represent is unsupported, malformed Java is unreadable") {
    def kinds(statement: String) = ProgramAnalysis.of(ProgrammingState.fromRaw(
      s"class Main {\n    public static void main(String[] args) {\n        $statement\n    }\n}\n", Java)).warnings.map(_.kind).filterNot(_ == SourceWarning.Kind.UnknownDependency).distinct
    // Arrays are lists; arrays of arrays are not.
    Seq("int[] values = new int[3];", "int[] values = {1, 2};", "String[] names = new String[] {\"a\"};").foreach { statement =>
      assertEquals(kinds(statement), Nil, statement)
    }
    Seq("int[][] grid = new int[2][3];", "int[][] grid = {{1}, {2}};",
      "int sign = 1 > 0 ? 1 : -1;", "do { tick(); } while (running);", "for (int value : values) { tick(); }",
      "switch (day) { case 1, 2: tick(); break; default: tick(); }", "switch (day) { case 1 -> tick(); default -> { tick(); } }",
      "Runnable task = () -> tick();", "apply((a, b) -> { return a; });", "String text = (String) value;",
      "Object items = (int[]) value;", "char letter = (char) 65;", "apply(System.out::println);", "apply(this::tick);",
      "apply(int[]::new);", "int size = switch (day) { case 1, 2 -> 5; default -> { yield 3; } };",
      "int size = switch (day) { case 1: yield 5; default: yield 3; };").foreach { statement =>
      assertEquals(kinds(statement), Seq(SourceWarning.Kind.Unsupported), statement)
    }
    Seq("int[[]] values;", "int value = ;", "int value = 1 +* 2;", "int[] values = new int[3] {1};", "switch (day) { case: tick(); }", "task -> tick();", "int value = (int) ;", "apply(System.out::);",
      "int size = switch (day) { case 1 -> ; };").foreach { statement =>
      assertEquals(kinds(statement), Seq(SourceWarning.Kind.Unreadable), statement)
    }
  }

  test("Java adapter rejections carry the exact class span, including repeated class headers") {
    val state = ProgrammingState.fromRaw("class Good {}\nclass Bad extends Good { }\n", Java)
    val result = ProgramAnalysis.of(state)
    val warning = result.warnings.find(_.kind == SourceWarning.Kind.Unsupported).get
    assertEquals((warning.startLine, warning.startColumn), (state.toJavaCode.linesIterator.indexWhere(_.startsWith("class Bad")) + 1, 1))
    assertEquals(warning.endColumn, "class Bad extends Good { }".length + 1)
  }

  test("Java the lowering cannot represent is an unsupported warning where it is used") {
    // Program arguments have no shared form; the rest of the program converts.
    val text = "class Main {\n    public static void main(String[] args) {\n        System.out.println(args);\n    }\n}\n"
    val warnings = ProgramAnalysis.of(ProgrammingState.fromRaw(text, Java)).warnings.filter(_.kind == SourceWarning.Kind.Unsupported)
    assertEquals(warnings.map(warning => (warning.startLine, warning.startColumn)), Seq((3, 28)))
  }
}
