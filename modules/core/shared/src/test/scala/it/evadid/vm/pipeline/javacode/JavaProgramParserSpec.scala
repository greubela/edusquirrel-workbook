package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.pipeline.ast.{ProgramPart, RawProgram, StructureDefinition, StructureType}
import munit.FunSuite

class JavaProgramParserSpec extends FunSuite {
  private def unit(text: String) = JavaProgramParser.parseModule(ProgramPart.ClassDefinition, text)

  test("a class reads into typed nodes with spans of the source") {
    val text = "public class Main {\n  static int count = 0;\n  public static void main(String[] args) {\n    count += 2;\n    forward(count);\n  }\n}"
    val owner = unit(text).statements.collect { case value: JavaClassDef => value }.head
    assertEquals(owner.name, "Main")
    assertEquals(owner.modifiers, Vector(JavaModifier.Public))
    val Seq(field: JavaVariableDeclaration, main: JavaMethodDef) = owner.members: @unchecked
    assertEquals(field.span.text(text), "static int count = 0;")
    assertEquals(field.javaType, JavaType.Primitive.Int)
    assertEquals(main.parameters.map(_.javaType), Vector(JavaType.ArrayOf(JavaType.Text)))
    assertEquals(main.span.startLine, 3)
    val Seq(update: JavaAssignment, call: JavaExpressionStatement) = main.body.statements: @unchecked
    assertEquals(update.operator, Some(JavaBinaryOperator.Plus))
    assertEquals(update.span.text(text), "count += 2;")
    call.expression match {
      case JavaMethodCall(span, None, "forward", Vector(JavaName(_, "count")), _) => assertEquals(span.text(text), "forward(count)")
      case other => fail(s"unexpected $other")
    }
  }

  test("calls on members, operators and literals keep their structure") {
    val Vector(JavaExpressionStatement(_, call)) = unit("System.out.println(1 + 2.5 * x);").statements: @unchecked
    call match {
      case JavaMethodCall(_, Some(JavaFieldAccess(_, JavaName(_, "System"), "out")), "println",
        Vector(JavaBinary(_, JavaLiteral(_, JavaLiteralKind.Integer, "1"), JavaBinaryOperator.Plus,
          JavaBinary(_, JavaLiteral(_, JavaLiteralKind.Decimal, "2.5"), JavaBinaryOperator.Times, JavaName(_, "x")))), _) =>
      case other => fail(s"unexpected $other")
    }
  }

  test("any text is read: unreadable parts and unsupported Java stay in the tree with their positions") {
    val text = "int x = ;\n}\nassert x > 0;\ninterface Shape {}"
    val statements = unit(text).statements
    assertEquals(statements.map(_.getClass.getSimpleName), Vector("JavaUnparsable", "JavaUnparsable", "JavaUnsupportedStatement", "JavaUnsupportedStatement"))
    assertEquals(statements(2).span.text(text), "assert x > 0;")
    assertEquals(statements(3).asInstanceOf[JavaUnsupportedStatement].reason, "Interfaces are not supported.")
  }

  test("unsupported declarations keep an outline of what they declare") {
    def outline(text: String) = unit(text).statements.collect { case JavaUnsupportedStatement(_, _, Some(found)) => found }
    val Vector(JavaDeclarationOutline.TypeDeclaration("interface", "Shape", _, Vector("Named<T>"), _, Vector(member))) =
      outline("interface Shape extends Named<T> { double area(); }"): @unchecked
    assertEquals(member.asInstanceOf[JavaUnsupportedStatement].outline,
      Some(JavaDeclarationOutline.Method("area", Vector.empty, Some("double"), Vector.empty, hasBody = false)))
    assertEquals(outline("private int a, b = 2;"), Vector(JavaDeclarationOutline.Fields(Vector(JavaModifier.Private), "int", Vector("a", "b"))))
    assertEquals(outline("void f(String... rest) { }"), Vector(JavaDeclarationOutline.Method("f", Vector.empty, Some("void"),
      Vector(JavaDeclarationOutline.Parameter("rest", "String...")), hasBody = true)))
    val Vector(JavaDeclarationOutline.Annotated(_: JavaMethodDef)) = outline("@Override public String toString() { return \"\"; }"): @unchecked
  }

  test("a program reads each module, warns about unreadable code and edits a definition's text") {
    val raw = RawProgram(AppLanguage.Java, classDefinitions = Vector("class A {\n  void run() {\n    go(;\n  }\n}", "class B {\n  int f() { return 1; }\n}"))
    val parsed = JavaProgramParser.parseProgram(raw)
    assertEquals(parsed.program.classDefinitions.size, 2)
    val result = JavaProgramParser.parseProgramStep(raw)
    assertEquals(result.warnings.flatMap(_.diagnostics).flatMap(_.location).map(_.module), Vector("ClassDefinition:0"))
    val changed = parsed.updateDefinition(Seq(StructureDefinition(StructureType.Class, "B")), StructureDefinition(StructureType.Function, "f"),
      "int f() { return 2; }")
    assertEquals(changed.map(_.classDefinitions(1)), Right("class B {\n  int f() { return 2; }\n}"))
    val removed = parsed.removeDefinition(Seq(StructureDefinition(StructureType.Class, "B")), StructureDefinition(StructureType.Function, "f"))
    assertEquals(removed.map(_.classDefinitions(1)), Right("class B {\n}"))
  }

  test("unchanged modules are read once") {
    val text = "class Cached { }"
    assert(JavaProgramParser.parseModuleStep((ProgramPart.ClassDefinition, text)).toOption.get eq
      JavaProgramParser.parseModuleStep((ProgramPart.ClassDefinition, text)).toOption.get)
  }
}
