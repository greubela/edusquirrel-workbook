package it.evadid.vm.conversion

import it.evadid.vm.state.ProgramFixtures.{convertedAllowingLoss, distances}
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{German, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.errors.ProgrammingConversionKind
import it.evadid.vm.state.*
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite
import it.evadid.vm.conversion.javacode.JavaNumberModel
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineDiagnosticKind}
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

  private def source(members: String, main: String) = s"class Main {\n$members\n    public static void main(String[] args) {\n$main\n    }\n}\n"

  /** Java whose Main holds global code: its static fields are module variables, as Python's. */
  private def java(members: String, main: String) = {
    val raw = ProgrammingStateTextBased.fromRaw(source(members, main), Java, KnownDependencies.libraries)
    raw
  }

  /** Raw Java as a state of any language. */
  private def javaClass(members: String, main: String) = ProgrammingState.fromRaw(source(members, main), Java, KnownDependencies.libraries)

  test("Main's static fields are the program's: methods assign them, and a local hiding one read as Main.n has no shared form") {
    val counting = javaClass("    static double count = 0;\n    static void step() {\n        count = count + 1;\n        Turtle.forward(count);\n    }",
      "        step();\n        step();")
    assert(text(convertedAllowingLoss(counting, Python)).contains("    count = count + 1"), text(convertedAllowingLoss(counting, Python)))
    (counting +: everyLanguage(counting)).foreach(state => assertEquals(distances(state), List(1.0, 2.0), state.toString))
    val qualified = javaClass("static int n = 7; static void draw(int n) { Turtle.forward(Main.n / 2); Turtle.forward(n); }", "draw(5);")
    assertEquals(ProgrammingStateConverter.convertToLanguage(qualified, Python).toOption, None)
  }

  test("a helper that assigns a module variable updates it in every language") {
    val fromJava = java("    static double count = 0;\n    static void step() {\n        count = count + 1;\n        Turtle.forward(count);\n    }",
      "        step();\n        step();")
    val python = convertedAllowingLoss(fromJava, Python)
    assert(text(python).contains("def step():\n    global count\n    count = count + 1"), text(python))
    val fromPython = ProgrammingState.fromRaw("count = 0\ndef step():\n    global count\n    count = count + 1\n    forward(count)\nstep()\nstep()\n", Python, KnownDependencies.libraries)
    Seq(fromJava, fromPython).foreach { source =>
      assertEquals(distances(source), List(1.0, 2.0))
      everyLanguage(source).foreach(state => assertEquals(distances(state), List(1.0, 2.0), state.toString))
    }
  }

  test("a Python local that hides a module variable is reported, as the shared tree has no such shadowing") {
    val source = ProgrammingState.fromRaw("size = 100\ndef draw():\n    size = 10\n    forward(size)\ndraw()\nforward(size)\n", Python, KnownDependencies.libraries)
    val result = ProgrammingStateConverter.convertToLanguage(source, Java)
    val error = result.messages.head
    assert(error.english.contains("assigning size makes it a local variable that hides the module variable"), error.english)
    assertEquals(error.conversion.map(e => (e.kind, e.line)), Some((ProgrammingConversionKind.UnsupportedConstruct, Some(2))))
  }

  test("text is compared by content in Java and read back as equality") {
    val python = ProgrammingState.fromRaw("name = \"ab\"\nif name == \"ab\":\n    forward(10)\nif name != \"x\":\n    forward(1)\n", Python, KnownDependencies.libraries)
    val javaText = text(convertedAllowingLoss(python, Java))
    assert(javaText.contains("if (name.equals(\"ab\")) {") && javaText.contains("if (!name.equals(\"x\")) {"), javaText)
    assert(text(convertedAllowingLoss(convertedAllowingLoss(python, Java), Python)).contains("if name == \"ab\":"))
    val fromJava = java("", "        String s = \"ab\";\n        if (!s.isEmpty() && s.equals(\"ab\")) {\n            Turtle.forward(3);\n        }")
    assert(text(convertedAllowingLoss(fromJava, Python)).contains("if (s != \"\") and (s == \"ab\"):"), text(convertedAllowingLoss(fromJava, Python)))
    assertEquals(distances(fromJava), List(3.0))
  }

  test("numbers used as conditions compare with zero in Java") {
    val python = ProgrammingState.fromRaw("count = 3\nwhile count:\n    forward(count)\n    count = count - 1\nif not count:\n    forward(9)\n", Python, KnownDependencies.libraries)
    val javaText = text(convertedAllowingLoss(python, Java))
    assert(javaText.contains("while (count != 0) {") && javaText.contains("if (!(count != 0)) {"), javaText)
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(3.0, 2.0, 1.0, 9.0), state.toString))
  }

  test("chained comparisons mean each pair holds") {
    val python = ProgrammingState.fromRaw("x = 5\nif 0 < x < 10:\n    forward(x)\nif 0 < x < 3:\n    forward(1)\n", Python, KnownDependencies.libraries)
    assert(text(convertedAllowingLoss(python, Java)).contains("if ((0 < x) && (x < 10)) {"), text(convertedAllowingLoss(python, Java)))
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(5.0), state.toString))
  }

  test("names reserved in the target language get a trailing underscore and read back") {
    val python = ProgrammingState.fromRaw("new = 5\ndouble = 2\nforward(new * double)\n", Python, KnownDependencies.libraries)
    assert(text(convertedAllowingLoss(python, Java)).contains("int new_ = 5;"), text(convertedAllowingLoss(python, Java)))
    assert(text(convertedAllowingLoss(convertedAllowingLoss(python, Java), Python)).contains("new: int = 5"))
    val fromJava = java("", "        double lambda = 3;\n        double pass = 2;\n        Turtle.forward(lambda * pass);")
    assert(text(convertedAllowingLoss(fromJava, Python)).contains("lambda_: float = 3"), text(convertedAllowingLoss(fromJava, Python)))
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(10.0), state.toString))
  }

  test("print with several values joins them with spaces in Java, and Python converts non-text operands") {
    val python = ProgrammingState.fromRaw("x = 3\nprint(\"x is\", x)\n", Python, KnownDependencies.libraries)
    assert(text(convertedAllowingLoss(python, Java)).contains("System.out.println(\"x is\" + \" \" + x);"), text(convertedAllowingLoss(python, Java)))
    val fromJava = java("", "        double n = 3;\n        System.out.println(\"n=\" + n);")
    assert(text(convertedAllowingLoss(fromJava, Python)).contains("print(\"n=\" + str(n))"), text(convertedAllowingLoss(fromJava, Python)))
  }

  test("Unicode names are ordinary names in Python and Java") {
    val python = ProgrammingState.fromRaw("länge = 30\ngrößeX = 2\nforward(länge * größeX)\n", Python, KnownDependencies.libraries)
    assert(text(convertedAllowingLoss(python, Java)).contains("int länge = 30;"), text(convertedAllowingLoss(python, Java)))
    everyLanguage(python).foreach(state => assertEquals(distances(state), List(60.0), state.toString))
  }

  test("remainders retain the original language's sign through Python, Java and Snap") {
    val python = ProgrammingState.fromRaw("forward(-7 % 3)\nforward(7 % -3)\nforward(-7.5 % 3.0)\n", Python, KnownDependencies.libraries)
    val native = java("", "Turtle.forward(-7 % 3); Turtle.forward(7 % -3); Turtle.forward(-7.5 % 3.0);")
    Seq(python -> List(2.0, -2.0, 1.5), native -> List(-1.0, 1.0, -1.5)).foreach { (source, expected) =>
      everyLanguage(source).foreach(state => assertEquals(distances(state), expected, state.toString))
    }
  }

  test("switching to Snap reports a literal remainder its native block rounds away") {
    val source = ProgrammingState.fromRaw("forward(1.0 % 100000000000000000000.0)\n", Python, KnownDependencies.libraries)
    val snap = ProgrammingStateConverter.convertToLanguage(source, SnapLanguage)
    assertEquals(snap.toOption, None)
    assert(snap.messages.exists(_.english.contains("cannot represent the remainder")), snap.toString)
    assertEquals(distances(convertedAllowingLoss(source, Java)), List(1.0))
  }

  test("a Java remainder evaluates its operands once and introduces no learner methods") {
    val source = java("static int count = 0; static int left() { count += 1; return -7; } static int right() { count += 10; return 3; }",
      "Turtle.forward(left() % right()); Turtle.forward(count);")
    val python = convertedAllowingLoss(source, Python)
    assertEquals(distances(python), List(-1.0, 11.0))
    assertEquals(text(python).linesIterator.count(line => line.startsWith("def ") && !line.startsWith("def main(")), 2)
    assertEquals(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption, None)
    assertEquals(text(convertedAllowingLoss(java("", "Turtle.forward(-7 % 3);"), Python)).linesIterator.count(line => line.startsWith("def ") && !line.startsWith("def main(")), 0)
  }

  test("saved arithmetic and exported Python retain Java's signed rest and decimal division") {
    val source = java("static void check(double d) { Turtle.forward(7.0 / d); Turtle.forward(-7.5 % d); }", "check(2.0); Turtle.forward(-7 % 3);")
    val saved = upickle.default.read[ProgrammingState](upickle.default.write[ProgrammingState](source.toBeExpression))
    Seq(source, saved, convertedAllowingLoss(saved, Python), convertedAllowingLoss(saved, Java)).foreach { state =>
      assertEquals(distances(state), List(3.5, -1.5, -1.0), state.toString)
    }
  }

  test("a decimal division or remainder stops at zero in Java as in Python, and computes alike otherwise") {
    for op <- Seq("/", "%") do {
      val source = java("static void check(double d) { Turtle.forward(7.0 " + op + " d); }", "check(0.0); Turtle.forward(99);")
      Seq(source, convertedAllowingLoss(source, Python)).foreach { state =>
        val run = state.toBeExpression.programExecution
        assert(!run.completed && run.status.toString.contains("zero"), s"$op: ${run.status}")
      }
    }
    val python = ProgrammingState.fromRaw("def f(a: float, b: float):\n    forward(a / b)\n    forward(a // b)\n    forward(a % b)\n\nf(7.5, 2.0)\n",
      Python, KnownDependencies.libraries)
    assertEquals(distances(convertedAllowingLoss(python, Java)), distances(python))
  }

  test("Python's floor division keeps decimal rounding and both division operators stop at zero") {
    val decimal = ProgrammingState.fromRaw("forward(1.0 // 0.1)\nforward(-7.0 // 2.0)\n", Python, KnownDependencies.libraries)
    Seq(decimal, convertedAllowingLoss(decimal, Java)).foreach(state => assertEquals(distances(state), List(9.0, -4.0)))
    for op <- Seq("/", "//", "%") do {
      val zero = ProgrammingState.fromRaw(s"n = 0\nforward(2 $op n)\nforward(99)\n", Python, KnownDependencies.libraries)
      Seq(zero, convertedAllowingLoss(zero, Java)).foreach { state =>
        val run = state.toBeExpression.programExecution
        assert(!run.completed && run.status.toString.contains("zero"), run.status.toString)
      }
    }
  }

  test("Java programs carrying the generated Turtle class convert without a loss") {
    val generated = convertedAllowingLoss(ProgrammingState.fromRaw("for _ in range(4):\n    forward(10)\n    right(90)\n", Python, KnownDependencies.libraries), Java)
    val result = ProgrammingStateConverter.convertToLanguage(generated, Python)
    assert(!result.losesFunctionality, result.messages.toString)
  }

  test("Java integer division truncates in Python and the shared program, also before widening into a double") {
    val source = java("static void draw(int steps) { Turtle.forward(steps / 2); steps /= 3; Turtle.forward(steps); }",
      "draw(-7); Turtle.forward(7 / 2); Turtle.forward(Math.floor(-7 / 2)); Turtle.forward(-7 / 2.0);")
    Seq(source, convertedAllowingLoss(source, Python), convertedAllowingLoss(source, Python).toBeExpression).foreach { form =>
      assertEquals(distances(form), List(-3.0, -2.0, 3.0, -3.0, -3.5))
    }
  }

  test("Java integer division of a constant by a variable truncates in every form and stops at zero") {
    val members = "static void draw(int d) { Turtle.forward(7 / d); int n = 9; Turtle.forward(n / d); }"
    val source = java(members, "draw(2); draw(-2);")
    Seq(source, convertedAllowingLoss(source, Python), convertedAllowingLoss(convertedAllowingLoss(source, Python), Java)).foreach { form =>
      assertEquals(distances(form), List(3.0, 4.0, -3.0, -4.0), form.toString)
    }
    val zero = java(members, "draw(0); Turtle.forward(99);")
    Seq(zero, convertedAllowingLoss(zero, Python)).foreach { state =>
      val run = state.toBeExpression.programExecution
      assert(!run.completed && run.status.toString.contains("zero"), run.status.toString)
    }
  }

  /** The behavior differences reading `source` reports, by id, with the lines they are reported at. */
  private def differences(source: ProgrammingStateTextBased): Vector[(String, Option[Int])] =
    ProgrammingStateConverter.read(source).warnings.flatMap(_.diagnostics).collect {
      case PipelineDiagnostic(_, location, _, _, PipelineDiagnosticKind.Differs(id, _)) => id.value -> location.map(_.span.startLine)
    }

  test("Java integer division of two unknown ints computes as Python's, a silent difference at its line") {
    for member <- Seq(
      "static void draw(int n, int d) {\nTurtle.forward(n / d); }",
      "static void draw(int n, int d) {\nTurtle.forward(n / -1); }") do {
      val source = java(member, "draw(-7, 2); draw(7, 2);")
      assertEquals(differences(source), Vector("java-int-division-overflow" -> Some(3)), member)
      assert(JavaNumberModel.intQuotientOverflow.silent)
      assert(JavaNumberModel.intQuotientOverflow.description.getInLanguage(German).contains("analog zu Python"))
      val analysis = ProgrammingStateConverter.conversionAnalysis(source, Seq(Python))
      assertEquals(analysis.reading, Vector.empty, member)
      assertEquals(analysis.differences.map(_.kind), Vector(PipelineDiagnosticKind.Differs(JavaNumberModel.intQuotientOverflow.id, silent = true)))
      assertEquals(analysis.targets(Python), Consequence.Unchanged, member)
      Seq(source, convertedAllowingLoss(source, Python)).foreach { form =>
        assertEquals(distances(form), if member.contains("-1") then List(7.0, -7.0) else List(-3.0, 3.0), form.toString)
      }
    }
    // Where Java overflows, the program computes as Python does.
    val overflow = java("static void draw(int n, int d) { Turtle.forward(n / d); }", "draw(-2147483647 - 1, -1);")
    assertEquals(distances(overflow), List(2147483648.0))
  }

  test("Java longs and int arithmetic divide without overflow: a shown difference for longs, a silent one for ints") {
    for (member, difference) <- Seq(
      "static void draw(long n) {\nTurtle.forward(n / 2); }" -> JavaNumberModel.longWithoutOverflow,
      "static void draw(int n) {\nTurtle.forward((n * n) / 2); }" -> JavaNumberModel.intWithoutOverflow,
      "static void draw(long n) {\nTurtle.forward(n % 4); }" -> JavaNumberModel.longWithoutOverflow) do {
      val source = java(member, "draw(-7);")
      assertEquals(differences(source), Vector(difference.id.value -> Some(3)), member)
      val expected = if member.contains("%") then List(-3.0) else if member.contains("n * n") then List(24.0) else List(-3.0)
      Seq(source, convertedAllowingLoss(source, Python)).foreach(form => assertEquals(distances(form), expected, member))
    }
    assert(!JavaNumberModel.longWithoutOverflow.silent)
    assert(JavaNumberModel.intWithoutOverflow.silent)
  }

  test("Math.round returns a long for a double and an int for a float, as Java's overloads do, and rounds half up") {
    for (member, difference, expected) <- Seq(
      ("static void draw(double x) {\nTurtle.forward(Math.round(x) / 2); }", Some(JavaNumberModel.longWithoutOverflow), List(1.0, -1.0, 3.0)),
      ("static void draw(double x) {\nTurtle.forward(Math.round(x) % 2); }", Some(JavaNumberModel.longWithoutOverflow), List(1.0, 0.0, 1.0)),
      ("static void draw(double x) {\nfloat f = (float) x;\nTurtle.forward(Math.round(f) / 2); }", None, List(1.0, -1.0, 3.0))) do {
      val source = java(member, "draw(2.5); draw(-2.5); draw(6.7);")
      assertEquals(differences(source), difference.toVector.map(_.id.value -> Some(if member.contains("float") then 4 else 3)), member)
      Seq(source, convertedAllowingLoss(source, Python)).foreach(form => assertEquals(distances(form), expected, member))
    }
  }

  test("integer division that cannot be preserved leaves the Java draft editable and identifies the affected line") {
    for member <- Seq(
      "static void draw(double x) { Turtle.forward(Integer.valueOf(7) / 2); }",
      "static void draw(double x) { Turtle.forward(Integer.valueOf(7) % 2); }") do {
      val original = java(member, "")
      val result = ProgrammingStateConverter.convertToLanguage(original, Python)
      assertEquals(result.toOption, None, member)
      assertEquals(result.messages.flatMap(_.conversion.flatMap(_.line)), Seq(2), member)
    }
  }

  test("a Java parameter can shadow a module field and keep its local value") {
    val source = java("static double distanz = 100; static void quadrat(double distanz) { distanz /= 2; Turtle.forward(distanz); }",
      "quadrat(24); Turtle.forward(distanz);")
    Seq(source, convertedAllowingLoss(source, Python)).foreach(state => assertEquals(distances(state), List(12.0, 100.0)))
    val qualified = java("static int n = 7; static void draw(int n) { Turtle.forward(Main.n / 2); }", "draw(5);")
    assertEquals(ProgrammingStateConverter.convertToLanguage(qualified, Python).toOption, None)
  }

  test("Java division uses method returns and the selected field or local declaration") {
    val source = java("static int field = 7; static int size() { return 7; } static double length() { return 7.0; }",
      "double n = 5.0; Turtle.forward(n / 2); Turtle.forward(Main.field / 2); Turtle.forward(size() / 2); Turtle.forward(length() / 2);")
    assertEquals(distances(convertedAllowingLoss(source, Python)), List(2.5, 3.0, 3.0, 3.5))
    val hidden = ProgrammingStateConverter.convertToLanguage(java("static int n = 7;", "double n = 5.0; Turtle.forward(Main.n / 2); Turtle.forward(n / 2);"), Python)
    assertEquals(hidden.toOption, None)
    assert(hidden.messages.exists(_.english.contains("hides a module field")), hidden.messages.toString)
  }

  test("the drawing simulation computes with text, floor division and powers instead of reading them as 0") {
    val python = ProgrammingState.fromRaw(
      "word = \"ab\" + str(3)\nif word == \"ab3\" and word:\n    forward(7 // 2)\nforward(2 ** 3)\nforward(int(\"4\"))\n", Python, KnownDependencies.libraries)
    // Snap has no blocks for text joining, floor division or powers, so only Python and Java run it.
    Seq(python, convertedAllowingLoss(python, Java)).foreach(state => assertEquals(distances(state), List(3.0, 8.0, 4.0), state.toString))
    assert(ProgrammingStateConverter.convertToLanguage(python, SnapLanguage).losesFunctionality)
    val failed = ProgrammingState.fromRaw("distance = \"far\"\nforward(distance)\n", Python, KnownDependencies.libraries).toBeExpression.turtleCommandExecutionInfo.executionStatus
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
