package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.{ProgramPart, RawProgram, StructureDefinition, StructureType}
import munit.FunSuite

class JavaProgramParserSpec extends FunSuite {
  private def unit(text: String) = JavaProgramParser.parseModule(it.evadid.vm.conversion.javacode.JavaFrontend.module, text)

  test("a class reads into typed nodes with spans of the source") {
    val text = "public class Main {\n  static int count = 0;\n  public static void main(String[] args) {\n    count += 2;\n    forward(count);\n  }\n}"
    val owner = unit(text).statements.collect { case value: JavaClassDef[?] => value }.head
    assertEquals(owner.name, "Main")
    assertEquals(owner.modifiers, Vector(JavaModifier.Public))
    val Seq(field: JavaVariableDeclaration[?], main: JavaMethodDef[?]) = owner.members: @unchecked
    assertEquals(field.span.text(text), "static int count = 0;")
    assertEquals(field.javaType, JavaType.Primitive.Int)
    assertEquals(main.parameters.map(_.javaType), Vector(JavaType.ArrayOf(JavaType.Text)))
    assertEquals(main.span.startLine, 3)
    val Seq(update: JavaCompoundAssignment, call: JavaExpressionStatement[?]) = main.statements: @unchecked
    assertEquals(update.operator, JavaBinaryOperator.Plus)
    assertEquals(update.span.text(text), "count += 2;")
    call.expression match {
      case call @ JavaMethodCall(_, None, "forward", Vector(JavaName(_, "count")), _, _) => assertEquals(call.span.text(text), "forward(count)")
      case other => fail(s"unexpected $other")
    }
  }

  test("calls on members, operators and literals keep their structure") {
    val Vector(JavaExpressionStatement(_, call)) = unit("System.out.println(1 + 2.5 * x);").statements: @unchecked
    call match {
      case JavaMethodCall(_, Some(JavaFieldAccess(_, JavaName(_, "System"), "out")), "println",
        Vector(JavaBinary(_, JavaLiteral(_, JavaLiteralKind.Integer, "1"), JavaBinaryOperator.Plus,
          JavaBinary(_, JavaLiteral(_, JavaLiteralKind.Decimal, "2.5"), JavaBinaryOperator.Times, JavaName(_, "x")))), _, _) =>
      case other => fail(s"unexpected $other")
    }
  }

  test("any text is read: unreadable parts stay in the tree with their positions, valid Java as its own nodes") {
    val text = "int x = ;\n}\nassert x > 0;\ninterface Shape {}"
    val statements = unit(text).statements
    assertEquals(statements.map(_.getClass.getSimpleName), Vector("JavaUnparsable", "JavaUnparsable", "JavaAssert", "JavaClassDef"))
    assertEquals(statements(2).span.text(text), "assert x > 0;")
    assertEquals(statements(3).asInstanceOf[JavaClassDef[?]].kind, JavaTypeKind.Interface)
  }

  test("the tree holds Java without a shared form as written: declarations") {
    val Vector(shape: JavaClassDef[?]) = unit("interface Shape extends Named<T>, Sized { double area(); default int sides() { return 0; } }").statements: @unchecked
    assertEquals(shape.extendsTypes, Vector(JavaType.Generic(None, "Named", Vector(JavaType.Named("T"))), JavaType.Named("Sized")))
    val Seq(area: JavaMethodDef[?], sides: JavaMethodDef[?]) = shape.members: @unchecked
    assertEquals((area.body, sides.modifiers), (None, Vector(JavaModifier.Default)))
    val Vector(fields: JavaVariableDeclarations[?]) = unit("private int a, b[] = {2};").statements: @unchecked
    assertEquals(fields.declarations.map(field => (field.name, field.modifiers, field.bracketsAfterName)),
      Vector(("a", Vector(JavaModifier.Private), 0), ("b", Vector(JavaModifier.Private), 1)))
    val Vector(method: JavaMethodDef[?]) = unit("@Override public <T extends Comparable<T>> void f(final String... rest) throws IOException { }").statements: @unchecked
    assertEquals(method.annotations.map(_.name), Vector("Override"))
    assertEquals(method.typeParameters, Vector(JavaTypeParameter("T", Vector(JavaType.Generic(None, "Comparable", Vector(JavaType.Named("T")))))))
    assertEquals(method.throws, Vector(JavaType.Named("IOException")))
    assertEquals(method.parameters.map(parameter => (parameter.varargs, parameter.modifiers)), Vector((true, Vector(JavaModifier.Final))))
    val Vector(color: JavaClassDef[?]) = unit("enum Color { RED(1), GREEN { }; int code; }").statements: @unchecked
    assertEquals((color.kind, color.constants.map(_.name), color.members.size), (JavaTypeKind.Enum, Vector("RED", "GREEN"), 1))
    val Vector(point: JavaClassDef[?]) = unit("record Point<T>(int x, T y) implements Shape { }").statements: @unchecked
    assertEquals((point.kind, point.components.map(_.name), point.typeParameters.map(_.name)), (JavaTypeKind.Record, Vector("x", "y"), Vector("T")))
  }

