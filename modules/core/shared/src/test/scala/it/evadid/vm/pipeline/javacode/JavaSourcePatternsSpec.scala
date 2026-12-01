package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{Program, ProgramPart}
import munit.FunSuite

class JavaSourcePatternsSpec extends FunSuite {
  private def program(source: String) = Program(Java, classDefinitions = Vector(JavaProgramParser.parseModule(ProgramPart.ClassDefinition, source)))

  /** The single statement after `pattern`, without positions. */
  private def applied(pattern: JavaTreePattern, source: String): String =
    shape(pattern.applyTo(program(source))._1.classDefinitions.head.statements.head)

  private def shape(value: Any): String = value match {
    case product: Product if product.productArity == 0 => product.productPrefix
    case Some(inner) => s"Some(${shape(inner)})"
    case values: Seq[?] => values.map(shape).mkString("[", " ", "]")
    case product: Product =>
      product.productIterator.filterNot(_.isInstanceOf[SourceSpan]).map(shape).mkString(s"${product.productPrefix}(", " ", ")")
    case other => other.toString
  }

  test("compound assignments expand, except division and remainder") {
    assertEquals(applied(ExpandCompoundAssignments, "x += 2;"),
      "JavaAssignment(JavaName(x) None JavaBinary(JavaName(x) Plus JavaLiteral(Integer 2)))")
    assertEquals(applied(ExpandCompoundAssignments, "x /= 2;"), "JavaAssignment(JavaName(x) Some(Divide) JavaLiteral(Integer 2))")
  }

  test("increments as statements and loop updates become assignments; others stay") {
    assertEquals(applied(ExpandIncrements, "i++;"), "JavaAssignment(JavaName(i) None JavaBinary(JavaName(i) Plus JavaLiteral(Integer 1)))")
    val loop = ExpandIncrements.applyTo(program("for (int i = 0; i < 3; i--) {}"))._1.classDefinitions.head.statements.head.asInstanceOf[JavaFor]
    assertEquals(loop.update.map(shape), Vector("JavaAssignmentExpression(JavaName(i) None JavaBinary(JavaName(i) Minus JavaLiteral(Integer 1)))"))
    assert(applied(ExpandIncrements, "x = a[i++];").contains("JavaUpdate"))
  }

  test("text comparisons become the shared operators") {
    assertEquals(applied(TextComparisonsToOperators, "b = s.equals(t);"), "JavaAssignment(JavaName(b) None JavaBinary(JavaName(s) Equal JavaName(t)))")
    assertEquals(applied(TextComparisonsToOperators, "b = !s.equals(t);"), "JavaAssignment(JavaName(b) None JavaBinary(JavaName(s) NotEqual JavaName(t)))")
    assertEquals(applied(TextComparisonsToOperators, "b = s.isEmpty();"),
      "JavaAssignment(JavaName(b) None JavaBinary(JavaName(s) Equal JavaLiteral(Text \"\")))")
    assert(applied(TextComparisonsToOperators, "b = !(s == t);").contains("JavaUnary(Not JavaParenthesized"), "a written negation stays")
  }
}
