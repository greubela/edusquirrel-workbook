package it.evadid.vm.conversion.binding

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.conversion.ProgrammingStateConverter

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.state.*
import munit.FunSuite

/** Untyped Python functions and variables receive the types their evidence agrees on, so Java gets compilable signatures
  * and keeps what the values compute.
  */
class ParsedTypeInferenceSpec extends FunSuite {
  private def java(python: String): String = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(python), Java).toOption
    .getOrElse(fail(s"No Java for:\n$python")).toString.linesIterator.takeWhile(!_.startsWith("class Turtle")).mkString("\n")

  private def signatures(python: String): List[String] = java(python).linesIterator.map(_.trim).filter(line =>
    line.startsWith("public static") && line.contains("(") && !line.contains("main(")).toList

  test("a parameter used as a drawing argument or arithmetic operand is a number") {
    assertEquals(signatures("from turtle import *\ndef side(length):\n    forward(length)\n    left(120)\n\nside(10)\n"), List("public static void side(int length) {"))
    assertEquals(signatures("from turtle import *\ndef scaled(x):\n    forward(x * 3)\n\nscaled(1)\n"), List("public static void scaled(int x) {"))
  }

  test("arguments at call sites type a parameter: text, numbers and truth values") {
    assertEquals(signatures("def greet(name):\n    print(\"Hello \" + name)\n\ngreet(\"Ada\")\n"), List("public static void greet(String name) {"))
    assertEquals(signatures("from turtle import *\ndef maybe(flag):\n    if flag:\n        forward(1)\n\nmaybe(True)\n"), List("public static void maybe(boolean flag) {"))
  }

  test("a function returning a value takes the type of what it returns, never void") {
    assertEquals(signatures("from turtle import *\ndef double(x):\n    return x * 2\n\nforward(double(5))\n"), List("public static int double_(int x) {"))
    assertEquals(signatures("from turtle import *\ndef big(n):\n    return n > 10\n\nif big(20):\n    forward(1)\n"), List("public static boolean big(int n) {"))
    assertEquals(signatures("def first(a, b):\n    if a:\n        return 1\n    return \"no\"\n\nprint(first(True, 2))\n"),
      List("public static Object first(boolean a, int b) {"), "returns that disagree have no common type, but still a result")
    assertEquals(signatures("def letters(t):\n    return list(t)\n\nprint(letters(\"ab\")[0])\n"), List("public static List<String> letters(String t) {"))
  }

  test("conflicting evidence leaves a parameter untyped, and annotations are kept") {
    assertEquals(signatures("def show(v):\n    print(v)\n\nshow(1)\nshow(\"one\")\n"), List("public static void show(Object v) {"))
    assertEquals(signatures("from turtle import *\ndef half(v: int) -> float:\n    return v / 2\n\nforward(half(4))\n"), List("public static double half(int v) {"))
  }

  test("types flow through chains of helper functions") {
    assertEquals(signatures("from turtle import *\ndef twice(v):\n    return inner(v) * 2\n\ndef inner(w):\n    return w + 1\n\nforward(twice(3))\n"),
      List("public static int twice(int v) {", "public static int inner(int w) {"))
  }

  test("untyped constructor and method parameters, and fields assigned from them, take their arguments' types") {
    val python = "class Walker:\n    def __init__(self, step):\n        self.step = step\n    def walk(self, times):\n        print(self.step * times)\n" +
      "    def label(self, name):\n        print(name)\nw = Walker(15)\nw.walk(3)\nw.label(1)\nw.label(\"one\")\n"
    val java = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(python), Java).toOption.get.toString
    Seq("public int step;", "public Walker(int step) {", "public void walk(int times) {", "public void label(Object name) {")
      .foreach(line => assert(java.contains(line), clues(line, java)))
  }

  test("an attribute that starts as None takes the type of the objects assigned to it; a number's keeps none, as Java's cannot be empty") {
    val node = "class Node:\n    def __init__(self, value):\n        self.value = value\n        self.next = None\n        self.count = None\n"
    Seq(node + "    def append(self, other):\n        self.next = other\na = Node(3)\na.append(Node(4))\na.count = 1\n",
      node + "a = Node(3)\na.next = Node(4)\na.count = 1\n").foreach { python =>
      val code = java(python)
      Seq("public Node next;", "public Object count;", "this.next = null;").foreach(line => assert(code.contains(line), clues(line, code)))
    }
  }

  test("methods returning a value take its type: an attribute's, another method's, an argument's that is passed on") {
    val code = java("class Box:\n    def __init__(self, size):\n        self.size = size\n    def get(self):\n        return self.size\n" +
      "    def double(self):\n        return self.get() * 2\n    def same(self):\n        return self\n\ndef boxed(n):\n    return Box(n)\n\n" +
      "print(boxed(3).same().double())\n")
    Seq("public int size;", "public int get() {", "public int double_() {", "public Box same() {", "public static Box boxed(int n) {")
      .foreach(line => assert(code.contains(line), clues(line, code)))
  }

  test("a variable takes the type all its values agree on, numbers widening, in the module and in functions") {
    val code = java("x = 0\nx = x + 0.5\nprint(x)\n\ndef half():\n    y = 1\n    y = y / 2\n    return y\n\nprint(half())\n")
    Seq("static double x = 0.0;", "double y = 1.0;", "static double half() {").foreach(line => assert(code.contains(line), clues(line, code)))
    assert(!code.contains("(int)"), code)
  }

  test("a function returns what all values of its local agree on, whichever branch comes last") {
    val code = java("def price(size):\n    if size == 1:\n        cost = 1.5\n    else:\n        cost = 0\n    return cost * size\n\nprint(price(1))\n")
    assert(code.contains("static double price("), code)
    assert(!code.contains("(int)"), code)
  }

  test("inferred Java draws what the Python program draws") {
    val python = "from turtle import *\ndef side(length):\n    forward(length)\n    left(90)\n\ndef double(x):\n    return x * 2\n\nfor i in range(4):\n    side(double(i + 1))\n"
    val source = ProgramFixtures.python(python)
    val converted = ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get
    assertEquals(drawing(converted),
      drawing(source))
  }
}
