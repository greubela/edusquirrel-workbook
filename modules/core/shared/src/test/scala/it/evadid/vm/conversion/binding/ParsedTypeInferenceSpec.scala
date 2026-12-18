package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.state.*
import munit.FunSuite

/** Untyped Python functions and variables receive the types their evidence agrees on, so Java gets compilable signatures
  * and keeps what the values compute.
  */
class ParsedTypeInferenceSpec extends FunSuite {
  private def java(python: String): String = ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries), Java).toOption
    .getOrElse(fail(s"No Java for:\n$python")).toString.linesIterator.takeWhile(!_.startsWith("class Turtle")).mkString("\n")

  private def signatures(python: String): List[String] = java(python).linesIterator.map(_.trim).filter(line =>
    line.startsWith("public static") && line.contains("(") && !line.contains("main(")).toList

  test("a parameter used as a drawing argument or arithmetic operand is a number") {
    assertEquals(signatures("def side(length):\n    forward(length)\n    left(120)\n\nside(10)\n"), List("public static void side(int length) {"))
    assertEquals(signatures("def scaled(x):\n    forward(x * 3)\n\nscaled(1)\n"), List("public static void scaled(int x) {"))
  }

  test("arguments at call sites type a parameter: text, numbers and truth values") {
    assertEquals(signatures("def greet(name):\n    print(\"Hello \" + name)\n\ngreet(\"Ada\")\n"), List("public static void greet(String name) {"))
    assertEquals(signatures("def maybe(flag):\n    if flag:\n        forward(1)\n\nmaybe(True)\n"), List("public static void maybe(boolean flag) {"))
  }

  test("a function returning a value takes the type of what it returns, never void") {
    assertEquals(signatures("def double(x):\n    return x * 2\n\nforward(double(5))\n"), List("public static int double_(int x) {"))
    assertEquals(signatures("def big(n):\n    return n > 10\n\nif big(20):\n    forward(1)\n"), List("public static boolean big(int n) {"))
    assertEquals(signatures("def first(a, b):\n    if a:\n        return 1\n    return \"no\"\n\nprint(first(True, 2))\n"),
      List("public static Object first(boolean a, int b) {"), "returns that disagree have no common type, but still a result")
  }

  test("conflicting evidence leaves a parameter untyped, and annotations are kept") {
    assertEquals(signatures("def show(v):\n    print(v)\n\nshow(1)\nshow(\"one\")\n"), List("public static void show(Object v) {"))
    assertEquals(signatures("def half(v: int) -> float:\n    return v / 2\n\nforward(half(4))\n"), List("public static double half(int v) {"))
  }

  test("types flow through chains of helper functions") {
    assertEquals(signatures("def twice(v):\n    return inner(v) * 2\n\ndef inner(w):\n    return w + 1\n\nforward(twice(3))\n"),
      List("public static int twice(int v) {", "public static int inner(int w) {"))
  }

  test("untyped constructor and method parameters, and fields assigned from them, take their arguments' types") {
    val python = "class Walker:\n    def __init__(self, step):\n        self.step = step\n    def walk(self, times):\n        print(self.step * times)\n" +
      "    def label(self, name):\n        print(name)\nw = Walker(15)\nw.walk(3)\nw.label(1)\nw.label(\"one\")\n"
    val java = ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries), Java).toOption.get.toString
    Seq("public int step;", "public Walker(int step) {", "public void walk(int times) {", "public void label(Object name) {")
      .foreach(line => assert(java.contains(line), clues(line, java)))
  }

  test("a variable takes the type all its values agree on, numbers widening, in the module and in functions") {
    val code = java("x = 0\nx = x + 0.5\nprint(x)\n\ndef half():\n    y = 1\n    y = y / 2\n    return y\n\nprint(half())\n")
    Seq("static double x = 0.0;", "double y = 1.0;", "static double half() {").foreach(line => assert(code.contains(line), clues(line, code)))
    assert(!code.contains("(int)"), code)
  }

  test("inferred Java draws what the Python program draws") {
    val python = "def side(length):\n    forward(length)\n    left(90)\n\ndef double(x):\n    return x * 2\n\nfor i in range(4):\n    side(double(i + 1))\n"
    val source = ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries)
    val converted = ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get
    assertEquals(converted.toBeExpression.turtleCommandExecutionInfo.completedCommands,
      source.toBeExpression.turtleCommandExecutionInfo.completedCommands)
  }
}
