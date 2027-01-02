package it.evadid.vm.conversion.roundtrip

import it.evadid.vm.conversion.roundtrip.RoundTripCase.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}

/** Short Scala programs, one construct each, written as Scala is written, with braces and by indentation: everything the
  * shared expression represents, and what it does not.
  */
object ScalaCorpus {
  /** A program whose function marked `@main` holds `lines`. */
  private def main(lines: String*): String = withDefinitions()(lines *)

  /** Definitions before the function marked `@main`. */
  private def withDefinitions(definitions: String*)(lines: String*): String =
    definitions.map(_ + "\n\n").mkString + "@main def main(): Unit = {\n" + lines.map("  " + _ + "\n").mkString + "}\n"

  private val buffer = "import scala.collection.mutable.ArrayBuffer\n\n"

  val literals: Seq[RoundTripCase] = Seq(
    supported("literals: single expressions", main("println(3)", "println(2.5)", "println(-4)", "println(0x1F)", "println(1_000)", "println(1e3)", "println(10L)",
      "println(true)", """println("a\tb\\c")""", """println("say \"hi\"")""", """println("it's")""", """println("")""")),
    supported("text over several lines", main("val s = \"\"\"one", "two\"\"\"", "println(s)")),
    supported("null", main("var s: String = null", "println(s == null)")),
    supported("character", main("val c = 'a'", "println(c)")),
    unsupported("typed character", main("val c: Char = 'a'", "println(1)"), "val c: Char = 'a'"),
    unsupported("symbolic tuple", main("val pair = (1, 2)", "println(1)"), "(1, 2)")
  )

  val printing: Seq[RoundTripCase] = Seq(
    supported("empty line", main("println()", "println(1)")).copy(normalizedThrough = Seq(Java, Python).map(_ -> main("println(\"\")", "println(1)")).toMap),
    supported("print without line break", main("""print("a")""", """println("b")""")),
    supported("error stream", main("""Console.err.println("oops")""")),
    supported("interpolation", main("val name = \"Ada\"", "val age = 3", """println(s"$name is ${age + 1}.")""", """println(s"$$5")""")),
    supported("joined text", main("val n = 3", """println("n is " + n + "!")""")),
    supported("comments", main("// a note", "println(1) // another", "/* a block */", "println(2)")),
    unsupported("formatted interpolation", main("val x = 2.5", """println(f"$x%.2f")"""), "f\"$x%.2f\"")
  )

  val arithmetic: Seq[RoundTripCase] = Seq(
    supported("arithmetic: single expressions", main("println(1 + 2 * 3)", "println((1 + 2) * 3)", "println(7 / 2)", "println(-7 / 2)", "println(7.0 / 2)",
      "println(7 % 3)", "println(-7 % 3)", "println(-(3 + 4))", "println(100 / 5 / 2)", "println(6 & 3)", "println(6 | 3)", "println(6 ^ 3)", "println(1 << 4)")),
    supported("library functions", main("println(math.abs(-3))", "println(math.min(3, 1))", "println(Math.max(3, 1))", "println(math.sqrt(16))", "println(math.pow(2, 10))",
      "println(Math.floorMod(-7, 3))")),
    supported("comparisons", main("println(1 < 2)", "println(3 >= 4)", "println(3 == 3)", "println(3 != 3)", "println(true && !false)", "println(true || false && false)",
      """println("a" == "a")""", """println("apple" < "banana")""")),
    supported("number conversions", main("println(3.9.toInt)", "println(3.toDouble)", """println("42".toInt + 1)""", """println("2.5".toDouble * 2)""", "println(42.toString + \"!\")")),
    unsupported("larger of two as a method", main("println(3 max 5)"), "3.max(5)"),
    unsupported("sine", main("println(math.sin(0))"), "math.sin(0)"),
    unsupported("unsigned shift", main("println(-8 >>> 1)"), ">>>")
  )

  val variables: Seq[RoundTripCase] = Seq(
    supported("val and var", main("val size = 4", "var total = 0", "total = total + size", "total += 2", "println(total)")),
    supported("typed variables", main("val name: String = \"Ada\"", "val x: Double = 2", "var n: Int = 3", "n -= 1", "println(name)", "println(x)", "println(n)")),
    unsupported("if as a value", main("val x = 3", "val size = if x > 2 then 10 else 20", "println(1)"), "if x > 2 then 10 else 20"),
    supported("module variable", withDefinitions("var count = 0", "def inc(): Unit = {\n  count += 1\n}")("inc()", "inc()", "println(count)")),
    unsupported("lazy", main("lazy val x = 3", "println(x)"), "lazy val x = 3"),
    unsupported("several names", main("val (a, b) = (1, 2)", "println(a)"), "(a, b)")
  )

