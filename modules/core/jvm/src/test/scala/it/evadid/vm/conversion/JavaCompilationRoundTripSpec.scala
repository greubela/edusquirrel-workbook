package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.state.*
import java.nio.file.Files
import java.io.ByteArrayOutputStream
import javax.tools.ToolProvider
import scala.jdk.CollectionConverters.*
import munit.FunSuite

class JavaCompilationRoundTripSpec extends FunSuite {
  import JavaTestRuntime.compileAndRun

  /** Compiles `code` as Main.java without running it. */
  private def assertCompiles(code: String): Unit = {
    val compiler = Option(ToolProvider.getSystemJavaCompiler).getOrElse(fail("The JVM tests require a JDK compiler."))
    val directory = Files.createTempDirectory("edusquirrel-java-web-")
    try {
      val file = directory.resolve("Main.java")
      Files.writeString(file, JavaTestRuntime.withLibraries(code))
      val errors = new ByteArrayOutputStream()
      assertEquals(compiler.run(null, null, errors, "-d", directory.toString, file.toString), 0, errors.toString + "\n" + code)
    } finally {
      val files = Files.walk(directory)
      try files.iterator().asScala.toVector.reverse.foreach(Files.delete) finally files.close()
    }
  }

  test("the object scenario emits compilable Java and preserves statement order") {
    val source = ProgrammingState.fromRaw("class Counter:\n    def __init__(self, value: float):\n        self.value = value\n    def read(self) -> float:\n        return self.value\ncounter = Counter(3)\ncounter.value = 7\nresult = counter.read()\ndef answer() -> float:\n    return result\n", Python)
    val converted = source.convertToLanguage(Java)
    val code = converted.finalState.get.asInstanceOf[ProgrammingStateJavaStructured].toString
    compileAndRun(code) { loader =>
      val result = loader.loadClass("Main").getDeclaredField("result")
      result.setAccessible(true)
      assertEquals(result.getDouble(null), 7.0)
    }
  }

  test("Java locals keep their types through Snap so recursive calls still compile") {
    val source = ProgrammingState.fromRaw(
      """class Main {
        |    public static void main(String[] args) { draw(81, 2); }
        |    static int next(int depth) {
        |        int step = depth % 5;
        |        return step - 1;
        |    }
        |    static void draw(double size, int depth) {
        |        if (depth == 0) { part(size); return; }
        |        int remaining = next(depth);
        |        draw(size / 3.0, remaining);
        |        draw(size / 3.0, remaining);
        |    }
        |    static void part(double size) {
        |        double remaining = size / 2.0;
        |        Turtle.forward(remaining);
        |    }
        |}""".stripMargin, Java)
    val savedSnap = ProgrammingState.fromRaw(source.toSnapXml, SnapLanguage)
    val code = savedSnap.toJavaCode
    compileAndRun(code) { loader =>
      val distances = JavaTestRuntime.turtleSegments(loader).map(segment => segment(2) - segment(0))
      assertEquals(distances, Vector.fill(4)(4.5))
    }
    assert(code.contains("int remaining = next(depth);"), code)
    assert(code.contains("double remaining"), code)
  }

  test("lists and arrays from Python and Java print as java.util lists that compile and share changes") {
    val python = ProgrammingState.fromRaw(
      """def fill(target: list[int], value: int):
        |    target[len(target) - 1] = value
        |
        |numbers = [0] * 3
        |alias = numbers
        |fill(alias, 4)
        |numbers.append(numbers[2] + 1)
        |ratios: list[float] = [1, 2.5]
        |ratios[0] = numbers[0]
        |total = len(numbers) + ratios[0]
        |
        |def shared() -> float:
        |    return len(numbers) + len(ratios)
        |""".stripMargin, Python)
    val java = ProgrammingState.fromRaw(
      """class Main {
        |  public static void main(String[] args) {
        |    int[] items = new int[2];
        |    items[1] = 3;
        |    double[] weights = {1, 2};
        |    weights[0] = items[1] * 2;
        |  }
        |}""".stripMargin, Java)
    for source <- List(python, java) do {
      val result = source.convertToLanguage(Java)
      compileAndRun(result.finalState.getOrElse(fail(result.conversionInfo.toString)).toString) { _ => () }
    }
    val code = python.convertToLanguage(Java).finalState.get.toString
    compileAndRun(code) { loader =>
      def field(name: String) = { val value = loader.loadClass("Main").getDeclaredField(name); value.setAccessible(true); value.get(null) }
      assertEquals(field("numbers").toString, "[0, 0, 4, 5]")
      assertEquals(field("ratios").toString, "[0.0, 2.5]")
    }
  }

