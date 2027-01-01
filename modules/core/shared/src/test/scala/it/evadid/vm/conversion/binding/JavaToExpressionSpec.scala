package it.evadid.vm.conversion.binding

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.ReadText

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionException}
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.defining.BeDefineClass

/** Java read with its entry class as global code ([[it.evadid.vm.conversion.javacode.MoveMainMethodsToGlobalCode]]). */
class JavaToExpressionSpec extends FunSuite {
  private def expression(java: String) =
    ReadText.javaProgram(java, KnownDependencies.libraries)

  private def python(java: String): String = expression(java).toPythonCode

  private def assertContainsAll(code: String, parts: String*): Unit =
    parts.foreach(part => assert(code.contains(part), s"'$part' missing in\n$code"))

  private def program(body: String, members: String = ""): String =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$body\n    }\n}\n"

  private def rejected(java: String): ProgrammingConversionException =
    intercept[ProgrammingConversionException](expression(java))

  private def drawn(java: String): List[Double] =
    expression(java).startupTurtleRun.completedCommands.map(_.args.head)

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
    val java = program("Turtle.forward(first); Turtle.forward(second);",
      """    static double seed = 10.0;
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

  test("char literals are unsupported and stay as written, as Java compares and adds their codes") {
    val java = expression(program("char c = \"Hi\".charAt(0);\nif (c == 'H') { System.out.println('a' + 1); }\nint code = (int) 'a';"))
    assertEquals(java.expression.subtree.collect { case part: BeExpressionUnsupported if part.originalSource.startsWith("'") => part.originalSource }.toSeq,
      Seq("'H'", "'a'", "'a'"))
    assertContainsAll(java.toJavaCode, "if (c == 'H')", "System.out.println('a' + 1);", "int code = (int) 'a';")
  }

  test("constructs without a shared representation are unsupported parts with an explanation") {
    val arguments = expression(program("Turtle.forward(args.length);")).expression.toString
    assert(arguments.contains("BeExpressionUnsupported(args") && arguments.contains("ProgramArguments"), arguments)
    // Python has no character type, so char is unsupported, not a string.
    val letter = expression(program("char letter = 'a';")).expression.toString
    assert(letter.contains("BeExpressionUnsupported") && letter.contains("CharType"), letter)
    val inheritance = expression("class Box extends Base { }").expression.toString
    assert(inheritance.contains("BeExpressionUnsupported(class Box") && inheritance.contains("Inheritance"), inheritance)
    assert(expression(program("Turtle.forward(1")).expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]))
  }

  test("declared types map to neutral types, including dates and named classes") {
    val code = python(program("Date today;\nObject anything = 1;\nBox box = null;"))
    assert(code.contains("anything: Any = 1"), code)
    assert(code.contains("today: date"), code)
    assert(code.contains("box: Box = None"), code)
  }

  test("full class programs and loose statements both run through the shared expression") {
    val classProgram = ProgramFixtures.java("class Main { public static void main(String[] args) { Turtle.forward(5); } }")
    assert(classProgram.toBeExpression.startupRun.completed)
    val fragment = ProgramFixtures.java("Turtle.forward(5);\nTurtle.turnLeft(90);")
    assert(fragment.toBeExpression.startupRun.completed)
    assertEquals(drawing(fragment).size, 2)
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
    val unbound = expression("class Box { void grow() { } static void make() { grow(); } }").expression.toString
    assert(unbound.contains("BeExpressionUnsupported(grow()") && unbound.contains("InstanceMethodNeedsObject(grow)"), unbound)
    assert(expression("class Box { static { Turtle.forward(1); } }").expression.subtree.exists {
      case BeExpressionUnsupported(_, _, reason, _) => reason.english.contains("Static initializer blocks")
      case _ => false
    })
    val nested = python("class Outer { class Inner { double size = 1; } public static void main(String[] args) { Turtle.forward(1); } }")
    assert(nested.contains("class Inner"), nested)
  }

  test("Math methods map to Python built-ins or stay explicit placeholders instead of unimported math calls") {
    val code = python(program("Turtle.forward(Math.abs(-3) + Math.max(1, 2) + Math.min(4, 5) + java.lang.Math.abs(-1));\nTurtle.forward(Math.pow(2, 3) + Math.floor(7.0 / 2) + Math.sqrt(16) + Math.random());"))
    assertContainsAll(code, "abs(-3)", "max(1, 2)", "min(4, 5)", "abs(-1)", "2.0 ** 3.0", "7.0 // 2", "sqrt(16)", "random()")
    assert(!code.contains("math.") && code.contains("from math import sqrt") && code.contains("from random import random"), code)
    assertEquals(drawn(program("Turtle.forward(Math.abs(-3) + Math.max(1, 2));")), List(5.0))
    for method <- Seq("ceil(2.1)", "sin(0)") do {
      val tree = expression(program(s"Turtle.forward(Math.$method);")).expression.toString
      assert(tree.contains(s"BeExpressionUnsupported(Math.$method"), tree)
    }
  }

  test("the entry class's static members are global code") {
    val java = program("Main.count = Main.count + 1;\nstep(count);",
      "    static double count = 0;\n    static void step(double size) { Turtle.forward(size); }")
    val code = expression(java).toPythonCode
    assertContainsAll(code, "count: float = 0", "def step(size: float):", "count = count + 1", "step(count)")
    assert(!code.contains("class Main"), code)
    assertEquals(expression(java).startupTurtleRun.completedCommands.map(_.args.head), List(1.0))
  }

  test("instance members beside the start are unsupported members of the module; an empty main is the empty program") {
    val mixed = expression(program("Turtle.forward(1);", "    double size = 1;")).expression
    assert(!mixed.subtree.exists(_.isInstanceOf[BeDefineClass]), mixed.toString)
    assert(mixed.toString.contains("InstanceMembersBesideStatic"), mixed.toString)
    val empty = expression("class Main {\n    public static void main(String[] args) {\n    }\n}\n").expression
    assertEquals(empty, expression("").expression)
  }

  test("field initializers call the global functions in field order, also in Python") {
    val java = program("Turtle.forward(first); Turtle.forward(second); Turtle.forward(third);",
      """    static double seed = 10.0;
        |    static double first = nextLength();
        |    static double third = 1;
        |    static double second = nextLength() + third;
        |    static double nextLength() { seed += 15.0; return seed; }""".stripMargin)
    assertEquals(expression(java).startupTurtleRun.completedCommands.map(_.args.head), List(25.0, 41.0, 1.0))
    val state = ProgramFixtures.java(java)
    val python = ProgrammingStateConverter.convertToLanguage(state.toBeExpression, AppLanguage.Python)
    val text = python.toOption.fold(fail(python.messages.toString))(_.toString)
    assert(!text.contains("class Main"), text)
    assertEquals(drawing(python.toOption.get).map(_.args.head), List(25.0, 41.0, 1.0))
    // Python assigns the fields that call functions at the start of main; Java read back keeps that form and its drawing.
    assertEquals(ProgrammingStateConverter.convertToLanguage(python.toOption.get.toBeExpression, Java).toOption.map(drawing),
      ProgrammingStateConverter.convertToLanguage(state.toBeExpression, Java).toOption.map(drawing))
  }
}
