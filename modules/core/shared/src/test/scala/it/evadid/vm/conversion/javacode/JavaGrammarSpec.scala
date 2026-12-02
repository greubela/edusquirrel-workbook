package it.evadid.vm.conversion.javacode

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.{GenericAstElement, ProgramPart}
import munit.FunSuite

class JavaGrammarSpec extends FunSuite {
  private def unit(source: String): JavaCompilationUnit[?] = JavaProgramParser.parseModule(it.evadid.vm.conversion.javacode.JavaFrontend.module, source)

  private def elements(source: String): Vector[JavaAstElement[?]] = unit(source).subtree.collect { case node: JavaAstElement[?] => node }.toVector

  /** Every node lies within its parent and the source, and only the root may be empty. */
  private def assertSpans(source: String): Unit = {
    val root = unit(source)
    assertEquals((root.span.start, root.span.end), (0, source.length), clue = source)
    def visit(node: JavaAstElement[?]): Unit = node.children.collect { case child: JavaAstElement[?] => child }.foreach { child =>
      assert(child.span.start >= node.span.start && child.span.end <= node.span.end, clue = (source, node, child))
      assert(child.span.start < child.span.end, clue = (source, child))
      visit(child)
    }
    visit(root)
  }

  private def texts(source: String)(accept: JavaAstElement[?] => Boolean): Vector[String] = elements(source).filter(accept).map(_.span.text(source))

  /** The tree without positions, e.g. `JavaBinary(JavaName(a) Plus JavaName(b))`. */
  private def shape(value: Any): String = value match {
    case product: Product if product.productArity == 0 => product.productPrefix
    case Some(inner) => s"Some(${shape(inner)})"
    case values: Seq[?] => values.map(shape).mkString("[", " ", "]")
    case product: Product =>
      product.productIterator.filterNot(value => value.isInstanceOf[SourceSpan] || value.isInstanceOf[it.evadid.vm.conversion.layer.Origin]).map(shape).mkString(s"${product.productPrefix}(", " ", ")")
    case other => other.toString
  }

  /** The single statement of a complete source; an expression statement is its expression. */
  private def statement(source: String): JavaAstElement[?] = {
    val parsed = unit(source)
    assert(!parsed.subtree.exists(_.isInstanceOf[JavaUnparsable[?]]), clue = source)
    assertEquals(parsed.statements.size, 1, clue = source)
    parsed.statements.head match {
      case JavaExpressionStatement(_, expression) => expression
      case other => other
    }
  }

  private def classes(source: String): Vector[JavaClassDef[?]] = unit(source).statements.collect { case owner: JavaClassDef[?] => owner }

  test("parses Java programs into typed statements") {
    val source =
      """
        |package demo.workbook;
        |import java.util.List;
        |
        |public class TurtleProgram extends BaseProgram implements Runnable {
        |  private int x = 50;
        |
        |  public void run() {
        |    if (x > 10) {
        |      turtle.forward(x + 5);
        |    } else {
        |      x = 0;
        |    }
        |  }
        |}
        |""".stripMargin
    val statements = unit(source).statements
    assertEquals(statements.count(_.isInstanceOf[JavaPackage[?]]), 1)
    assertEquals(statements.count(_.isInstanceOf[JavaImport[?]]), 1)
    val owner = classes(source).head
    assertEquals(owner.name, "TurtleProgram")
    assertEquals(owner.extendsTypes, Vector(JavaType.Named("BaseProgram")))
    assertEquals(owner.implementsTypes, Vector(JavaType.Named("Runnable")))
    assertEquals(owner.members.count(_.isInstanceOf[JavaVariableDeclaration[?]]), 1)
    val method = owner.members.collectFirst { case method: JavaMethodDef[?] => method }.get
    assertEquals(method.name, "run")
    assert(method.statements.exists(_.isInstanceOf[JavaIf[?]]))
  }

  test("parses list and array types") {
    val declarations = unit("List<String> names; int[] scores; ArrayList<> items;").statements.collect { case value: JavaVariableDeclaration[?] => value.javaType }
    assertEquals(declarations, Vector(JavaType.ListOf("List", Some(JavaType.Text)), JavaType.ArrayOf(JavaType.Primitive.Int),
      JavaType.ListOf("ArrayList", None)))
  }

  test("adjacent identifiers are not split into a type and a declaration name") {
    for source <- Seq("intvalue;", "doublelength;", "booleanflag;", "void draw(intvalue) {}") do
      assert(!elements(source).exists(_.isInstanceOf[JavaVariableDeclaration[?]]), clue = source)
  }

  test("parses for, while, try/catch/finally and assignments") {
    val source = "class Example { void run() { for (int i = 0; i < 3; i = i + 1) { total += i; } while (total < 10) { total = total + 1; } " +
      "try { risky(); } catch (Exception ex) { throw ex; } finally { cleanup(); } } }"
    val method = classes(source).head.members.collectFirst { case method: JavaMethodDef[?] => method }.get
    assertEquals(method.statements.map(_.getClass.getSimpleName), Vector("JavaFor", "JavaWhile", "JavaTry"))
  }

