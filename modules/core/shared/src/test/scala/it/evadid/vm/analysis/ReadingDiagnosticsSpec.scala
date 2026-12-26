package it.evadid.vm.analysis

import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite
import it.evadid.vm.diagnostics.DiagnosticKind

class ReadingDiagnosticsSpec extends FunSuite {
  test("identical unknown calls in nested Python blocks have distinct original positions") {
    val text = "\r\n\tdef f():\r\n\t\tmissing(1)\r\n\t\tmissing(1)\r\n"
    // Positions are in the state's text, which is trimmed.
    val module = ProgrammingStateTextBased.readModule(text, Python)
    val warnings = ReadingDiagnostics.of(module, Set(Seq("missing")))
    assertEquals(warnings.map(_.range(module.text)), Seq((2, 3, 2, 10), (3, 3, 3, 10)))
  }

  test("unreadable Python and adapter-unsupported expressions are marked at their occurrences") {
    val bad = ProgramAnalysis.of(ProgrammingState.fromRaw("def f():\n    broken =\n    broken =\n", Python))
    assertEquals(bad.diagnostics.filter(_.kind == DiagnosticKind.Unreadable).map(_.startLine), Seq(2, 3))
    val unsupported = ProgramAnalysis.of(ProgrammingState.fromRaw("values = \"abc\"\na = values[0:1]\nb = values[0:1]\n", Python))
    assertEquals(unsupported.diagnostics.filter(_.kind == DiagnosticKind.Unsupported).map(_.startLine), Seq(2, 3))
    // Each unsupported part says why it has no shared form.
    assert(unsupported.diagnostics.filter(_.kind == DiagnosticKind.Unsupported).forall(_.message.getInLanguage(English).contains("slices")), unsupported.diagnostics)
  }