  val texts: Seq[RoundTripCase] = Seq(
    supported("texts: single expressions", main("println(\"hello\".length)", "println(\"Ab\".toUpperCase)", "println(\"Ab\".toLowerCase())", "println(\"  x \".trim)", "println(\"hello\".contains(\"ell\"))",
      "println(\"\".isEmpty)", "println(\"ab\" * 3)", "println(\"hello\".substring(1, 3))")),
    supported("letter", main("val s = \"hello\"", "println(s.charAt(1).toString)")),
    unsupported("reversed", main("println(\"abc\".reverse)"), "reverse")
  )

  val control: Seq[RoundTripCase] = Seq(
    supported("if with braces", main("val x = 3", "if (x > 3) {", "  println(\"big\")", "} else if (x == 3) {", "  println(\"three\")", "} else {", "  println(\"small\")", "}")),
    supported("while", main("var i = 0", "while (i < 3) {", "  println(i)", "  i += 1", "}")),
    supported("for over ranges", main("for (i <- 0 until 3) {", "  println(i)", "}", "for (i <- 1 to 3) println(i)", "for (i <- 0 until 10 by 3) println(i)", "for (i <- 5 to 1 by -1) println(i)")),
    supported("nested generators", main("for (i <- 0 until 2; j <- 0 until 2) {", "  println(i * 2 + j)", "}")),
    supported("for over a variable bound", main("val n = 3", "for (i <- 0 until n) {", "  println(i)", "}")),
    supported("generator with a guard", main("for (i <- 0 until 5 if i % 2 == 0) println(i)")),
    unsupported("yield", main("val doubled = for (i <- 0 until 3) yield i * 2", "println(1)"), "yield"),
    unsupported("match", main("val x = 1", "x match {", "  case 1 => println(\"one\")", "  case _ => println(\"other\")", "}"), "match"),
    unsupported("foreach with a function", main("List(1, 2).foreach(x => println(x))"), "x => println(x)")
  )

  val indentation: Seq[RoundTripCase] = Seq(
    supported("program by indentation", "def twice(n: Int): Int =\n  n * 2\n\n@main def main(): Unit =\n  val x = twice(4)\n  if x > 3 then\n    println(\"big\")\n  else\n    println(\"small\")\n" +
      "  for i <- 0 until 2 do\n    println(i)\n  var n = 0\n  while n < 2 do\n    n += 1\n  println(n)\n"),
    supported("end markers", "def show(x: Int): Unit =\n  if x > 0 then\n    println(x)\n  end if\nend show\n\n@main def main(): Unit =\n  show(1)\nend main\n"),
    supported("class by indentation", "class Dog(var name: String):\n  var age: Int = 0\n\n  def older(): Unit =\n    age += 1\n\n@main def main(): Unit =\n  val dog = Dog(\"Rex\")\n  dog.older()\n  println(dog.name)\n  println(dog.age)\n"),
    supported("if and for on one line", "@main def main(): Unit =\n  val x = 2\n  if x > 1 then println(\"yes\") else println(\"no\")\n  for i <- 1 to 2 do println(i)\n")
  )

  val functions: Seq[RoundTripCase] = Seq(
    supported("procedure", withDefinitions("def greet(): Unit = {\n  println(\"hi\")\n}")("greet()")),
    supported("last value is the result", withDefinitions("def add(a: Int, b: Int): Int = {\n  val sum = a + b\n  sum\n}")("println(add(2, 3))")),
    supported("result of if", withDefinitions("def sign(x: Int): String =\n  if x < 0 then \"minus\" else \"plus\"")("println(sign(-1))", "println(sign(1))")),
    supported("return", withDefinitions("def show(x: Int): Unit = {\n  if (x < 0) {\n    return\n  }\n  println(x)\n}")("show(-1)", "show(2)")),
    supported("recursion", withDefinitions("def fact(n: Int): Int = if (n <= 1) 1 else n * fact(n - 1)")("println(fact(5))")),
    supported("result type left out", withDefinitions("def half(x: Double) = x / 2")("println(half(5))")),
    supported("used before its definition", "@main def main(): Unit = {\n  println(twice(2))\n}\n\ndef twice(n: Int): Int = n * 2\n"),
    supported("main object", "object Main {\n  def twice(n: Int): Int = n * 2\n\n  def main(args: Array[String]): Unit = {\n    println(twice(4))\n  }\n}\n"),
    unsupported("generic function", withDefinitions("def same[T](value: T): T = value")("println(1)"), "def same[T]"),
    unsupported("default value", withDefinitions("def f(a: Int = 3): Int = a")("println(1)"), "a: Int = 3"),
    unsupported("two parameter lists", withDefinitions("def f(a: Int)(b: Int): Int = a + b")("println(1)"), "def f(a: Int)(b: Int)"),
    unsupported("lambda", main("val f = (x: Int) => x + 1", "println(1)"), "(x: Int) => x + 1")
  )

