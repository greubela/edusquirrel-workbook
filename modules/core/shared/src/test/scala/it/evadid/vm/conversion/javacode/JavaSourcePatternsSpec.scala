package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.{Program, ProgramPart}
import munit.FunSuite

class JavaSourcePatternsSpec extends FunSuite {
  private def program(source: String) = Program(Java, classDefinitions = Vector(JavaProgramParser.parseModule(it.evadid.vm.conversion.javacode.JavaFrontend.module, source)))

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

  test("text comparisons become the shared operators") {
    assertEquals(applied(TextComparisonsToOperators, "b = s.equals(t);"), "JavaAssignment(JavaName(b) JavaBinary(JavaName(s) Equal JavaName(t)))")
    assertEquals(applied(TextComparisonsToOperators, "b = !s.equals(t);"), "JavaAssignment(JavaName(b) JavaBinary(JavaName(s) NotEqual JavaName(t)))")
    assertEquals(applied(TextComparisonsToOperators, "b = s.isEmpty();"),
      "JavaAssignment(JavaName(b) JavaBinary(JavaName(s) Equal JavaLiteral(Text \"\")))")
    assert(applied(TextComparisonsToOperators, "b = !(s == t);").contains("JavaUnary(Not JavaParenthesized("), "a written negation stays")
  }
}