  test("parses binary operators and compound assignments into their operators") {
    for operator <- Seq("+", "-", "*", "/", "%", "<", ">", "<=", ">=", "==", "!=", "&&", "||", "<<", ">>", ">>>", "&", "|", "^") do
      assertEquals(shape(statement(s"a $operator b;")), s"JavaBinary(JavaName(a) ${JavaBinaryOperator.bySymbol(operator)} JavaName(b))")
    for operator <- Seq("+=", "-=", "*=", "/=", "%=", "<<=", ">>=", ">>>=", "&=", "|=", "^=") do
      assertEquals(shape(statement(s"a $operator b;")), s"JavaCompoundAssignment(JavaName(a) ${JavaBinaryOperator.ofAssignment(operator).get} JavaName(b))")
    assert(unit("a -> b;").statements.exists(_.isInstanceOf[JavaUnparsable[?]]))
  }

  test("preserves operator precedence, parentheses and associativity") {
    assertEquals(shape(statement("a + b * c;")), "JavaBinary(JavaName(a) Plus JavaBinary(JavaName(b) Times JavaName(c)))")
    assertEquals(shape(statement("(a + b) * c;")), "JavaBinary(JavaParenthesized(JavaBinary(JavaName(a) Plus JavaName(b))) Times JavaName(c))")
    assertEquals(shape(statement("a - b - c;")), "JavaBinary(JavaBinary(JavaName(a) Minus JavaName(b)) Minus JavaName(c))")
    assertEquals(shape(statement("a || b && c;")), "JavaBinary(JavaName(a) Or JavaBinary(JavaName(b) And JavaName(c)))")
    assertEquals(shape(statement("a = b = c;")), "JavaAssignment(JavaName(a) JavaAssignmentExpression(JavaName(b) JavaName(c)))")
    assertEquals(shape(statement("a = b == c;")), "JavaAssignment(JavaName(a) JavaBinary(JavaName(b) Equal JavaName(c)))")
  }

  test("parses consecutive unary operators and updates without losing their order") {
    for source <- Seq("+ +i;", "+/* separate tokens */+i;") do
      assertEquals(shape(statement(source)), "JavaUnary(Plus JavaUnary(Plus JavaName(i)))")
    assertEquals(shape(statement("!!ready;")), "JavaUnary(Not JavaUnary(Not JavaName(ready)))")
    assertEquals(shape(statement("a+-b;")), "JavaBinary(JavaName(a) Plus JavaUnary(Negate JavaName(b)))")
    for (source, increment, prefix) <- Seq(("++i;", true, true), ("--i;", false, true), ("i++;", true, false), ("i--;", false, false)) do
      assertEquals(shape(statement(source)), s"JavaUpdate(JavaName(i) $increment $prefix)")
    assertEquals(shape(statement("a+++b;")), "JavaBinary(JavaUpdate(JavaName(a) true false) Plus JavaName(b))")
    assertEquals(shape(statement("-i++;")), "JavaUnary(Negate JavaUpdate(JavaName(i) true false))")
    val loop = statement("for (i++, --i; i < 3; i++, --i) {}").asInstanceOf[JavaFor[?]]
    assertEquals(loop.update.map(shape), Vector("JavaUpdate(JavaName(i) true false)", "JavaUpdate(JavaName(i) false true)"))
    assertEquals(loop.init.size, 2)
  }

  test("calls, members, subscripts and parentheses keep their structure") {
    assertEquals(shape(statement("move();")), "JavaMethodCall(None move [] [])")
    assert(statement("(move());").isInstanceOf[JavaParenthesized[?]])
    assertEquals(shape(statement("(Turtle).forward(40);")),
      "JavaMethodCall(Some(JavaParenthesized(JavaName(Turtle))) forward [JavaLiteral(Integer 40)] [])")
    assertEquals(shape(statement("(move)(40);")), "JavaCallOnValue(JavaParenthesized(JavaName(move)) [JavaLiteral(Integer 40)])")
    assertEquals(shape(statement("factory().create(1).items[0];")),
      "JavaSubscript(JavaFieldAccess(JavaMethodCall(Some(JavaMethodCall(None factory [] [])) create [JavaLiteral(Integer 1)] []) items) JavaLiteral(Integer 0))")
    assert(statement("-2147483648;").asInstanceOf[JavaUnary[?]].operand.isInstanceOf[JavaLiteral[?]])
    assert(statement("-(2147483648);").asInstanceOf[JavaUnary[?]].operand.isInstanceOf[JavaParenthesized[?]])
  }