  test("valid Java the model cannot represent is unsupported, malformed Java is unreadable") {
    def kinds(statement: String) = ProgramAnalysis.of(ProgrammingState.fromRaw(
      s"class Main {\n    public static void main(String[] args) {\n        $statement\n    }\n}\n", Java)).diagnostics.map(_.kind).filterNot(_ == DiagnosticKind.UnknownName).distinct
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
      assertEquals(kinds(statement), Seq(DiagnosticKind.Unsupported), statement)
    }
    Seq("int[[]] values;", "int value = ;", "int value = 1 +* 2;", "int[] values = new int[3] {1};", "switch (day) { case: tick(); }", "task -> tick();", "int value = (int) ;", "apply(System.out::);",
      "int size = switch (day) { case 1 -> ; };").foreach { statement =>
      assertEquals(kinds(statement), Seq(DiagnosticKind.Unreadable), statement)
    }
  }

  test("Java adapter rejections carry the exact class span, including repeated class headers") {
    val state = ProgrammingState.fromRaw("class Good {}\nclass Bad extends Good { }\n", Java)
    val result = ProgramAnalysis.of(state)
    val warning = result.diagnostics.find(_.kind == DiagnosticKind.Unsupported).get
    val (startLine, startColumn, _, endColumn) = warning.range(state.toJavaCode)
    assertEquals((startLine, startColumn), (state.toJavaCode.linesIterator.indexWhere(_.startsWith("class Bad")) + 1, 1))
    assertEquals(endColumn, "class Bad extends Good { }".length + 1)
    assertEquals(warning.message, Messages("Unsupported", Messages.code(warning.subject), Messages.text(UnsupportedReason.Inheritance.text)))
  }

  test("Java the lowering cannot represent is an unsupported warning where it is used") {
    // Program arguments have no shared form; the rest of the program converts.
    val text = "class Main {\n    public static void main(String[] args) {\n        System.out.println(args);\n    }\n}\n"
    val warnings = ProgramAnalysis.of(ProgrammingState.fromRaw(text, Java)).diagnostics.filter(_.kind == DiagnosticKind.Unsupported)
    assertEquals(warnings.map(_.range(text).take(2)), Seq((3, 28)))
  }

  /** The redeclared locals of the Java `body` of `main` in a class with a field `count`: name, line and columns. */
  private def redeclared(body: String, members: String = ""): Seq[(String, Int, Int, Int)] = {
    val text = s"class Main {\n    static int count = 0;\n$members    public static void main(String[] args) {\n$body    }\n}\n"
    ProgramAnalysis.of(ProgrammingState.fromRaw(text, Java)).diagnostics.filter(_.kind == DiagnosticKind.Redeclared).map { warning =>
      val (line, start, _, end) = warning.range(text)
      (warning.subject, line, start, end)
    }
  }

  test("a Java local declared again while in scope is a warning at its name; reading keeps it") {
    // The sieve: the loop's `p` is read as assigning the earlier `p`.
    val sieve = "        int n = 30;\n        int p = n + 1;\n        for (int p = 2; p * p <= n; p++) { System.out.println(p); }\n"
    assertEquals(redeclared(sieve), Seq(("p", 6, 18, 19)))
    val analysis = ProgramAnalysis.of(ProgrammingState.fromRaw(s"class Main {\n    public static void main(String[] args) {\n$sieve    }\n}\n", Java))
    assertEquals(analysis.diagnostics.map(_.kind), Seq(DiagnosticKind.Redeclared), "the program still reads")
    // A nested block redeclaring the method's local, and a parameter redeclared as a local.
    assertEquals(redeclared("        int total = 0;\n        if (total == 0) { int total = 1; }\n"), Seq(("total", 5, 31, 36)))
    assertEquals(redeclared("", "    static void f(int x) {\n        int x = 1;\n    }\n"), Seq(("x", 4, 13, 14)))
    // Several declarators, a for-each, catch and lambda parameters.
    assertEquals(redeclared("        int a = 1, a = 2;\n").map(_._1), Seq("a"))
    assertEquals(redeclared("        int v = 0;\n        for (int v : new int[] {1}) { }\n        try { } catch (Exception v) { }\n").map(_._1), Seq("v", "v"))
    assertEquals(redeclared("        int y = 0;\n        Runnable task = () -> { int y = 1; };\n        java.util.function.IntUnaryOperator f = y -> y;\n").map(_._1),
      Seq("y", "y"))
  }

  test("Java locals in sibling blocks, shadowed fields and locals of local classes are no redeclarations") {
    assertEquals(redeclared("        for (int i = 0; i < 2; i++) { }\n        for (int i = 0; i < 2; i++) { }\n        { int j = 0; }\n        int j = 1;\n"), Nil)
    assertEquals(redeclared("        int count = 1;\n"), Nil)
    assertEquals(redeclared("        int k = 0;\n        Object o = new Object() { int f(int k) { return k; } };\n"), Nil)
  }

  test("a function or method defined again is a warning at the later definition's first line; the program still reads") {
    def redefined(text: String, language: ProgrammingLanguage) =
      ProgramAnalysis.of(ProgrammingState.fromRaw(text, language)).diagnostics.filter(_.kind == DiagnosticKind.Redefined)
        .map(found => (found.subject, found.startLine, found.location.fold(0)(_.span.endLine)))

    val python = "def square(size):\n    forward(size)\n\ndef square(size):\n    forward(size * 2)\n\nclass Box:\n" +
      "    @staticmethod\n    def area(a):\n        return a\n\n    @staticmethod\n    def area(a, b):\n        return a * b\n\nsquare(3)\n"
    // Python has no overloads: any later def of the name replaces the earlier one, also a method of its class.
    assertEquals(redefined(python, Python), Seq(("square", 4, 4), ("area", 12, 12)))
    // Java's overloads differ in their parameter types; only the same signature is defined again.
    val java = "class Main {\n    static void step(int a) { }\n    static void step(double a) { }\n    static void step(int b) { }\n" +
      "    public static void main(String[] args) { step(1); }\n}\n"
    assertEquals(redefined(java, Java), Seq(("step", 4, 4)))
  }
}
