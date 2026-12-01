package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import munit.FunSuite

import scala.util.chaining.*

/** Valid Java without a shared form becomes [[BeExpressionUnsupported]] with a reason; broken Java stays
  * [[BeExpressionUnparsable]].
  */
class JavaUnsupportedSyntaxSpec extends FunSuite {
  private def program(body: String, members: String = "") =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$body\n        Turtle.forward(5);\n    }\n}\n"

  /** Read with Main as module code, whose members are placeholders one by one; read as a class, an unsupported member
    * makes the whole class one (see the last test).
    */
  private def tree(java: String): ProgrammingStateBeExpression =
    SourceParsing.parse(java, SourceLanguage.Java).parsed().fold(error => throw error, _.expression)

  private def unsupported(java: String): Seq[BeExpressionUnsupported] =
    tree(java).expression.subtree.collect { case value: BeExpressionUnsupported => value }.toSeq

  private def unparsable(java: String): Seq[BeExpressionUnparsable] =
    tree(java).expression.subtree.collect { case value: BeExpressionUnparsable => value }.toSeq

  /** Why `java` does not hold exactly the expected unsupported placeholder, if it does not. */
  private def problem(java: String, reason: String): Option[String] = scala.util.Try {
    val parsed = tree(java).expression.subtree.toSeq
    val broken = parsed.collect { case value: BeExpressionUnparsable => value.originalSource }
    val found = parsed.collect { case value: BeExpressionUnsupported => value }
    val survives = parsed.exists {
      case call: BeFunctionCall => call.funcDef.functionTypeInfo.displayName.universalInterpretation() == "forward"
      case _ => false
    }
    if broken.nonEmpty then Some(s"unparsable $broken")
    else if !found.exists(value => value.reason.contains(reason) || value.originalSource.contains(reason)) then
      Some(s"expected '$reason' in ${found.map(value => s"${value.originalSource} | ${value.reason}")}")
    else Option.when(!survives)("the statements after it are lost")
  }.fold(error => Some(s"rejected: ${error.getMessage}"), identity)

  private def assertUnsupported(cases: Seq[(String, String)])(using munit.Location): Unit =
    assertEquals(cases.flatMap((java, reason) => problem(java, reason).map(java -> _)).toList, Nil)

  test("declarations without a shared form are unsupported") {
    Seq(
      "interface Shape { double area(); }" -> "Interfaces are not supported",
      "enum Color { RED, GREEN }" -> "Enums are not supported",
      "record Point(int x, int y) {}" -> "Records are not supported",
      "@interface Marker {}" -> "Annotation types are not supported",
      "class Box<T> { T value; }" -> "Generic classes are not supported",
      "class Counts extends java.util.TreeMap<String, Integer> {}" -> "generic type java.util.TreeMap<String, Integer> is not supported",
      "sealed class Shape permits Circle {}" -> "Sealed classes are not supported"
    ).map((declaration, reason) => s"$declaration\n${program("")}" -> reason).pipe(assertUnsupported)
  }

  test("members without a shared form are unsupported") {
    Seq(
      "    @Override public String toString() { return \"\"; }" -> "Annotations are not supported",
      "    static <T> T first(T value) { return value; }" -> "Generic methods are not supported",
      "    static void read() throws Exception { }" -> "throws clauses are not supported",
      "    static int sum(int... values) { return 0; }" -> "Variable arguments",
      "    static int first(int values[]) { return 0; }" -> "Array brackets after a name",
      "    static synchronized void step() { }" -> "The modifier synchronized is not supported",
      "    static java.util.TreeMap<String, Integer> counts() { return null; }" -> "generic type java.util.TreeMap<String, Integer>",
      "    static { System.out.println(1); }" -> "Static initializer blocks are not supported",
      "    static transient int count = 0;" -> "The modifier transient is not supported"
    ).map((member, reason) => program("", member) -> reason).pipe(assertUnsupported)
  }

  test("statements without a shared form are unsupported") {
    Seq(
      "int a = 1, b = 2;" -> "several variables",
      "int values[] = {1, 2};" -> "Array brackets after a name",
      "java.util.TreeMap<String, Integer> m = null;" -> "generic type",
      "assert 1 > 0 : \"positive\";" -> "assert statements are not supported",
      "outer: for (int i = 0; i < 3; i++) { break outer; }" -> "Labeled statements are not supported",
      "for (int i = 0; i < 3; i++) { continue outer; }" -> "with a label",
      "{ int inner = 1; }" -> "Nested blocks",
      "synchronized (args) { Turtle.forward(1); }" -> "synchronized blocks are not supported",
      "try (var reader = open()) { Turtle.forward(1); }" -> "try-with-resources is not supported",
      "try { Turtle.forward(1); } catch (IllegalStateException | IllegalArgumentException e) { }" -> "several exception types",
      "class Local<T> { }" -> "Generic classes are not supported"
    ).map((statement, reason) => program(statement) -> reason).pipe(assertUnsupported)
  }

  test("expressions without a shared form are unsupported") {
    Seq(
      "boolean b = args instanceof Object;" -> "instanceof is not supported",
      "boolean b = args instanceof Object o && o != null;" -> "instanceof is not supported",
      "Object c = String.class;" -> "Class literals are not supported",
      "Object l = java.util.Collections.<String>emptyList();" -> "Explicit type arguments are not supported",
      "Object m = new java.util.TreeMap<String, Integer>();" -> "Constructing generic types",
      "Runnable r = new Runnable() { public void run() { } };" -> "Anonymous classes are not supported",
      "String t = \"\"\"\n    text\n    \"\"\";" -> "Text blocks are not supported",
      "long big = 10L;" -> "The number literal 10L is not supported",
      "int hex = 0x1F;" -> "The number literal 0x1F is not supported",
      "int million = 1_000_000;" -> "The number literal 1_000_000",
      "double small = 1e-3;" -> "The number literal 1e-3",
      "float f = 1.5f;" -> "The number literal 1.5f",
      "int octal = 017;" -> "The number literal 017",
      "int shifted = -8 >>> 1;" -> "unsigned right shift",
      "int day = 1;\nint size = switch (day) { case Integer i when i > 0 -> 1; default -> 0; };" -> "switch (...) { ... }"
    ).map((statement, reason) => program(statement) -> reason).pipe(assertUnsupported)
    assertUnsupported(Seq(
      s"class Walker {\n    Walker() { super(); }\n}\n${program("")}" -> "super is not supported",
      s"class Walker {\n    Walker() { this(1); }\n}\n${program("")}" -> "Calling another constructor"))
  }

  test("broken Java stays unparsable") {
    Seq("assert ;", "int a = 1, ;", "outer: ;;; for (", "int values[ = {1};", "x instanceof ;", "long big = 10LL;")
      .foreach { statement =>
        val java = program(statement)
        assert(scala.util.Try(unparsable(java)).fold(_ => true, _.nonEmpty), s"$statement should stay unparsable")
      }
  }

  test("bitwise and shift operators map to the shared operators") {
    val java = program("int x = 6 & 3 | 8 ^ 1;\nint y = ~x << 2 >> 1;")
    assertEquals(unsupported(java).map(_.originalSource), Nil)
    assertEquals(unparsable(java).map(_.originalSource), Nil)
    val python = tree(java).toPythonCode
    Seq("&", "|", "^", "~", "<<", ">>").foreach(operator => assert(python.contains(operator), s"$operator in\n$python"))
  }

  test("compound assignments are expanded: x op= y is the canonical x = x op y") {
    Seq("+", "-", "*", "&", "|", "^", "<<", ">>").foreach { operator =>
      val compound = tree(program(s"int x = 12;\nx $operator= 2;"))
      val expanded = tree(program(s"int x = 12;\nx = x $operator 2;"))
      assertEquals(compound.toJavaCode, expanded.toJavaCode, operator)
      assert(compound.toJavaCode.contains(s"x = x $operator 2;"), compound.toJavaCode)
      assert(!compound.toJavaCode.contains(s"$operator="), compound.toJavaCode)
    }
    val shifted = unsupported(program("int x = -8;\nx >>>= 1;"))
    assert(shifted.exists(_.reason.contains("unsigned right shift")), shifted.toString)
  }

  test("a static member without a shared form of an entry class stays a located placeholder in global code") {
    val java = program("", "    static synchronized void step() { }")
    val parsed = SourceParsing.parse(java, SourceLanguage.Java).parsed().fold(error => throw error, _.expression)
    val found = parsed.expression.subtree.collect { case value: BeExpressionUnsupported => value }.toSeq
    assert(found.exists(value => value.originalSource.contains("static synchronized void step()") && value.reason.contains("synchronized")), found.toString)
  }
}
