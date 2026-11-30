package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.parsing.source.{SourceParsing, SourceLines}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

class LocatedSourceWarningsSpec extends FunSuite {
  test("identical unknown calls in nested Python blocks have distinct original positions") {
    val text = "\r\n\tdef f():\r\n\t\tmissing(1)\r\n\t\tmissing(1)\r\n"
    val source = SourceParsing.parse(text, SourceLanguage.Python)
    val warnings = PythonSourceWarnings.of(source, Set(Seq("missing")))
    assertEquals(warnings.map(w => (w.startLine, w.startColumn, w.endColumn)), Seq((3, 3, 10), (4, 3, 10)))
  }

  test("unreadable Python and adapter-unsupported expressions are marked at their occurrences") {
    val bad = ProgramAnalysis.of(ProgrammingState.fromRaw("def f():\n    broken =\n    broken =\n", Python))
    assertEquals(bad.warnings.filter(_.kind == SourceWarning.Kind.Unreadable).map(_.startLine), Seq(2, 3))
    val unsupported = ProgramAnalysis.of(ProgrammingState.fromRaw("values = 3\na = {1: 2}\nb = {1: 2}\n", Python))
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
      "int sign = 1 > 0 ? 1 : -1;", "do { tick(); } while (running);",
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

  test("Java members without a shared form are unsupported at their own location") {
    // A Main holding module code has only static members: an instance field next to main has no shared form there.
    val text = "class Main {\n    int size;\n    public static void main(String[] args) {\n    }\n}\n"
    val state = ProgrammingState.fromRaw(text, Java).asInstanceOf[it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured]
    val module = state.withMetaInformation(state.metaInformation.copy(mainIsModule = true))
    val warning = ProgramAnalysis.of(module).warnings.find(_.kind == SourceWarning.Kind.Unsupported).get
    assertEquals((warning.startLine, warning.startColumn), (2, 5))
  }
}
