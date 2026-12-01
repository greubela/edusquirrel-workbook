package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.code.errors.{BeExpressionUnsupported, ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingState}
import munit.FunSuite

/** Java read with its entry class as module code (`mainIsModule`), as a converted state's `Main`; the last tests read
  * it as raw Java does, as a class.
  */
class JavaToExpressionSpec extends FunSuite {
  private def expression(java: String, mainIsModule: Boolean = true) =
    SourceParsing.parse(java, SourceLanguage.Java).parsed(mainIsModule = mainIsModule).fold(error => throw error, _.expression)

  private def python(java: String): String = expression(java).toPythonCode

  private def assertContainsAll(code: String, parts: String*): Unit =
    parts.foreach(part => assert(code.contains(part), s"'$part' missing in\n$code"))

  private def program(body: String, members: String = ""): String =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$body\n    }\n}\n"

  private def rejected(java: String): ProgrammingConversionException =
    intercept[ProgrammingConversionException](expression(java))

  private def drawn(java: String): List[Double] =
    expression(java).turtleCommandExecutionInfo.completedCommands.map(_.args.head)

  test("counting for loops run like Java, including steps, downward counts and empty ranges") {
    assert(python(program("for (int i = 0; i < 3; i++) { Turtle.forward(10); }")).contains("for _ in range(3)"))
    assertEquals(drawn(program("for (int i = 0; i < 3; i++) { Turtle.forward(10); }")), List(10.0, 10.0, 10.0))
    assertEquals(drawn(program("for (int i = 1; i <= 4; i += 1) { Turtle.forward(i); }")), List(1.0, 2.0, 3.0, 4.0))
    assertEquals(drawn(program("for (int i = 0; i < 5; i += 2) { Turtle.forward(i); }")), List(0.0, 2.0, 4.0))
    assertEquals(drawn(program("for (int i = 3; i > 0; i--) { Turtle.forward(i); }")), List(3.0, 2.0, 1.0))
    assertEquals(drawn(program("for (int i = 5; i < 2; i++) { Turtle.forward(i); }")), Nil)
    assertEquals(drawn(program("double n = 2;\nfor (int i = 0; i < n + 1; i++) { Turtle.forward(i); }")), List(0.0, 1.0, 2.0))
  }

  test("assignments, updates and literals translate to the neutral program") {
    val code = python(program(
      """double x = 1;
        |boolean ready = true;
        |String label = null;
        |x += 2;
        |x -= 1;
        |x++;
        |x--;
        |if (ready && !(x > 3) || false) { x = Math.floor(x / 2); } else { x = Math.pow(x, 2); }
        |while (x < 10) { x = java.lang.Math.pow(x, 1) + 1; }""".stripMargin))
    assertContainsAll(code, "x: float = 1", "ready: bool = True", "label: str = None", "x = x + 2", "x = x - 1", "x = x + 1", "x = x - 1",
      "(ready and (not (x > 3))) or False", "x // 2", "x ** 2", "while x < 10", "x ** 1")
  }

  test("module members drop the entry-class qualifier and static fields stay module variables") {
    val code = python(program("Main.count = Main.count + 1;\nMain.step(count);",
      "    static double count = 0;\n    static double total;\n    static void step(double size) { Turtle.forward(size); }"))
    assertContainsAll(code, "count: float = 0", "total: float", "def step(size: float)", "count = count + 1", "step(count)")
  }

  test("field initializers can call later methods in field order") {
    val java = program("Turtle.forward(first); Turtle.forward(second);", """    static double seed = 10.0;
      |    static double first = nextLength();
      |    static double second = nextLength();
      |    static double nextLength() { seed += 15.0; return seed; }""".stripMargin)
    val code = python(java)
    val order = List("seed: float = 10.0", "def next_length", "first: float = next_length()", "second: float = next_length()")
      .map(code.indexOf(_))
    assert(order.forall(_ >= 0) && order == order.sorted, code)
    assertEquals(drawn(java), List(25.0, 40.0))
  }

  test("loose statements outside a class are module code and imports or packages are ignored") {
    val code = python("import java.util.List;\nTurtle.forward(5);\n// note\nint size;")
    assert(code.contains("forward(5)"), code)
    assert(code.contains("# note") || code.contains("note"), code)
  }

  test("object classes keep fields, constructors, static and instance methods") {
    val code = python(
      """class Box {
        |    double size = 2;
        |    Box(double size) { this.size = size; }
        |    double grow() { size = size + 1; return size; }
        |    static double unit() { return 1; }
        |}
        |class Main {
        |    public static void main(String[] args) {
        |        Box box = new Box(3);
        |        box.size = box.grow();
        |        double unit = Box.unit();
        |    }
        |}""".stripMargin)
    assertContainsAll(code, "class Box", "self.size = size", "self.size = self.size + 1", "def unit", "box: Box = Box(3.0)", "box.size = box.grow()", "Box.unit()")
  }

  private def unsupportedParts(java: String, mainIsModule: Boolean = true) =
    expression(java, mainIsModule).expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource -> part.reason }.toList

  test("constructs without a shared representation are unsupported parts with an explanation") {
    // Program arguments have no shared form: each use is unsupported, the rest of the program converts.
    val arguments = unsupportedParts(program("Turtle.forward(args.length);\nTurtle.forward(2);"))
    assertEquals(arguments.map(_._1), List("args.length"))
    assert(arguments.head._2.contains("Program arguments"), arguments.toString)
    assert(scala.util.Try(expression(program("Turtle.forward(1"))).isFailure)
    // Python has no character type, so char is unsupported, not a string.
    val letter = expression(program("char letter = 'a';")).expression.toString
    assert(letter.contains("BeExpressionUnsupported") && letter.contains("The Java type char is not supported"), letter)
    val inheritance = expression("class Box extends Base { }").expression.toString
    assert(inheritance.contains("BeExpressionUnsupported(class Box") && inheritance.contains("Inheritance"), inheritance)
    assertEquals(rejected(program("Turtle.forward(1")).error.kind, ProgrammingConversionKind.Unparsable)
  }

  test("declared types map to neutral types, including dates and named classes") {
    val code = python(program("Date today;\nObject anything = 1;\nBox box = null;"))
    assert(code.contains("anything: Any = 1"), code)
    assert(code.contains("today: date"), code)
    assert(code.contains("box: Box = None"), code)
  }

  test("full class programs and loose statements both run through the shared expression") {
    val classProgram = ProgrammingState.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(5); } }", Java)
    assert(classProgram.toBeExpression.programExecution.completed)
    val fragment = ProgrammingState.fromRaw("Turtle.forward(5);\nTurtle.turnLeft(90);", Java)
    assert(fragment.toBeExpression.programExecution.completed)
    assertEquals(fragment.toBeExpression.turtleCommandExecutionInfo.completedCommands.size, 2)
  }

  test("array reads, chained calls and parenthesised values translate") {
    assert(python(program("double x = (1 + 2) * 3;")).contains("x: float = float((1 + 2) * 3)"), python(program("double x = (1 + 2) * 3;")))
    assert(python(program("double[] v = new double[2];\nTurtle.forward(v[0]);")).contains("turtle.forward(v[0])"))
    assert(expression(program("int[][] grid = new int[2][2];")).expression.toString.contains("BeExpressionUnsupported(new int"),
      "arrays of arrays stay placeholders")
    val chained = python(
      """class Pen { Pen self() { return this; } void draw() { Turtle.forward(1); } }
        |class Main { public static void main(String[] args) { Pen pen = new Pen(); pen.self().draw(); } }""".stripMargin)
    assert(chained.contains("pen.self().draw()"), chained)
  }

  test("static methods cannot call instance methods without an object and other class bodies are unsupported") {
    assertEquals(unsupportedParts("class Box { void grow() { } static void make() { grow(); } }").map(_._2),
      List("The instance method 'grow' needs an object."))
    assert(expression("class Box { static { Turtle.forward(1); } }").expression.subtree.exists {
      case it.evadid.vm.code.errors.BeExpressionUnsupported(_, _, reason) => reason.contains("Static initializer blocks")
      case _ => false
    })
    val nested = python("class Outer { class Inner { double size = 1; } public static void main(String[] args) { Turtle.forward(1); } }")
    assert(nested.contains("class Inner"), nested)
  }

  test("Math methods map to Python built-ins or stay explicit placeholders instead of unimported math calls") {
    val code = python(program("Turtle.forward(Math.abs(-3) + Math.max(1, 2) + Math.min(4, 5) + java.lang.Math.abs(-1));\nTurtle.forward(Math.pow(2, 3) + Math.floor(7.0 / 2) + Math.sqrt(16) + Math.random());"))
    assertContainsAll(code, "abs(-3)", "max(1, 2)", "min(4, 5)", "abs(-1)", "2 ** 3", "7 // 2", "sqrt(16)", "random()")
    assert(!code.contains("math.") && code.contains("from math import sqrt") && code.contains("from random import random"), code)
    assertEquals(drawn(program("Turtle.forward(Math.abs(-3) + Math.max(1, 2));")), List(5.0))
    for method <- Seq("ceil(2.1)", "sin(0)") do {
      val tree = expression(program(s"Turtle.forward(Math.$method);")).expression.toString
      assert(tree.contains(s"BeExpressionUnsupported(Math.${method.takeWhile(_ != '(')}(...)"), tree)
    }
  }

  test("read as a class, the entry class keeps its static members and startup calls its main") {
    val java = program("Main.count = Main.count + 1;\nstep(count);",
      "    static double count = 0;\n    static void step(double size) { Turtle.forward(size); }")
    val code = expression(java, mainIsModule = false).toPythonCode
    assertContainsAll(code, "class Main:", "    count: ClassVar[float] = 0", "    @staticmethod\n    def step(size: float):",
      "        Main.count = Main.count + 1", "        Main.step(Main.count)")
    assert(code.trim.endsWith("Main.main()"), code)
    assertEquals(expression(java, mainIsModule = false).turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(1.0))
  }

  test("read as a class, mixed static and instance members are a class like any other; an empty main is the empty program") {
    val mixed = expression(program("Turtle.forward(1);", "    double size = 1;"), mainIsModule = false).expression
    assert(mixed.subtree.exists { case owner: it.evadid.vm.code.defining.BeDefineClass => owner.attributes.nonEmpty; case _ => false }, mixed.toString)
    val empty = expression("class Main {\n    public static void main(String[] args) {\n    }\n}\n", mainIsModule = false).expression
    assertEquals(empty, expression("", mainIsModule = false).expression)
  }

  test("read as a class, field initializers call the class's methods in field order, also in Python") {
    val java = program("Turtle.forward(first); Turtle.forward(second); Turtle.forward(third);", """    static double seed = 10.0;
      |    static double first = nextLength();
      |    static double third = 1;
      |    static double second = nextLength() + third;
      |    static double nextLength() { seed += 15.0; return seed; }""".stripMargin)
    assertEquals(expression(java, mainIsModule = false).turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(25.0, 41.0, 1.0))
    val state = ProgrammingState.fromRaw(java, Java)
    val python = state.toBeExpression.convertToLanguage(it.evadid.core.datastructures.language.AppLanguage.Python)
    val text = python.finalState.fold(fail(python.conversionInfo.toString))(_.toString)
    // The class body cannot call next_length (it reads Main.seed before Main exists): from the first such value on,
    // fields are declared in the class and assigned after it, in Java's order.
    assertContainsAll(text, "    seed: ClassVar[float] = 10.0\n", "    first: ClassVar[float]\n", "    third: ClassVar[float]\n",
      "    second: ClassVar[float]\n", "Main.first = Main.next_length()\nMain.third = 1.0\nMain.second = Main.next_length() + Main.third\n")
    assertEquals(python.finalState.get.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(25.0, 41.0, 1.0))
    assertEquals(python.finalState.get.toBeExpression.convertToLanguage(Java).finalState.map(_.toString),
      state.toBeExpression.convertToLanguage(Java).finalState.map(_.toString), "the Python form reads back as the static fields' values")
  }
}