  test("single statement bodies read like explicit blocks") {
    Vector(
      "if (ready) return; else move();" -> "if (ready) { return; } else { move(); }",
      "if (a) if (b) move(1); else move(2);" -> "if (a) { if (b) { move(1); } else { move(2); } }",
      "while (n > 0) n--;" -> "while (n > 0) { n--; }",
      "for (int i = 0; i < 3; i++) move(i);" -> "for (int i = 0; i < 3; i++) { move(i); }",
      "if (ready); else move();" -> "if (ready) {;} else { move(); }"
    ).foreach { (single, braced) =>
      assertEquals(shape(statement(single)), shape(statement(braced)), clue = single)
      assertSpans(single)
    }
  }

  test("every node of any text is located, unreadable parts included") {
    Vector("", " \r\n// only a comment at EOF", "/* unfinished",
      "package demo; import java.util.List; class C { int x = 1; void run(int n) { return; } }",
      "int x = 0; x += 1; call(x); factory().create(1).items[0];",
      "if (ready) {} else if (waiting) {} else {} for (;;) {}",
      "try { risky(); } catch (Exception ex) { throw ex; } finally { cleanup(); }",
      "a << b; after();", "int x <<= 1; x = 2;", "Turtle.forward(; after();",
      "class C { void run() { unknown ???; int x = 1; } }", "\r\n}", "class C {").foreach(assertSpans)
  }

  test("equal statements keep their own spans; unreadable text is located") {
    val source = "int n = 1; /* int n = 1; */ int n = 1; int n <<= 2;"
    assertSpans(source)
    val second = source.indexOf("int n = 1;", source.indexOf("*/") + 2)
    assertEquals(elements(source).collect { case value: JavaVariableDeclaration[?] => value.span.start }, Vector(0, second))
    assertEquals(texts(source)(_.isInstanceOf[JavaUnparsable[?]]), Vector("int n <<= 2;"))
  }

  test("positions count lines over CRLF, CR and LF and characters in UTF-16") {
    val source = " \t/* 😀 */\r\nint x = 1;\rint y = 2;\n"
    assertSpans(source)
    val declarations = elements(source).collect { case value: JavaVariableDeclaration[?] => value.span }
    assertEquals(declarations.map(_.startLine), Vector(2, 3))
    assertEquals(declarations.map(_.start), Vector(source.indexOf("int x"), source.indexOf("int y")))
    Vector("", "// comment at EOF", "/* comment */\r\n\t").foreach(text => assert(unit(text).statements.forall(_.isInstanceOf[JavaComment[?]]), clue = text))
  }

  test("intermediate nodes have the spans of their own text") {
    val source = "int x = a - b - c; int y = a + b * c; boolean z = a < b && c != d;"
    assertEquals(texts(source) { case JavaBinary(_, _, JavaBinaryOperator.Minus, _) => true; case _ => false }, Vector("a - b - c", "a - b"))
    assertEquals(texts(source) { case JavaBinary(_, _, JavaBinaryOperator.Plus | JavaBinaryOperator.Times, _) => true; case _ => false },
      Vector("a + b * c", "b * c"))
    val updates = "int value = ++i + i--; Object item = factory().create(1).items[0]; Turtle.forward(value); data[i++] += 2;"
    assertEquals(texts(updates)(_.isInstanceOf[JavaUpdate[?]]), Vector("++i", "i--", "i++"))
    assertEquals(texts(updates) { case JavaFieldAccess(_, _, "items") => true; case _ => false }, Vector("factory().create(1).items"))
    assertEquals(elements(updates).collect { case call: JavaMethodCall[?] if call.name == "forward" => call.calleeSpan.text(updates) }, Vector("Turtle.forward"))
    assertEquals(texts(updates)(_.isInstanceOf[JavaSubscript[?]]), Vector("factory().create(1).items[0]", "data[i++]"))
  }

  test("an unbraced else-if is a block of that one if, with its span") {
    val source = "class C { static void draw(int size, double scale) { for (int i = 0; i < size; i++, --size) { if (i > 0) {} else if (size > 0) { ; } } } }"
    assertSpans(source)
    assertEquals(texts(source) { case value: JavaVariableDeclaration[?] => true; case _ => false }, Vector("int size", "double scale", "int i = 0"))
    val outer = elements(source).collectFirst { case branch: JavaIf[?] => branch }.get
    assertEquals(outer.elseBlock.map(_.span.text(source)), Some("if (size > 0) { ; }"))
  }

  test("strings and comments are no code") {
    val source = "/* forward(1); 😀 */ String text = \"forward(1); 😀\";\r\nforward(1);"
    val calls = elements(source).collect { case call: JavaMethodCall[?] => call }
    assertEquals(calls.map(call => (call.span.start, call.span.startLine)), Vector((source.lastIndexOf("forward(1)"), 2)))
    assertEquals(texts(source) { case JavaLiteral(_, JavaLiteralKind.Text, _) => true; case _ => false }, Vector("\"forward(1); 😀\""))
  }
}