  val lists: Seq[RoundTripCase] = Seq(
    supported("list buffer", buffer + main("val items = ArrayBuffer(1, 2, 3)", "items.append(4)", "items += 5", "items(1) = 7", "items.insert(0, 9)", "items.remove(1)", "println(items(1))", "println(items.size)",
      "println(items.contains(5))", "println(items.indexOf(5))", "println(items.isEmpty)")),
    supported("empty list buffer", buffer + main("val names = ArrayBuffer[String]()", "names.append(\"a\")", "println(names(0))")),
    supported("list", main("val items = List(4, 5)", "for (item <- items) {", "  println(item)", "}", "println(items.length)", "println(items(1))")),
    supported("array", main("val items = Array(1, 2)", "items(0) = 5", "println(items(0) + items(1))", "println(items.length)")),
    supported("list parameter", buffer + withDefinitions("def total(items: ArrayBuffer[Int]): Int = {\n  var sum = 0\n  for (item <- items) {\n    sum += item\n  }\n  sum\n}")("println(total(ArrayBuffer(1, 2, 3)))")),
    unsupported("new list", main("val items = List(1, 2) :+ 3", "println(1)"), ":+"),
    unsupported("map over a list", main("val items = List(1, 2).map(_ * 2)", "println(1)"), "map(_ * 2)")
  )

  val classes: Seq[RoundTripCase] = Seq(
    supported("class with attributes as parameters", withDefinitions("class Dog(var name: String, val age: Int) {\n  def older(): Int = age + 1\n}")(
      "val dog = new Dog(\"Rex\", 3)", "dog.name = \"Bo\"", "println(dog.name)", "println(dog.older())")),
    supported("attributes in the body", withDefinitions("class Counter {\n  var n: Int = 0\n\n  def inc(): Unit = {\n    n += 1\n  }\n}")("val c = Counter()", "c.inc()", "c.inc()", "println(c.n)")),
    supported("private members", withDefinitions("class Box(private var size: Int) {\n  private def secret(): Int = size\n\n  def show(): Int = secret()\n}")("println(Box(2).show())")),
    supported("companion object", withDefinitions("class Club(val name: String) {\n  Club.members += 1\n}\n\nobject Club {\n  var members: Int = 0\n\n  def describe(): String = \"clubs: \" + members\n}")(
      "val a = Club(\"Chess\")", "val b = Club(\"Go\")", "println(Club.members)", "println(Club.describe())")),
    supported("object of its own", withDefinitions("object Calc {\n  def twice(n: Int): Int = 2 * n\n}")("println(Calc.twice(4))")),
    supported("inheritance", withDefinitions("class Animal(val name: String) {\n  def sound(): String = \"...\"\n\n  def show(): Unit = println(name + sound())\n}",
      "class Dog(name: String, val age: Int) extends Animal(name) {\n  override def sound(): String = \"Woof after \" + super.sound() + age\n}")(
      "val animal: Animal = Dog(\"Rex\", 3)", "animal.show()")),
    supported("objects in a list", buffer + withDefinitions("class P(val v: Int)")("val ps = ArrayBuffer[P]()", "ps.append(P(1))", "ps.append(P(2))", "println(ps(1).v)")),
    unsupported("case class", withDefinitions("case class Point(x: Int, y: Int)")("println(1)"), "case class Point"),
    unsupported("trait", withDefinitions("trait Shape {\n  def area(): Double\n}")("println(1)"), "trait Shape"),
    unsupported("enum", withDefinitions("enum Color {\n  case Red, Green\n}")("println(1)"), "enum Color"),
    unsupported("generic class", withDefinitions("class Box[T](val value: T)")("println(1)"), "class Box[T]"),
    unsupported("second constructor", withDefinitions("class P(val v: Int) {\n  def this() = this(0)\n}")("println(1)"), "def this()")
  )

  val errors: Seq[RoundTripCase] = Seq(
    supported("throw and catch", withDefinitions("def checked(value: Int): Int = {\n  if (value < 0) {\n    throw new IllegalArgumentException(\"negative\")\n  }\n  value\n}")(
      "try {", "  println(checked(3))", "  println(checked(-1))", "} catch {", "  case e: IllegalArgumentException => println(e.getMessage)", "  case e: RuntimeException => println(\"other\")", "}")),
    unsupported("finally", main("try {", "  println(1)", "} finally {", "  println(2)", "}"), "finally")
  )

  val turtle: Seq[RoundTripCase] = Seq(
    supportedInternal("turtle", withDefinitions("def side(n: Int): Unit = {\n  Turtle.forward(n)\n  Turtle.turnRight(90)\n}")("for (i <- 0 until 4) side(50)", "Turtle.penUp()", "Turtle.turnLeft(45)")),
    supportedInternal("loose statements", "val x = 3\nprintln(x * 2)\n")
  )

  val broken: Seq[RoundTripCase] = Seq(
    unparsable("unfinished statement", main("println(1)", "val x = )", "println(2)"), "val x = )"),
    unparsable("unknown text", main("println(1)", "das ist kein ) Programm"), "das ist kein )")
  )

  val cases: Seq[RoundTripCase] = literals ++ printing ++ arithmetic ++ variables ++ texts ++ control ++ indentation ++ functions ++ lists ++ classes ++ errors ++
    turtle ++ broken
}
