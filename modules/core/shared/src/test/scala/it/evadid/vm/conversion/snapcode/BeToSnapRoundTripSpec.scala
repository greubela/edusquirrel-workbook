package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

class BeToSnapRoundTripSpec extends FunSuite {
  private def commands(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands

  /** Snap variables are untyped, so the round trip is compared by the drawing and the kept control structure. */
  private val programs = Seq(
    "negated condition" -> ("ready = 0\nif not ready:\n    forward(10)\n", "if not ready:"),
    "variable condition" -> ("ready = 1\nwhile ready:\n    forward(10)\n    ready = 0\n", "while ready:"),
    "comparison chain" -> ("x = 3\nif x >= 2 and x != 5 or x <= 0:\n    left(90)\nelse:\n    right(90)\n", "((x >= 2) and (x != 5)) or (x <= 0)"),
    "nested arithmetic arguments" -> ("size = 10\nforward((size + 2) * 3 - size / 2 % 4)\n", "((size + 2) * 3) - ((size / 2) % 4)"),
    "counting loop" -> ("for i in range(1, 4):\n    forward(i * 10)\n", "for i in range(1, 4):"),
    "defined helper with parameters" -> ("def square(side):\n    for _ in range(4):\n        forward(side)\n        left(90)\nsquare(20)\n", "square(20)"))

  for ((label, (code, kept)) <- programs) {
    test(s"$label survives Snap XML") {
      val python = ProgrammingState.fromRaw(code, Python, KnownDependencies.libraries)
      val snap = python.toSnapScalaModel
      assertEquals(snap.associatedLanguage, SnapLanguage)
      assert(snap.toPythonCode.contains(kept), snap.toPythonCode)
      assertEquals(commands(snap), commands(python))
    }
  }

  test("helper functions that return values become Snap reporters") {
    val python = ProgrammingState.fromRaw("def ready():\n    return 1\nif ready() == 1:\n    forward(5)\n", Python, KnownDependencies.libraries)
    assertEquals(commands(python.toSnapScalaModel), commands(python))
    assertEquals(commands(python).map(_.args), List(List(5.0)))
  }

  test("recursive custom blocks keep their numeric locals across calls") {
    val java = ProgrammingState.fromRaw(
      """class Main {
        |    public static void main(String[] args) { draw(81, 2); }
        |    static void draw(double size, int depth) {
        |        if (depth == 0) { Turtle.forward(size); return; }
        |        double part = size / 3.0;
        |        int remaining = depth - 1;
        |        draw(part, remaining);
        |        draw(part, remaining);
        |    }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    val snap = java.toSnapScalaModel
    val result = snap.toJavaState
    assertEquals(commands(java).map(_.args), List.fill(4)(List(9.0)))
    assertEquals(commands(snap), commands(java))
    assertEquals(commands(result), commands(java))
    assert(result.toJavaCode.contains("double part"), result.toJavaCode)
    assert(result.toJavaCode.contains("int remaining"), result.toJavaCode)
    assert(!result.toJavaCode.contains("static Object"), result.toJavaCode)
  }

  test("a fractional assignment to an integer local prevents conversion") {
    val java = ProgrammingState.fromRaw(
      "class Main { public static void main(String[] args) { draw(); } " +
      "static void draw() { int remaining = 2; Turtle.forward(remaining); } }", Java, KnownDependencies.libraries)
    val assignment = "<block s=\"doSetVar\"><l>remaining</l><l>2</l></block>"
    val xml = java.toSnapXml
    assert(xml.contains(assignment), xml)
    val edited = xml.replace(assignment, assignment.replace("<l>2</l>", "<l>1.5</l>"))
    val converted = ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw(edited, SnapLanguage, KnownDependencies.libraries), Java)
    assertEquals(converted.toOption, None)
    assert(converted.messages.exists(_.text.contains("'remaining' needs a whole-number value")))
    val native = ProgrammingState.fromRaw(edited.replaceAll("<metaInformation>.*?</metaInformation>", ""), SnapLanguage, KnownDependencies.libraries)
    assertEquals(commands(native).map(_.args), List(List(1.5)))
  }

  test("a counting loop can assign its counter to an integer local") {
    val java = ProgrammingState.fromRaw(
      "class Main { public static void main(String[] args) { draw(); } " +
      "static void draw() { int steps = 0; for (int i = 0; i < 3; i++) { steps = i; } Turtle.forward(steps); } }", Java, KnownDependencies.libraries)
    assertEquals(commands(java.toSnapScalaModel).map(_.args), List(List(2.0)))
  }

  test("locals sharing a name across branches are not marked integer if their types differ") {
    val java = ProgrammingState.fromRaw(
      "class Main { public static void main(String[] args) { draw(1); draw(2); } " +
      "static void draw(int n) { if (n < 2) { int step = 2; Turtle.forward(step); } " +
      "else { double step = 2.5; Turtle.forward(step); } } }", Java, KnownDependencies.libraries)
    assertEquals(commands(java.toSnapScalaModel).map(_.args), List(List(2.0), List(2.5)))
  }

  test("integer division truncates towards zero through Snap's sign, floor and abs, and comes back as int") {
    val java = ProgrammingState.fromRaw(
      "class Main { public static void main(String[] args) { draw(7); draw(-7); } " +
      "static void draw(int steps) { int half = steps / 2; Turtle.forward(half); } }", Java, KnownDependencies.libraries)
    val result = ProgrammingStateConverter.convertToLanguage(java, SnapLanguage)
    // Only the general warning remains that Java's fixed-width overflow is not preserved.
    assert(result.messages.forall(_.text.contains("overflow")), result.messages.toString)
    val snap = result.toOption.getOrElse(fail(result.messages.toString))
    val back = snap.toJavaState
    assertEquals(commands(java).map(_.args), List(List(3.0), List(-3.0)))
    assertEquals(commands(snap), commands(java), "-7 / 2 is -3, not floor's -4")
    assertEquals(commands(back), commands(java))
    assert(back.toJavaCode.contains("int steps"), back.toJavaCode)
  }

  test("two custom blocks can each have a local variable with the same name") {
    val java = ProgrammingState.fromRaw("""class Main {
      |    public static void main(String[] args) { first(); }
      |    static void first() { double step = 7; second(); Turtle.forward(step); }
      |    static void second() { double step = 3; Turtle.forward(step); }
      |}""".stripMargin, Java, KnownDependencies.libraries)
    val snap = java.toSnapScalaModel
    for state <- Seq(java, snap, snap.toJavaState) do
      assertEquals(commands(state).map(_.args), List(List(3.0), List(7.0)))
  }
}
