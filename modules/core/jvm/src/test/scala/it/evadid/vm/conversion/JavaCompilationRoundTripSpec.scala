package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Printed Java compiles and runs as the shared program does; every program of the suite is compiled in one run. */
class JavaCompilationRoundTripSpec extends FunSuite {
  private def converted(state: ProgrammingState, language: ProgrammingLanguage) =
    ProgrammingStateConverter.convertToLanguage(state.toBeExpression, language).toOption.getOrElse(fail(s"no $language state for $state"))

  private val objects = ProgrammingState.fromRaw("class Counter:\n    def __init__(self, value: float):\n        self.value = value\n    def read(self) -> float:\n        return self.value\ncounter = Counter(3)\ncounter.value = 7\nresult = counter.read()\ndef answer() -> float:\n    return result\n", Python, KnownDependencies.libraries)

  private lazy val localsThroughSnap = ProgrammingState.fromRaw(ProgrammingState.fromRaw(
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
      |}""".stripMargin, Java, KnownDependencies.libraries).toSnapXml, SnapLanguage).toJavaCode

  private val pythonLists = ProgrammingState.fromRaw(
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
      |""".stripMargin, Python, KnownDependencies.libraries)
  private val javaArrays = ProgrammingState.fromRaw(
    """class Main {
      |  public static void main(String[] args) {
      |    int[] items = new int[2];
      |    items[1] = 3;
      |    double[] weights = {1, 2};
      |    weights[0] = items[1] * 2;
      |  }
      |}""".stripMargin, Java, KnownDependencies.libraries)