  test("the tree holds Java without a shared form as written: statements and expressions") {
    val Vector(method: JavaMethodDef[?]) = unit("void f() { outer: for (;;) { break outer; } synchronized (lock) { } static { } assert x : \"m\"; " +
      "try (Reader r = open()) { } catch (A | B e) { } if (o instanceof Point(int x, var y)) { } " +
      "Object c = String.class; Object t = Outer.this; super.f(); var e = Collections.<String>emptyList(); " +
      "Runnable r = new Runnable() { public void run() { } }; long big = 9007199254740993L; }").statements: @unchecked
    val kinds = method.statements.map(_.getClass.getSimpleName)
    assertEquals(kinds.take(6), Vector("JavaLabeled", "JavaSynchronized", "JavaBlockStatement", "JavaAssert", "JavaTry", "JavaIf"))
    val JavaTry(_, _, Vector(clause), _, Vector(resource: JavaVariableDeclaration[?])) = method.statements(4): @unchecked
    assertEquals((resource.name, clause.otherTypes), ("r", Vector(JavaType.Named("B"))))
    val expressions = method.subtree.toVector
    assert(expressions.exists { case JavaInstanceOf(_, _, JavaRecordPattern(_, JavaType.Named("Point"), Vector(_, _))) => true; case _ => false })
    assert(expressions.exists(_.isInstanceOf[JavaClassLiteral[?]]) && expressions.exists(_.isInstanceOf[JavaQualifiedThis[?]]))
    assert(expressions.exists { case call: JavaMethodCall[?] => call.receiver.exists(_.isInstanceOf[JavaSuper[?]]); case _ => false })
    assert(expressions.exists { case call: JavaMethodCall[?] => call.typeArguments == Vector(JavaType.Text); case _ => false })
    assert(expressions.exists { case JavaNew(_, _, _, Some(_)) => true; case _ => false })
    assert(expressions.exists { case JavaLiteral(_, JavaLiteralKind.OutOfRange, "9007199254740993L") => true; case _ => false })
    assert(!expressions.exists(_.isInstanceOf[JavaUnparsable[?]]), expressions.collect { case node: JavaUnparsable[?] => node }.toString)
  }

  test("a program reads each module, warns about unreadable code and edits a definition's text") {
    val raw = RawProgram(AppLanguage.Java, classDefinitions = Vector("class A {\n  void run() {\n    go(;\n  }\n}", "class B {\n  int f() { return 1; }\n}"))
    val parsed = JavaProgramParser.parseProgram(raw)
    assertEquals(parsed.program.classDefinitions.size, 2)
    val result = JavaProgramParser.parseProgramStep(raw)
    assertEquals(result.warnings.flatMap(_.diagnostics).flatMap(_.location).map(_.module), Vector(Some(it.evadid.vm.conversion.project.ModuleId("ClassDefinition/0"))))
    val changed = parsed.updateDefinition(Seq(StructureDefinition(StructureType.Class, "B")), StructureDefinition(StructureType.Function, "f"),
      "int f() { return 2; }")
    assertEquals(changed.map(_.classDefinitions(1)), Right("class B {\n  int f() { return 2; }\n}"))
    val removed = parsed.removeDefinition(Seq(StructureDefinition(StructureType.Class, "B")), StructureDefinition(StructureType.Function, "f"))
    assertEquals(removed.map(_.classDefinitions(1)), Right("class B {\n}"))
  }

  test("unchanged modules are read once") {
    val text = "class Cached { }"
    assert(JavaProgramParser.parseModuleStep((it.evadid.vm.conversion.javacode.JavaFrontend.module, text)).toOption.get eq
      JavaProgramParser.parseModuleStep((it.evadid.vm.conversion.javacode.JavaFrontend.module, text)).toOption.get)
  }
}