  test("loop counters compile in Java with their type, also when declared before or read after the loop, and round-trip") {
    def converted(state: ProgrammingState, language: ProgrammingLanguage) =
      state.toBeExpression.convertToLanguage(language).finalState.getOrElse(fail(s"no $language state for $state"))
    def drawn(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head)
    def compiledDrawing(java: ProgrammingState) =
      compileAndRun(java.toString)(JavaTestRuntime.turtleSegments).toList.map(segment => math.hypot(segment(2) - segment(0), segment(3) - segment(1)))
    val java = ProgrammingState.fromRaw(
      """class Main {
        |    static void steps(int n) {
        |        for (int k = 0; k <= n - 1; k++) {
        |            Turtle.forward(k + 1);
        |        }
        |    }
        |
        |    public static void main(String[] unusableArgs) {
        |        for (int i = 0; i <= 2; i++) {
        |            Turtle.forward(i + 1);
        |        }
        |        for (double d = 0; d <= 1; d++) {
        |            Turtle.forward(d + 0.5);
        |        }
        |        steps(2);
        |    }
        |}""".stripMargin, Java)
    // Python keeps a counter after its loop: assigned before it, or only read after it.
    val python = ProgrammingState.fromRaw("from turtle import *\n\ndef f(n: int):\n    for j in range(n):\n        forward(j + 1)\n" +
      "    forward(j + 1)\n\ni = 5\nfor i in range(3):\n    forward(i + 1)\nforward(i + 1)\nf(2)\n", Python)
    for source <- List(java, python); route <- List(Java, Python, SnapLanguage) do {
      val printed = converted(converted(source, route), Java)
      assertEquals(compiledDrawing(printed).map(math.round), drawn(source).map(math.round), s"$route:\n$printed")
    }
    // The Java counter types survive Python (an annotation before the loop) and Snap (its header).
    val javaText = converted(java, Java).toString
    for route <- List(Python, SnapLanguage) do assertEquals(converted(converted(java, route), Java).toString, javaText, s"via $route")
    assert(converted(java, Python).toString.contains("        d: float\n        for d in range(2):"), converted(java, Python).toString)
    val pythonText = converted(python, Python).toString
    assertEquals(converted(converted(python, Java), Python).toString, pythonText)
    val viaJava = converted(python, Java).toString
    assert(viaJava.contains("int j = 0;\n        for (int j2 = 0; j2 <= n - 1; j2++) {\n            j = j2;"), viaJava)
    // A loop from Snap without type headers counts with a double.
    val untyped = converted(ProgrammingState.fromRaw("for i in range(1, 4):\n    forward(i)\n", Python), SnapLanguage).toSnapXml
      .replaceAll("<headers>.*?</headers>", "").replaceAll("<header>[^<]*</header>", "<header></header>")
    val fromSnap = converted(ProgrammingState.fromRaw(untyped, SnapLanguage), Java)
    assert(fromSnap.toString.contains("for (double i = 1; i <= 3; i++) {") && !fromSnap.toString.contains("i = 0"), fromSnap.toString)
    assertEquals(compiledDrawing(fromSnap).map(math.round), List(1L, 2L, 3L))
  }

  test("static class members compile in Java and draw the same, also after a route through Python") {
    val java = ProgrammingState.fromRaw(
      """class Counter {
        |    static int start = 2;
        |    static int step = start + 1;
        |
        |    static int next() {
        |        start = start + step;
        |        return start;
        |    }
        |}
        |
        |class Main {
        |    public static void main(String[] args) {
        |        Turtle.forward(Counter.next());
        |        Turtle.forward(Counter.next());
        |    }
        |}
        |""".stripMargin, Java)
    for route <- List(List(Java), List(Python, Java)) do {
      val printed = route.foldLeft(java)((state, language) => state.toBeExpression.convertToLanguage(language).finalState.get)
      val segments = compileAndRun(printed.toString)(JavaTestRuntime.turtleSegments).toList
      assertEquals(segments.map(segment => math.round(math.hypot(segment(2) - segment(0), segment(3) - segment(1)))), List(5L, 8L), printed.toString)
    }
  }

  test("programs that read a URL compile with the generated Web class") {
    val python = ProgrammingState.fromRaw("page = fetch_text(\"http://localhost:1/unused\")\nprint(page)\n", Python)
    assertCompiles(python.convertToLanguage(Java).finalState.get.toString)
  }

  test("Python and block programs keep fractional steps and negative floor division when run as Java") {
    val python = ProgrammingState.fromRaw("""def step():
      |    forward((2 + 3) / 2)
      |    forward(-7 // 2)
      |    forward(int(9.5) / int(2.1))
      |step()
      |""".stripMargin, Python)
    val expected = Vector(2.5, -4.0, 4.5)
    for source <- List(python, python.toBeExpression) do {
      val result = source.convertToLanguage(Java)
      val java = result.finalState.getOrElse(fail(result.conversionInfo.toString))
      compileAndRun(java.toString) { loader =>
        val distances = JavaTestRuntime.turtleSegments(loader).map(segment => segment(2) - segment(0))
        assertEquals(distances, expected)
      }
      val restored = java.convertToLanguage(Python).finalState.getOrElse(fail(java.toString))
      assertEquals(restored.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args).toVector, expected)
    }
  }

  test("Python conversion built-ins become Java casts and library calls that compile and compute the same values") {
    val python = ProgrammingState.fromRaw(
      "x = int(-3.7)\nt = str(x)\nn = int(\"42\") + float(\"0.5\")\na = abs(x)\nb = bool(a)\nif b:\n    forward(a + n)\n", Python)
    val code = python.convertToLanguage(Java).finalState.get.toString
    Seq("(int) (-3.7)", "String.valueOf(x)", "Integer.parseInt(\"42\")", "Double.parseDouble(\"0.5\")", "Math.abs(x)", "(a != 0)")
      .foreach(spelling => assert(code.contains(spelling), s"$spelling\n$code"))
    compileAndRun(code) { loader =>
      assertEquals(JavaTestRuntime.turtleSegments(loader), Vector(Vector(0.0, 0.0, 45.5, 0.0)), "int truncates towards zero: abs(-3) + 42.5")
    }
  }

  test("text comparison, numeric conditions, module updates, reserved names and multi-value print compile and draw") {
    val python = ProgrammingState.fromRaw("""name = "ab"
      |new = 2
      |count = 3
      |def step():
      |    global count
      |    count = count - 1
      |while count:
      |    if name == "ab" and 0 < count < 5:
      |        forward(count * new)
      |    step()
      |print("done", count)
      |""".stripMargin, Python)
    val code = python.convertToLanguage(Java).finalState.get.toString
    compileAndRun(code) { loader =>
      assertEquals(JavaTestRuntime.turtleSegments(loader).map(segment => segment(2) - segment(0)), Vector(6.0, 4.0, 2.0), code)
    }
  }
}
