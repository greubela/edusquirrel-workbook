package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, Severity}
import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.vm.state.ProgramFixtures.{convertedAllowingLoss, distances, javaMain}
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{German, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.state.*
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite
import it.evadid.vm.conversion.javacode.JavaNumberModel
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.core.datastructures.language.MapTexts.english

/** Programs keep their meaning in every language, including where the languages' rules differ:
  * module variables assigned in functions, string equality, truth values, chained comparisons,
  * reserved words, multi-value printing and Unicode names.
  */
class SemanticConsistencySpec extends FunSuite {
  private def text(state: ProgrammingState) = state.toString.split("\nclass Turtle")(0)

  private def everyLanguage(state: ProgrammingState): Seq[ProgrammingState] =
    Seq(Python, Java, SnapLanguage).map(convertedAllowingLoss(state, _))

  test("Main's static fields are the program's: methods assign them, and a local hiding one read as Main.n has no shared form") {
    val counting = javaMain("        step();\n        step();",
      "    static double count = 0;\n    static void step() {\n        count = count + 1;\n        Turtle.forward(count);\n    }")
    assert(text(convertedAllowingLoss(counting, Python)).contains("    count = count + 1"), text(convertedAllowingLoss(counting, Python)))
    (counting +: everyLanguage(counting)).foreach(state => assertEquals(distances(state), List(1.0, 2.0), state.toString))
    val qualified = javaMain("draw(5);", "static int n = 7; static void draw(int n) { Turtle.forward(Main.n / 2); Turtle.forward(n); }")
    assertEquals(ProgrammingStateConverter.convertToLanguage(qualified, Python).toOption, None)
  }

  test("a helper that assigns a module variable updates it in every language") {
    val fromJava = javaMain("        step();\n        step();",
      "    static double count = 0;\n    static void step() {\n        count = count + 1;\n        Turtle.forward(count);\n    }")
    val python = convertedAllowingLoss(fromJava, Python)
    assert(text(python).contains("def step():\n    global count\n    count = count + 1"), text(python))
    val fromPython = ProgramFixtures.python("from turtle import *\n\ncount = 0\ndef step():\n    global count\n    count = count + 1\n    forward(count)\nstep()\nstep()\n")
    Seq(fromJava, fromPython).foreach { source =>
      assertEquals(distances(source), List(1.0, 2.0))
      everyLanguage(source).foreach(state => assertEquals(distances(state), List(1.0, 2.0), state.toString))
    }
  }

  test("a Python local that hides a module variable is reported, as the shared tree has no such shadowing") {
    val source = ProgramFixtures.python("from turtle import *\n\nsize = 100\ndef draw():\n    size = 10\n    forward(size)\ndraw()\nforward(size)\n")
    val result = ProgrammingStateConverter.convertToLanguage(source, Java)
    val error = result.messages.head
    assert(error.english.contains("assigning size makes it a local variable that hides the module variable"), error.english)
    assertEquals((error.kind.isUnsupported, error.startLine), (true, 4))
  }

  test("text is compared by content in Java and read back as equality") {
    val python = ProgramFixtures.python("from turtle import *\n\nname = \"ab\"\nif name == \"ab\":\n    forward(10)\nif name != \"x\":\n    forward(1)\n")
    val javaText = text(convertedAllowingLoss(python, Java))
    assert(javaText.contains("if (name.equals(\"ab\")) {") && javaText.contains("if (!name.equals(\"x\")) {"), javaText)
    assert(text(convertedAllowingLoss(convertedAllowingLoss(python, Java), Python)).contains("if name == \"ab\":"))
    val fromJava = javaMain("        String s = \"ab\";\n        if (!s.isEmpty() && s.equals(\"ab\")) {\n            Turtle.forward(3);\n        }")
    assert(text(convertedAllowingLoss(fromJava, Python)).contains("if (s != \"\") and (s == \"ab\"):"), text(convertedAllowingLoss(fromJava, Python)))
    assertEquals(distances(fromJava), List(3.0))
  }

  test("numbers used as conditions compare with zero in Java") {
    val python = ProgramFixtures.python("from turtle import *\n\ncount = 3\nwhile count:\n    forward(count)\n    count = count - 1\nif not count:\n    forward(9)\n")
    val javaText = text(convertedAllowingLoss(python, Java))
    assert(javaText.contains("while (count != 0) {") && javaText.contains("if (!(count != 0)) {"), javaText)
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(3.0, 2.0, 1.0, 9.0), state.toString))
  }

  test("chained comparisons mean each pair holds") {
    val python = ProgramFixtures.python("from turtle import *\n\nx = 5\nif 0 < x < 10:\n    forward(x)\nif 0 < x < 3:\n    forward(1)\n")
    assert(text(convertedAllowingLoss(python, Java)).contains("if ((0 < x) && (x < 10)) {"), text(convertedAllowingLoss(python, Java)))
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(5.0), state.toString))
  }

  test("names reserved in the target language get a trailing underscore and read back") {
    val python = ProgramFixtures.python("from turtle import *\n\nnew = 5\ndouble = 2\nforward(new * double)\n")
    assert(text(convertedAllowingLoss(python, Java)).contains("int new_ = 5;"), text(convertedAllowingLoss(python, Java)))
    assert(text(convertedAllowingLoss(convertedAllowingLoss(python, Java), Python)).contains("new: int = 5"))
    val fromJava = javaMain("        double lambda = 3;\n        double pass = 2;\n        Turtle.forward(lambda * pass);")
    assert(text(convertedAllowingLoss(fromJava, Python)).contains("lambda_: float = 3"), text(convertedAllowingLoss(fromJava, Python)))
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(10.0), state.toString))
  }

  test("print with several values joins them with spaces in Java, and Python converts non-text operands") {
    val python = ProgramFixtures.python("x = 3\nprint(\"x is\", x)\n")
    assert(text(convertedAllowingLoss(python, Java)).contains("System.out.println(\"x is\" + \" \" + x);"), text(convertedAllowingLoss(python, Java)))
    val fromJava = javaMain("        double n = 3;\n        System.out.println(\"n=\" + n);")
    assert(text(convertedAllowingLoss(fromJava, Python)).contains("print(\"n=\" + str(n))"), text(convertedAllowingLoss(fromJava, Python)))
  }

  test("Unicode names are ordinary names in Python and Java") {
    val python = ProgramFixtures.python("from turtle import *\n\nlänge = 30\ngrößeX = 2\nforward(länge * größeX)\n")
    assert(text(convertedAllowingLoss(python, Java)).contains("int länge = 30;"), text(convertedAllowingLoss(python, Java)))
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(60.0), state.toString))
  }

  test("remainders retain the original language's sign through Python, Java and Snap") {
    val python = ProgramFixtures.python("from turtle import *\n\nforward(-7 % 3)\nforward(7 % -3)\nforward(-7.5 % 3.0)\n")
    val native = javaMain("Turtle.forward(-7 % 3); Turtle.forward(7 % -3); Turtle.forward(-7.5 % 3.0);")
    Seq(python -> List(2.0, -2.0, 1.5), native -> List(-1.0, 1.0, -1.5)).foreach { (source, expected) =>
      everyLanguage(source).foreach(state => assertEquals(distances(state), expected, state.toString))
    }
  }

  test("switching to Snap reports a literal remainder its native block rounds away") {
    val source = ProgramFixtures.python("from turtle import *\n\nforward(1.0 % 100000000000000000000.0)\n")
    val snap = ProgrammingStateConverter.convertToLanguage(source, SnapLanguage)
    assertEquals(snap.toOption, None)
    assert(snap.messages.exists(_.english.contains("cannot represent the remainder")), snap.toString)
    assertEquals(distances(convertedAllowingLoss(source, Java)), List(1.0))
  }

  test("a Java remainder evaluates its operands once and introduces no learner methods") {
    val source = javaMain("Turtle.forward(left() % right()); Turtle.forward(count);",
      "static int count = 0; static int left() { count += 1; return -7; } static int right() { count += 10; return 3; }")
    val python = convertedAllowingLoss(source, Python)
    assertEquals(distances(python), List(-1.0, 11.0))
    assertEquals(text(python).linesIterator.count(line => line.startsWith("def ") && !line.startsWith("def main(")), 2)
    assertEquals(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption, None)
    assertEquals(text(convertedAllowingLoss(javaMain("Turtle.forward(-7 % 3);"), Python)).linesIterator.count(line => line.startsWith("def ") && !line.startsWith("def main(")), 0)
  }

  test("saved arithmetic and exported Python retain Java's signed rest and decimal division") {
    val source = javaMain("check(2.0); Turtle.forward(-7 % 3);", "static void check(double d) { Turtle.forward(7.0 / d); Turtle.forward(-7.5 % d); }")
    val saved = upickle.default.read[ProgrammingState](upickle.default.write[ProgrammingState](source.toBeExpression))
    Seq(source, saved, convertedAllowingLoss(saved, Python), convertedAllowingLoss(saved, Java)).foreach { state =>
      assertEquals(distances(state), List(3.5, -1.5, -1.0), state.toString)
    }
  }

  test("a decimal division or remainder stops at zero in Java as in Python, and computes alike otherwise") {
    for op <- Seq("/", "%") do {
      val source = javaMain("check(0.0); Turtle.forward(99);", "static void check(double d) { Turtle.forward(7.0 " + op + " d); }")
      Seq(source, convertedAllowingLoss(source, Python)).foreach { state =>
        val run = state.toBeExpression.startupRun
        assert(!run.completed && run.status.toString.contains("zero"), s"$op: ${run.status}")
      }
    }
    val python = ProgramFixtures.python("from turtle import *\n\ndef f(a: float, b: float):\n    forward(a / b)\n    forward(a // b)\n    forward(a % b)\n\nf(7.5, 2.0)\n")
    assertEquals(distances(convertedAllowingLoss(python, Java)), distances(python))
  }

  test("Python's floor division keeps decimal rounding and both division operators stop at zero") {
    val decimal = ProgramFixtures.python("from turtle import *\n\nforward(1.0 // 0.1)\nforward(-7.0 // 2.0)\n")
    Seq(decimal, convertedAllowingLoss(decimal, Java)).foreach(state => assertEquals(distances(state), List(9.0, -4.0)))
    for op <- Seq("/", "//", "%") do {
      val zero = ProgramFixtures.python(s"from turtle import *\n\nn = 0\nforward(2 $op n)\nforward(99)\n")
      Seq(zero, convertedAllowingLoss(zero, Java)).foreach { state =>
        val run = state.toBeExpression.startupRun
        assert(!run.completed && run.status.toString.contains("zero"), run.status.toString)
      }
    }
  }

  test("Java programs carrying the generated Turtle class convert without a loss") {
    val generated = convertedAllowingLoss(ProgramFixtures.python("from turtle import *\n\nfor _ in range(4):\n    forward(10)\n    right(90)\n"), Java)
    val result = ProgrammingStateConverter.convertToLanguage(generated, Python)
    assert(!result.losesFunctionality, result.messages.toString)
  }

  test("Java integer division truncates in Python and the shared program, also before widening into a double") {
    val source = javaMain("draw(-7); Turtle.forward(7 / 2); Turtle.forward(Math.floor(-7 / 2)); Turtle.forward(-7 / 2.0);",
      "static void draw(int steps) { Turtle.forward(steps / 2); steps /= 3; Turtle.forward(steps); }")
    Seq(source, convertedAllowingLoss(source, Python), convertedAllowingLoss(source, Python).toBeExpression).foreach { form =>
      assertEquals(distances(form), List(-3.0, -2.0, 3.0, -3.0, -3.5))
    }
  }

  test("Java integer division of a constant by a variable truncates in every form and stops at zero") {
    val members = "static void draw(int d) { Turtle.forward(7 / d); int n = 9; Turtle.forward(n / d); }"
    val source = javaMain("draw(2); draw(-2);", members)
    Seq(source, convertedAllowingLoss(source, Python), convertedAllowingLoss(convertedAllowingLoss(source, Python), Java)).foreach { form =>
      assertEquals(distances(form), List(3.0, 4.0, -3.0, -4.0), form.toString)
    }
    val zero = javaMain("draw(0); Turtle.forward(99);", members)
    Seq(zero, convertedAllowingLoss(zero, Python)).foreach { state =>
      val run = state.toBeExpression.startupRun
      assert(!run.completed && run.status.toString.contains("zero"), run.status.toString)
    }
  }

  /** The behavior differences reading `source` reports, by id, with the lines they are reported at. */
  private def differences(source: ProgrammingStateTextBased): Vector[(String, Option[Int])] =
    ProgrammingStateConverter.read(source).warnings.flatMap(_.diagnostics).collect {
      case Diagnostic(DiagnosticKind.BehaviorDifference(id, _), _, _, location, _) => id.value -> location.map(_.span.startLine)
    }

  test("Java integer division of two unknown ints computes as Python's, a silent difference at its line") {
    for member <- Seq(
      "static void draw(int n, int d) {\nTurtle.forward(n / d); }",
      "static void draw(int n, int d) {\nTurtle.forward(n / -1); }") do {
      val source = javaMain("draw(-7, 2); draw(7, 2);", member)
      assertEquals(differences(source), Vector("java-int-division-overflow" -> Some(3)), member)
      assert(JavaNumberModel.intQuotientOverflow.silent)
      assert(JavaNumberModel.intQuotientOverflow.description.getInLanguage(German).contains("analog zu Python"))
      val analysis = ProgrammingStateConverter.conversionAnalysis(source, Seq(Python))
      assertEquals(analysis.reading, Vector.empty, member)
      assertEquals(analysis.differences.map(_.kind), Vector(DiagnosticKind.BehaviorDifference(JavaNumberModel.intQuotientOverflow.id, silent = true)))
      assertEquals(analysis.targets(Python), Consequence.Unchanged, member)
      Seq(source, convertedAllowingLoss(source, Python)).foreach { form =>
        assertEquals(distances(form), if member.contains("-1") then List(7.0, -7.0) else List(-3.0, 3.0), form.toString)
      }
    }
    // Where Java overflows, the program computes as Python does.
    val overflow = javaMain("draw(-2147483647 - 1, -1);", "static void draw(int n, int d) { Turtle.forward(n / d); }")
    assertEquals(distances(overflow), List(2147483648.0))
  }

  test("Java longs and int arithmetic divide without overflow: a shown difference for longs, a silent one for ints") {
    for (member, difference) <- Seq(
      "static void draw(long n) {\nTurtle.forward(n / 2); }" -> JavaNumberModel.longWithoutOverflow,
      "static void draw(int n) {\nTurtle.forward((n * n) / 2); }" -> JavaNumberModel.intWithoutOverflow,
      "static void draw(long n) {\nTurtle.forward(n % 4); }" -> JavaNumberModel.longWithoutOverflow) do {
      val source = javaMain("draw(-7);", member)
      assertEquals(differences(source), Vector(difference.id.value -> Some(3)), member)
      val expected = if member.contains("%") then List(-3.0) else if member.contains("n * n") then List(24.0) else List(-3.0)
      Seq(source, convertedAllowingLoss(source, Python)).foreach(form => assertEquals(distances(form), expected, member))
    }
    assert(!JavaNumberModel.longWithoutOverflow.silent)
    assert(JavaNumberModel.intWithoutOverflow.silent)
  }

  test("a position written negative counts from the end as in Python, a shown difference at its line; a key and i - 1 are none") {
    val source = ProgramFixtures.java("""import java.util.*;
      |public class Main {
      |  public static void main(String[] args) {
      |    List<Integer> xs = new ArrayList<>(List.of(3, 5, 8));
      |    int[] ys = {1, 2};
      |    Map<Integer, Integer> keys = new HashMap<>(Map.of(-1, 4));
      |    String word = "ISBN";
      |    int i = 0;
      |    System.out.println(xs.get(-1));
      |    System.out.println(ys[-1]);
      |    ys[-2] = 7;
      |    System.out.println(String.valueOf(word.charAt(-1)));
      |    System.out.println(keys.get(-1));
      |    System.out.println(xs.get(i - 1));
      |  }
      |}""".stripMargin)
    assertEquals(differences(source), Vector(9, 10, 11, 12).map(line => "java-position-from-end" -> Some(line)))
    assertEquals(source.toBeExpression.startupRun.stdout, "8\n2\nN\n4\n8\n")
  }

  test("Math.round returns a long for a double and an int for a float, as Java's overloads do, and rounds half up") {
    for (member, difference, expected) <- Seq(
      ("static void draw(double x) {\nTurtle.forward(Math.round(x) / 2); }", Some(JavaNumberModel.longWithoutOverflow), List(1.0, -1.0, 3.0)),
      ("static void draw(double x) {\nTurtle.forward(Math.round(x) % 2); }", Some(JavaNumberModel.longWithoutOverflow), List(1.0, 0.0, 1.0)),
      ("static void draw(double x) {\nfloat f = (float) x;\nTurtle.forward(Math.round(f) / 2); }", None, List(1.0, -1.0, 3.0))) do {
      val source = javaMain("draw(2.5); draw(-2.5); draw(6.7);", member)
      assertEquals(differences(source), difference.toVector.map(_.id.value -> Some(if member.contains("float") then 4 else 3)), member)
      Seq(source, convertedAllowingLoss(source, Python)).foreach(form => assertEquals(distances(form), expected, member))
    }
  }

  test("integer division that cannot be preserved leaves the Java draft editable and identifies the affected line") {
    for member <- Seq(
      "static void draw(double x) { Turtle.forward(Integer.valueOf(7) / 2); }",
      "static void draw(double x) { Turtle.forward(Integer.valueOf(7) % 2); }") do {
      val original = javaMain("", member)
      val result = ProgrammingStateConverter.convertToLanguage(original, Python)
      assertEquals(result.toOption, None, member)
      assertEquals(result.messages.filter(_.severity == Severity.Error).map(_.startLine), Seq(2), member)
    }
  }

  test("a Java parameter can shadow a module field and keep its local value") {
    val source = javaMain("quadrat(24); Turtle.forward(distanz);",
      "static double distanz = 100; static void quadrat(double distanz) { distanz /= 2; Turtle.forward(distanz); }")
    Seq(source, convertedAllowingLoss(source, Python)).foreach(state => assertEquals(distances(state), List(12.0, 100.0)))
    val qualified = javaMain("draw(5);", "static int n = 7; static void draw(int n) { Turtle.forward(Main.n / 2); }")
    assertEquals(ProgrammingStateConverter.convertToLanguage(qualified, Python).toOption, None)
  }

  test("Java division uses method returns and the selected field or local declaration") {
    val source = javaMain("double n = 5.0; Turtle.forward(n / 2); Turtle.forward(Main.field / 2); Turtle.forward(size() / 2); Turtle.forward(length() / 2);",
      "static int field = 7; static int size() { return 7; } static double length() { return 7.0; }")
    assertEquals(distances(convertedAllowingLoss(source, Python)), List(2.5, 3.0, 3.0, 3.5))
    val hidden = ProgrammingStateConverter.convertToLanguage(javaMain("double n = 5.0; Turtle.forward(Main.n / 2); Turtle.forward(n / 2);", "static int n = 7;"), Python)
    assertEquals(hidden.toOption, None)
    assert(hidden.messages.exists(_.english.contains("hides a module field")), hidden.messages.toString)
  }

  test("the drawing simulation computes with text, floor division and powers instead of reading them as 0") {
    val python = ProgramFixtures.python("from turtle import *\n\nword = \"ab\" + str(3)\nif word == \"ab3\" and word:\n    forward(7 // 2)\nforward(2 ** 3)\nforward(int(\"4\"))\n")
    // Snap has no blocks for text joining, floor division or powers, so only Python and Java run it.
    Seq(python, convertedAllowingLoss(python, Java)).foreach(state => assertEquals(distances(state), List(3.0, 8.0, 4.0), state.toString))
    assert(ProgrammingStateConverter.convertToLanguage(python, SnapLanguage).losesFunctionality)
    val failed = ProgramFixtures.python("from turtle import *\n\ndistance = \"far\"\nforward(distance)\n").toBeExpression.startupTurtleRun.executionStatus
    assert(failed.toString.contains("is not a number"), failed.toString)
  }

  private def snap(scripts: String, variables: String = "") = ProgrammingState.fromRaw(
    s"""<project name="p" app="Snap! 9" version="2"><scenes select="1"><scene name="p"><blocks></blocks><stage name="Stage"><sprites select="1">""" +
      s"""<sprite name="S"><scripts><script><block s="receiveGo"/>$scripts</script></scripts></sprite></sprites></stage><variables>$variables</variables></scene></scenes></project>""", SnapLanguage, KnownDependencies.libraries)

  test("Snap slots keep Snap's meaning: empty conditions are false, slot text is text, repeat counts may be computed") {
    val emptyCondition = snap("""<block s="doIf"><l/><script><block s="forward"><l>10</l></block></script><list></list></block>""")
    val falseLiteral = snap("""<block s="doIf"><l><bool>false</bool></l><script><block s="forward"><l>10</l></block></script><list></list></block>""")
    Seq(emptyCondition, falseLiteral).foreach(state => assertEquals(distances(state), Nil))
    val computedRepeat = snap("""<block s="doSetVar"><l>n</l><l>3</l></block><block s="doRepeat"><block var="n"/><script><block s="forward"><l>5</l></block></script></block>""",
      """<variable name="n"><l>0</l></variable>""")
    everyLanguage(computedRepeat).foreach(state => assertEquals(distances(state), List(5.0, 5.0, 5.0), state.toString))
    assert(text(convertedAllowingLoss(computedRepeat, Python)).contains("for _ in range(n):"))
    val textSlot = snap("""<block s="bubble"><l>A &amp; B &lt;3 &#228;</l></block>""")
    assert(text(convertedAllowingLoss(textSlot, Python)).contains("print(\"A & B <3 ä\")"), text(convertedAllowingLoss(textSlot, Python)))
    val wordInOperator = snap("""<block s="doIf"><block s="reportVariadicEquals"><list><l>abc</l><l>abc</l></list></block><script><block s="forward"><l>1</l></block></script><list></list></block>""")
    assert(text(convertedAllowingLoss(wordInOperator, Python)).contains("if \"abc\" == \"abc\":"), "slot words are text, not variables")
    assertEquals(distances(wordInOperator), List(1.0))
    val spacedName = snap("""<block s="doSetVar"><l>my size</l><l>7</l></block><block s="forward"><block var="my size"/></block>""",
      """<variable name="my size"><l>0</l></variable>""")
    val python = text(convertedAllowingLoss(spacedName, Python))
    assert(python.contains("my_size: int = 7") && python.contains("turtle.forward(my_size)") && !python.contains("my size"), python)
  }

  test("unsupported Snap blocks are reported without internal messages") {
    val result = ProgrammingStateConverter.convertToLanguage(snap("""<block s="doForever"><script><block s="forward"><l>1</l></block></script></block>"""), Python)
    assert(result.messages.head.english.startsWith("Unsupported Snap blocks: doForever"), result.messages.toString)
  }
}
