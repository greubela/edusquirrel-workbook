package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.layer.Program
import munit.FunSuite

class JavaSourcePatternsSpec extends FunSuite {
  private def program(source: String) = Program(classDefinitions = Vector(JavaProgramParser.parseModule(it.evadid.vm.conversion.javacode.JavaFrontend.module, source)))

  /** The single statement after `pattern`, without positions. */
  private def applied(pattern: JavaTreePattern, source: String): String =
    shape(pattern.applyTo(program(source).map(NormalizeJava.unit))._1.classDefinitions.head.statements.head)

  /** The single statement after normalizing, without positions. */
  private def normalized(source: String): String = shape(NormalizeJava.unit(program(source).classDefinitions.head).statements.head)

  private def shape(value: Any): String = value match {
    case product: Product if product.productArity == 0 => product.productPrefix
    case Some(inner) => s"Some(${shape(inner)})"
    case values: Seq[?] => values.map(shape).mkString("[", " ", "]")
    case product: Product =>
      product.productIterator.filterNot(value => value.isInstanceOf[SourceSpan] || value.isInstanceOf[it.evadid.vm.conversion.layer.Origin]).map(shape).mkString(s"${product.productPrefix}(", " ", ")")
    case other => other.toString
  }

  test("normalizing expands compound assignments, narrowing division and remainder") {
    assertEquals(normalized("x += 2;"), "JavaAssignment(JavaName(x) JavaBinary(JavaName(x) Plus JavaLiteral(Integer 2)))")
    assertEquals(normalized("x /= 2;"), "JavaAssignment(JavaName(x) JavaNarrowed(JavaBinary(JavaName(x) Divide JavaLiteral(Integer 2))))")
  }

  test("normalizing turns increments as statements and loop updates into assignments; others stay") {
    assertEquals(normalized("i++;"), "JavaAssignment(JavaName(i) JavaBinary(JavaName(i) Plus JavaLiteral(Integer 1)))")
    val loop = NormalizeJava.unit(program("for (int i = 0; i < 3; i--) {}").classDefinitions.head).statements.head.asInstanceOf[JavaFor[?]]
    assertEquals(loop.update.map(shape), Vector("JavaAssignmentExpression(JavaName(i) JavaBinary(JavaName(i) Minus JavaLiteral(Integer 1)))"))
    assert(normalized("x = a[i++];").contains("JavaUpdate("))
  }

  test("normalizing moves array brackets after a name to its type: locals, fields, parameters, several declarators and return types") {
    assertEquals(normalized("boolean prime[] = new boolean[p];"), normalized("boolean[] prime = new boolean[p];"))
    assertEquals(normalized("int a[] = {1, 2};"), normalized("int[] a = {1, 2};"))
    assertEquals(normalized("static int grid[][];"), normalized("static int[][] grid;"))
    assertEquals(normalized("int[] a[];"), normalized("int[][] a;"))
    assertEquals(normalized("int a[], b;"), "JavaVariableDeclarations([JavaVariableDeclaration(a ArrayOf(Int) None [] [] false 0) " +
      "JavaVariableDeclaration(b Int None [] [] false 0)])")
    assertEquals(normalized("void f(int xs[]) {}"), normalized("void f(int[] xs) {}"))
    assertEquals(normalized("int values()[] { return null; }"), normalized("int[] values() { return null; }"))
  }

  test("text comparisons become the shared operators") {
    assertEquals(applied(TextComparisonsToOperators, "b = s.equals(t);"), "JavaAssignment(JavaName(b) JavaBinary(JavaName(s) Equal JavaName(t)))")
    assertEquals(applied(TextComparisonsToOperators, "b = !s.equals(t);"), "JavaAssignment(JavaName(b) JavaBinary(JavaName(s) NotEqual JavaName(t)))")
    assertEquals(applied(TextComparisonsToOperators, "b = s.isEmpty();"),
      "JavaAssignment(JavaName(b) JavaBinary(JavaName(s) Equal JavaLiteral(Text \"\")))")
    assert(applied(TextComparisonsToOperators, "b = !(s == t);").contains("JavaUnary(Not JavaParenthesized("), "a written negation stays")
  }
}