  private val javaCounters = ProgrammingState.fromRaw(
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
      |}""".stripMargin, Java, KnownDependencies.libraries)
  // Python keeps a counter after its loop: assigned before it, or only read after it.
  private val pythonCounters = ProgrammingState.fromRaw("from turtle import *\n\ndef f(n: int):\n    for j in range(n):\n        forward(j + 1)\n" +
    "    forward(j + 1)\n\ni = 5\nfor i in range(3):\n    forward(i + 1)\nforward(i + 1)\nf(2)\n", Python, KnownDependencies.libraries)
  private val counterRoutes = for source <- List(javaCounters, pythonCounters); route <- List(Java, Python, SnapLanguage) yield (source, route)

  private def counterName(source: ProgrammingState, route: ProgrammingLanguage) = s"counters from ${source.associatedLanguage} via $route"

  // A loop from Snap without meta information counts with a double, a program variable as all project variables are.
  private lazy val untypedSnapLoop = converted(ProgrammingState.fromRaw(converted(ProgrammingState.fromRaw("for i in range(1, 4):\n    forward(i)\n", Python),
    SnapLanguage).toSnapXml.replaceAll("<metaInformation>.*?</metaInformation>", ""), SnapLanguage, KnownDependencies.libraries), Java)

  private val staticMembers = ProgrammingState.fromRaw(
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
      |""".stripMargin, Java, KnownDependencies.libraries)
  private val staticRoutes = List(List(Java), List(Python, Java))

  private def staticPrinted(route: List[ProgrammingLanguage]) =
    route.foldLeft(staticMembers)((state, language) => ProgrammingStateConverter.convertToLanguage(state.toBeExpression, language).toOption.get)

  private val conditions = ProgrammingState.fromRaw(
    """name = "ab"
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
      |""".stripMargin, Python, KnownDependencies.libraries)

  private def javaOf(state: ProgrammingState): String = {
    val result = ProgrammingStateConverter.convertToLanguage(state, Java)
    result.toOption.getOrElse(fail(result.messages.toString)).toString
  }

  private lazy val compiled = JavaTestRuntime.Batch(List[(String, () => String)](
    "objects" -> (() => javaOf(objects)),
    "locals through Snap" -> (() => localsThroughSnap),
    "Python lists" -> (() => javaOf(pythonLists)),
    "Java arrays" -> (() => javaOf(javaArrays)),
    "untyped Snap loop" -> (() => untypedSnapLoop.toString),
    "URL" -> (() => javaOf(ProgrammingState.fromRaw("page = fetch_text(\"http://localhost:1/unused\")\nprint(page)\n", Python, KnownDependencies.libraries))),
    "conditions" -> (() => javaOf(conditions))) ++
    counterRoutes.map((source, route) => counterName(source, route) -> (() => converted(converted(source, route), Java).toString)) ++
    staticRoutes.map(route => route.mkString(" -> ") -> (() => staticPrinted(route).toString)))

  private def distances(name: String): Vector[Double] =
    compiled.run(name)(JavaTestRuntime.turtleSegments).map(segment => segment(2) - segment(0))

  private def lengths(name: String): List[Long] =
    compiled.run(name)(JavaTestRuntime.turtleSegments).toList.map(segment => math.round(math.hypot(segment(2) - segment(0), segment(3) - segment(1))))

  test("the object scenario emits compilable Java and preserves statement order") {
    compiled.run("objects") { program =>
      val result = program.loadClass("Main").getDeclaredField("result")
      result.setAccessible(true)
      assertEquals(result.getDouble(null), 7.0)
    }
  }

  test("Java locals keep their types through Snap so recursive calls still compile") {
    assertEquals(distances("locals through Snap"), Vector.fill(4)(4.5))
    assert(localsThroughSnap.contains("int remaining = next(depth);"), localsThroughSnap)
    assert(localsThroughSnap.contains("double remaining"), localsThroughSnap)
  }

  test("lists and arrays from Python and Java print as java.util lists that compile and share changes") {
    compiled.run("Java arrays")(_ => ())
    compiled.run("Python lists") { program =>
      def field(name: String) = {
        val value = program.loadClass("Main").getDeclaredField(name);
        value.setAccessible(true);
        value.get(null)
      }

      assertEquals(field("numbers").toString, "[0, 0, 4, 5]")
      assertEquals(field("ratios").toString, "[0.0, 2.5]")
    }
  }

  test("loop counters compile in Java with their type, also when declared before or read after the loop, and round-trip") {
    def drawn(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head)

    counterRoutes.foreach { (source, route) =>
      assertEquals(lengths(counterName(source, route)), drawn(source).map(math.round), counterName(source, route))
    }
    // The Java counter types survive Python (an annotation before the loop) and Snap (its header).
    val javaText = converted(javaCounters, Java).toString
    for route <- List(Python, SnapLanguage) do assertEquals(converted(converted(javaCounters, route), Java).toString, javaText, s"via $route")
    assert(converted(javaCounters, Python).toString.contains("    d: float\n    for d in range(2):"), converted(javaCounters, Python).toString)
    val pythonText = converted(pythonCounters, Python).toString
    assertEquals(converted(converted(pythonCounters, Java), Python).toString, pythonText)
    val viaJava = converted(pythonCounters, Java).toString
    assert(viaJava.contains("int j = 0;\n        for (int j2 = 0; j2 < n; j2 = j2 + 1) {\n            j = j2;"), viaJava)
    assert(untypedSnapLoop.toString.contains("static double i") && !untypedSnapLoop.toString.contains("Object"), untypedSnapLoop.toString)
    assertEquals(lengths("untyped Snap loop"), List(1L, 2L, 3L))
  }

  test("static class members compile in Java and draw the same, also after a route through Python") {
    staticRoutes.foreach(route => assertEquals(lengths(route.mkString(" -> ")), List(5L, 8L), staticPrinted(route).toString))
  }

  test("programs that read a URL compile with the generated Web class") {
    compiled.program("URL")
  }

  test("text comparison, numeric conditions, module updates, reserved names and multi-value print compile and draw") {
    assertEquals(distances("conditions"), Vector(6.0, 4.0, 2.0))
  }
}
