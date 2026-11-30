package it.evadid.vm.parsing.java.clean

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage


import it.evadid.vm.parsing.java.clean.model.JavaAST.*
import it.evadid.vm.parsing.java.clean.model.{JavaAST, JavaType}
import munit.FunSuite

class JavaParserTest extends FunSuite {
  private def located(source: String): JavaSourceMap =
    SourceParsing.parse(source, SourceLanguage.Java).syntax.fold(error => fail(error.toString), _.sourceMap)

  private def sourceNodes(map: JavaSourceMap): Vector[(Vector[Int], JavaSourceMap.Node[JavaAST])] = {
    def visit(path: Vector[Int], node: JavaSourceMap.Node[JavaAST]): Vector[(Vector[Int], JavaSourceMap.Node[JavaAST])] =
      (path -> node) +: node.children.zipWithIndex.flatMap { (child, index) => visit(path :+ index, child) }
    visit(Vector.empty, map.root)
  }

  private def assertSourceTree(map: JavaSourceMap): Unit = {
    assertEquals(map.root.range, JavaSourceMap.SourceRange(0, map.source.length))
    assertEquals(map.program, map.root.value)
    sourceNodes(map).foreach { (path, node) =>
      assert(node.range.start >= 0 && node.range.end <= map.source.length, clue = path)
      assert(node.range.start <= node.range.end, clue = path)
      if path.nonEmpty then assert(node.range.start < node.range.end, clue = path)
      assertEquals(node.children.map(_.value), node.value.getChildren().map(_.asInstanceOf[JavaAST]).toVector, clue = path)
      assertEquals(map.at(path), Some(node), clue = path)
      assertEquals(map.text(path), Some(map.source.substring(node.range.start, node.range.end)), clue = path)
      assertEquals(map.at(path :+ node.children.size), None, clue = path)
      node.children.foreach { child =>
        assert(child.range.start >= node.range.start && child.range.end <= node.range.end, clue = path)
      }
      node.value match {
        case _: StatementWithLineNumber => assertEquals(node.children.head.range, node.range, clue = path)
        case _ => ()
      }
    }
    assertEquals(map.at(Vector(-1)), None)
    assertEquals(map.position(-1), None)
    assertEquals(map.position(map.source.length + 1), None)
  }

  private def sourceTexts(map: JavaSourceMap)(accept: JavaAST => Boolean): Vector[String] =
    sourceNodes(map).collect { case (path, node) if accept(node.value) => map.text(path).get }

  private def unsupportedStatements(program: JavaProgram): Set[String] =
    program.traversePreOrderWithListener {
      case statement: JavaUnparsableStatement => Some(statement.source)
      case _ => None
    }.flatten

  private def completeProgram(source: String): JavaProgram = {
    val program = SourceParsing.parse(source, SourceLanguage.Java).syntax.map(_.program).fold(error => fail(error.message), identity)
    assertEquals(unsupportedStatements(program), Set.empty[String], clue = source)
    program
  }

  private def statement(source: String): JavaStatement = {
    val statements = completeProgram(source).statements
    assertEquals(statements.size, 1, clue = source)
    statements.head.statement
  }

  private def turtleSource(body: String): String =
    s"""class SquareProgram {
       |  static void square(int sideLength) {
       |    $body
       |  }
       |  public static void main(String[] args) { square(40); }
       |}
       |""".stripMargin

  private def turtleClass(members: String, header: String = "class Drawing"): String =
    s"$header { $members }"

  private val mainMethod = "public static void main(String[] args) {}"

  private def semanticSource(body: String): String =
    turtleClass(s"static void run(int distance, boolean flag) { $body } $mainMethod")

  test("Java AST nodes expose child nodes for traversal") {
    val target = JavaTarget("values", sliceExpr = Some(JavaLiteral("0", JavaType.JAVA_INTEGER)))
    val assignment = JavaAssignment(
      target,
      JavaOperationBinary(JavaLiteral("1", JavaType.JAVA_INTEGER), "+", JavaLiteral("2", JavaType.JAVA_INTEGER))
    )
    assertEquals(assignment.getChildren(), Seq(target, assignment.value), "assignment children")

    val method = JavaMethodDef(
      name = "run",
      modifiers = Seq("public"),
      returnType = Some(JavaType.JAVA_UNPARSABLE_TYPE("void")),
      parameters = Seq(JavaVariableDeclaration("count", JavaType.JAVA_INTEGER, None)),
      body = JavaExecutionBlock(Seq(assignment))
    )
    assertEquals(method.getChildren(), method.parameters ++ Seq(method.body), "method children")

    val tryStatement = JavaTryStatement(
      body = JavaExecutionBlock(Seq(JavaFunctionCall(JavaTarget("risky"), Seq.empty))),
      catches = Seq(
        JavaCatchClause(
          JavaVariableDeclaration("ex", JavaType.JAVA_UNPARSABLE_TYPE("Exception"), None),
          JavaExecutionBlock(Seq(JavaThrowStatement(JavaTarget("ex"))))
        )
      ),
      finallyBlock = Some(JavaExecutionBlock(Seq(JavaFunctionCall(JavaTarget("cleanup"), Seq.empty))))
    )
    assertEquals(
      tryStatement.getChildren(),
      Seq(tryStatement.body) ++ tryStatement.catches ++ tryStatement.finallyBlock.toList,
      "try children"
    )
  }

  test("parses Java programs into clean AST statements") {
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

    val program = completeProgram(source)
    assert(program.statements.collect { case StatementWithLineNumber(_: JavaPackageStatement, _) => 1 }.size == 1)
    assert(program.statements.collect { case StatementWithLineNumber(_: JavaImportStatement, _) => 1 }.size == 1)

    val clazz = program.statements.collectFirst { case StatementWithLineNumber(c: JavaClassDef, _) => c }.get
    assert(clazz.name == "TurtleProgram")
    assert(clazz.extendsType.map(_.typenameInCode).contains("BaseProgram"))
    assert(clazz.implementsTypes.map(_.typenameInCode) == Seq("Runnable"))
    assert(clazz.body.statements.collect { case _: JavaVariableDeclaration => 1 }.size == 1)

    val method = clazz.body.statements.collectFirst { case m: JavaMethodDef => m }.get
    assert(method.name == "run")
    assert(method.body.statements.exists(_.isInstanceOf[JavaIfStatement]))
  }
  test("parses Java list and array types") {
    val parsed = SourceParsing.parse("List<String> names; int[] scores;", SourceLanguage.Java).syntax.map(_.program)
    assert(parsed.isRight, parsed.left.toOption.getOrElse(""))

    val declarations = parsed.toOption.get.statements.map(_.statement).collect { case declaration: JavaVariableDeclaration => declaration }
    assertEquals(declarations.map(_.javaType.typenameInCode), Seq("List<String>", "int[]"))
    assert(declarations.head.javaType.isInstanceOf[JavaType[?]], "expected List type to be a JavaType")
  }


  test("adjacent identifiers are not split into a type and a declaration name") {
    for source <- Seq("intvalue;", "doublelength;", "booleanflag;", "void draw(intvalue) {}") do
      SourceParsing.parse(source, SourceLanguage.Java).syntax.map(_.program).toOption.foreach { program =>
        assert(!sourceNodes(located(source)).exists { (_, node) =>
          node.value.isInstanceOf[JavaVariableDeclaration]
        }, clue = program)
      }
  }
  test("parses for, while, try/catch/finally, and assignments") {
    val source =
      """
        |class Example {
        |  void run() {
        |    for (int i = 0; i < 3; i = i + 1) {
        |      total += i;
        |    }
        |    while (total < 10) {
        |      total = total + 1;
        |    }
        |    try {
        |      risky();
        |    } catch (Exception ex) {
        |      throw ex;
        |    } finally {
        |      cleanup();
        |    }
        |  }
        |}
        |""".stripMargin

    val method = completeProgram(source).statements.collectFirst { case StatementWithLineNumber(c: JavaClassDef, _) => c }
      .flatMap(_.body.statements.collectFirst { case m: JavaMethodDef => m }).get

    assert(method.body.statements.exists(_.isInstanceOf[JavaForStatement]))
    assert(method.body.statements.exists(_.isInstanceOf[JavaWhileStatement]))
    assert(method.body.statements.exists(_.isInstanceOf[JavaTryStatement]))
  }

  test("parses binary and augmented assignment operators") {
    for op <- Seq("+", "-", "*", "/", "%", "<", ">", "<=", ">=", "==", "!=", "&&", "||") do
      assertEquals(statement(s"a $op b;"), JavaOperationBinary(JavaTarget("a"), op, JavaTarget("b")))
    for op <- Seq("+=", "-=", "*=", "/=", "%=") do
      assertEquals(statement(s"a $op b;"), JavaAugAssignment(JavaTarget("a"), op, JavaTarget("b")))
  }

  test("preserves operator precedence, parentheses and associativity") {
    val a = JavaTarget("a")
    val b = JavaTarget("b")
    val c = JavaTarget("c")
    assertEquals(statement("a + b * c;"), JavaOperationBinary(a, "+", JavaOperationBinary(b, "*", c)))
    assertEquals(statement("(a + b) * c;"), JavaOperationBinary(JavaParenthesizedExpression(JavaOperationBinary(a, "+", b)), "*", c))
    assertEquals(statement("a - b - c;"), JavaOperationBinary(JavaOperationBinary(a, "-", b), "-", c))
    assertEquals(statement("a / b / c;"), JavaOperationBinary(JavaOperationBinary(a, "/", b), "/", c))
    assertEquals(statement("a || b && c;"), JavaOperationBinary(a, "||", JavaOperationBinary(b, "&&", c)))
    assertEquals(statement("a = b = c;"), JavaAssignment(a, JavaAssignmentExpression(b, "=", c)))
    assertEquals(statement("a = b == c;"), JavaAssignment(a, JavaOperationBinary(b, "==", c)))
  }

  test("parses division inside call arguments") {
    statement("forward(5 / 2);") match {
      case JavaFunctionCall(JavaTarget("forward", _, _), Seq(JavaOperationBinary(JavaLiteral("5", leftType), "/", JavaLiteral("2", rightType)))) =>
        assertEquals(leftType.typenameInCode, "int")
        assertEquals(rightType.typenameInCode, "int")
      case other => fail(s"Expected a call with integer division, got $other")
    }
  }

  test("parses consecutive unary operators separated by whitespace or comments") {
    val i = JavaTarget("i")
    for source <- Seq("+ +i;", "+/* separate tokens */+i;") do
      assertEquals(statement(source), JavaOperationUnary("+", JavaOperationUnary("+", i)))
    assertEquals(statement("- -i;"), JavaOperationUnary("-", JavaOperationUnary("-", i)))
    assertEquals(statement("!!ready;"), JavaOperationUnary("!", JavaOperationUnary("!", JavaTarget("ready"))))
    assertEquals(statement("a+-b;"), JavaOperationBinary(JavaTarget("a"), "+", JavaOperationUnary("-", JavaTarget("b"))))
  }

  test("reads shift and bitwise operators whole instead of splitting them into shorter operators") {
    val (a, b) = (JavaTarget("a"), JavaTarget("b"))
    Seq("<<", ">>", ">>>", "&", "|", "^").foreach(operator => assertEquals(statement(s"a $operator b;"), JavaOperationBinary(a, operator, b)))
    Seq("<<=", ">>=", ">>>=", "&=", "|=", "^=").foreach(operator => assertEquals(statement(s"a $operator b;"), JavaAugAssignment(a, operator, b)))
    val lambda = SourceParsing.parse("a -> b;", SourceLanguage.Java).syntax.map(_.program)
    assert(lambda.isLeft || unsupportedStatements(lambda.toOption.get).nonEmpty)
  }

  test("parses a complete parameterized square program") {
    val source =
      """class SquareProgram {
        |  static void square(int sideLength) {
        |    for (int i = 0; i < 4; i = i + 1) {
        |      Turtle.forward(sideLength);
        |      Turtle.turnRight(90);
        |    }
        |  }
        |  public static void main(String[] args) {
        |    square(40);
        |  }
        |}
        |""".stripMargin
    val program = completeProgram(source)
    assertEquals(program.statements.size, 1)
    val clazz = program.statements.head.statement.asInstanceOf[JavaClassDef]
    assertEquals(clazz.name, "SquareProgram")
    assertEquals(clazz.body.statements.size, 2)
    val square = clazz.body.statements.head.asInstanceOf[JavaMethodDef]
    assertEquals(square.name, "square")
    assertEquals(square.modifiers, Seq("static"))
    assertEquals(square.returnType.map(_.typenameInCode), Some("void"))
    assertEquals(square.parameters.map(p => (p.name, p.javaType.typenameInCode)), Seq(("sideLength", "int")))
    assertEquals(square.body.statements.size, 1)
    val loop = square.body.statements.head.asInstanceOf[JavaForStatement]
    val init = loop.init.head.asInstanceOf[JavaVariableDeclaration]
    assertEquals(init.name, "i")
    assertEquals(init.javaType.typenameInCode, "int")
    assertEquals(init.value.map(_.asInstanceOf[JavaLiteral[?]].literalValue), Some("0"))
    loop.condition.get match {
      case JavaOperationBinary(JavaTarget("i", _, _), "<", JavaLiteral("4", _)) => ()
      case other => fail(s"Unexpected loop condition: $other")
    }
    loop.update match {
      case Seq(JavaAssignmentExpression(JavaTarget("i", _, _), "=", JavaOperationBinary(JavaTarget("i", _, _), "+", JavaLiteral("1", _)))) => ()
      case other => fail(s"Unexpected loop update: $other")
    }
    loop.bodyBlock.statements match {
      case Seq(
            JavaCallExpression(JavaAttributeAccess(JavaTarget("Turtle", _, _), "forward"), Seq(JavaTarget("sideLength", _, _))),
            JavaCallExpression(JavaAttributeAccess(JavaTarget("Turtle", _, _), "turnRight"), Seq(JavaLiteral("90", _)))
          ) => ()
      case other => fail(s"Unexpected turtle calls: $other")
    }
    val main = clazz.body.statements(1).asInstanceOf[JavaMethodDef]
    assertEquals(main.name, "main")
    assertEquals(main.modifiers, Seq("public", "static"))
    assertEquals(main.returnType.map(_.typenameInCode), Some("void"))
    assertEquals(main.parameters.map(p => (p.name, p.javaType.typenameInCode)), Seq(("args", "String[]")))
    main.body.statements match {
      case Seq(JavaFunctionCall(JavaTarget("square", _, _), Seq(JavaLiteral("40", _)))) => ()
      case other => fail(s"Unexpected main call: $other")
    }
  }

  test("parses a square with a while loop and explicit counter assignment") {
    val source =
      """class SquareProgram {
        |  static void square(int sideLength) {
        |    int i = 0;
        |    while (i < 4) {
        |      Turtle.forward(sideLength);
        |      Turtle.turnRight(90);
        |      i = i + 1;
        |    }
        |  }
        |  public static void main(String[] args) { square(40); }
        |}
        |""".stripMargin
    val clazz = completeProgram(source).statements.head.statement.asInstanceOf[JavaClassDef]
    val square = clazz.body.statements.head.asInstanceOf[JavaMethodDef]
    val loop = square.body.statements(1).asInstanceOf[JavaWhileStatement]
    loop.condition match {
      case JavaOperationBinary(JavaTarget("i", _, _), "<", JavaLiteral("4", _)) => ()
      case other => fail(s"Unexpected while condition: $other")
    }
    loop.bodyBlock.statements match {
      case Seq(
            JavaCallExpression(JavaAttributeAccess(JavaTarget("Turtle", _, _), "forward"), Seq(JavaTarget("sideLength", _, _))),
            JavaCallExpression(JavaAttributeAccess(JavaTarget("Turtle", _, _), "turnRight"), Seq(JavaLiteral("90", _))),
            JavaAssignment(JavaTarget("i", _, _), JavaOperationBinary(JavaTarget("i", _, _), "+", JavaLiteral("1", _)))
          ) => ()
      case other => fail(s"Unexpected while body: $other")
    }
  }










  test("the syntax step accepts Java the checked turtle runner refuses, within the parser input limits") {
    assert(SourceParsing.parse("long value = 40;", SourceLanguage.Java).syntax.map(_.program).isRight)
    assert(SourceParsing.parse("String value = \"hello\";", SourceLanguage.Java).syntax.map(_.program).isRight)
    assertEquals(SourceParsing.parse("/* unfinished", SourceLanguage.Java).syntax.left.map(_.message), Left("Close the block comment with */."))
  }




























  test("parentheses are syntax nodes for conversion and the checked runner alike") {
    val plain = JavaTarget("distance")
    assertEquals(statement("(distance);"), JavaParenthesizedExpression(plain))
    assertEquals(statement("(distance);"), JavaParenthesizedExpression(plain))
    assertEquals(statement("((distance));"), JavaParenthesizedExpression(JavaParenthesizedExpression(plain)))
    val grouped = statement("(distance + 1) * 2;").asInstanceOf[JavaOperationBinary]
    assertEquals(grouped.op, "*")
    assert(grouped.left.isInstanceOf[JavaParenthesizedExpression])
    assertEquals(grouped.left.getChildren().size, 1)
    assert(statement("(distance + 1) * 2;").asInstanceOf[JavaOperationBinary].left.isInstanceOf[JavaParenthesizedExpression])
  }

  test("parsing distinguishes parenthesized statement expressions and call receivers") {
    assert(statement("move();").isInstanceOf[JavaFunctionCall])
    assert(statement("(move());").isInstanceOf[JavaParenthesizedExpression])
    assert(statement("(distance = 1);").isInstanceOf[JavaParenthesizedExpression])
    val receiver = statement("(Turtle).forward(40);").asInstanceOf[JavaCallExpression]
      .callee.asInstanceOf[JavaAttributeAccess].receiver
    assertEquals(receiver, JavaParenthesizedExpression(JavaTarget("Turtle")))
    val callee = statement("(move)(40);").asInstanceOf[JavaCallExpression].callee
    assertEquals(callee, JavaParenthesizedExpression(JavaTarget("move")))
  }

  test("parsing distinguishes the direct minimum integer operand") {
    val direct = statement("-2147483648;").asInstanceOf[JavaOperationUnary]
    val grouped = statement("-(2147483648);").asInstanceOf[JavaOperationUnary]
    assert(direct.operand.isInstanceOf[JavaLiteral[?]])
    assert(grouped.operand.isInstanceOf[JavaParenthesizedExpression])
    assert(statement("(-2147483648);").isInstanceOf[JavaParenthesizedExpression])
  }








































  test("parses chained Java call, attribute, and subscript trailers") {
    val parsed = SourceParsing.parse("factory().create(1).items[0];", SourceLanguage.Java).syntax.map(_.program)
    assert(parsed.isRight, parsed.left.toOption.getOrElse(""))

    val expression = parsed.toOption.get.statements.head.statement.asInstanceOf[JavaExpression]
    val subscript = expression.asInstanceOf[JavaSubscript]
    assertEquals(subscript.indices.head.asInstanceOf[JavaLiteral[?]].literalValue, "0")

    val itemsAccess = subscript.receiver.asInstanceOf[JavaAttributeAccess]
    assertEquals(itemsAccess.name, "items")

    val createCall = itemsAccess.receiver.asInstanceOf[JavaCallExpression]
    assertEquals(createCall.arguments.head.asInstanceOf[JavaLiteral[?]].literalValue, "1")
    assert(createCall.callee.isInstanceOf[JavaAttributeAccess], "expected create call callee to be an attribute access")

    val factoryCall = createCall.callee.asInstanceOf[JavaAttributeAccess].receiver.asInstanceOf[JavaFunctionCall]
    assertEquals(factoryCall.name.name, "factory")
  }

  test("serializes Java list and array types") {
    val listType = JavaType.JAVA_LIST(JavaType.JAVA_INTEGER)
    assertEquals(listType.serializerJavaValue.serialize(List(BigInt(1), BigInt(2))), "List.of(1, 2)")
    assertEquals(listType.serializerJavaValue.deserialize("List.of(1, 2)"), List(BigInt(1), BigInt(2)))

    val arrayType = JavaType.JAVA_ARRAY(JavaType.JAVA_INTEGER)
    assertEquals(arrayType.serializerJavaValue.serialize(List(BigInt(1), BigInt(2))), "{1, 2}")
    assertEquals(arrayType.serializerJavaValue.deserialize("{1, 2}"), List(BigInt(1), BigInt(2)))
  }

  test("parses prefix and postfix updates without losing operator order or targets") {
    val i = JavaTarget("i")
    for (source, operator, prefix) <- Seq(
      ("++i;", "++", true), ("--i;", "--", true), ("i++;", "++", false), ("i--;", "--", false)
    ) do {
      val update = JavaUpdateExpression(i, operator, prefix)
      assertEquals(statement(source), update)
      assertEquals(update.getChildren(), Seq(i))
    }
    assertEquals(statement("a+++b;"), JavaOperationBinary(JavaUpdateExpression(JavaTarget("a"), "++", false), "+", JavaTarget("b")))
    assertEquals(statement("a---b;"), JavaOperationBinary(JavaUpdateExpression(JavaTarget("a"), "--", false), "-", JavaTarget("b")))
    assertEquals(statement("-i++;"), JavaOperationUnary("-", JavaUpdateExpression(i, "++", false)))
    assertEquals(statement("++/* before */i;"), JavaUpdateExpression(i, "++", true))
    assertEquals(statement("i/* after */++;"), JavaUpdateExpression(i, "++", false))
    val loop = statement("for (i++, --i; i < 3; i++, --i) {}").asInstanceOf[JavaForStatement]
    assertEquals(loop.init, Seq(JavaUpdateExpression(i, "++", false), JavaUpdateExpression(i, "--", true)))
    assertEquals(loop.update, Seq(JavaUpdateExpression(i, "++", false), JavaUpdateExpression(i, "--", true)))
  }




  test("the syntax step locates every node of accepted sources, through alternatives and unsupported fallbacks") {
    val sources = Vector(
      "", " \r\n// only a comment at EOF", "/* unfinished",
      "package demo; import java.util.List; class C { int x = 1; void run(int n) { return; } }",
      "int x = 0; x += 1; call(x); factory().create(1).items[0];",
      "if (ready) {} else if (waiting) {} else {} for (;;) {}",
      "try { risky(); } catch (Exception ex) { throw ex; } finally { cleanup(); }",
      "a << b; after();", "int x <<= 1; x = 2;", "Turtle.forward(; after();",
      "class C { void run() { unknown ???; int x = 1; } }", "\r\n}", "class C {")
    // Step 2 either locates every node or reports where it stopped.
    for source <- sources do {
      SourceParsing.parse(source, SourceLanguage.Java).syntax match {
        case Right(syntax) =>
          assertEquals(syntax.sourceMap.source, source)
          assertSourceTree(syntax.sourceMap)
        case Left(failure) =>
          assert(failure.offset >= 0 && failure.offset <= source.length, clue = source)
      }
    }
  }

  test("equal statement values keep separate occurrence ranges and no failed-alternative children") {
    val source = "int n = 1; /* int n = 1; */ int n = 1; int n <<= 2;"
    val map = located(source)
    assertSourceTree(map)
    val declarations = sourceNodes(map).collect {
      case (_, node) if node.value.isInstanceOf[JavaVariableDeclaration] => node
    }
    assertEquals(declarations.size, 2)
    assertEquals(declarations.head.value, declarations.last.value)
    val first = source.indexOf("int n = 1;")
    val second = source.indexOf("int n = 1;", source.indexOf("*/") + 2)
    assertEquals(declarations.map(_.range), Vector(first, second).map(start => JavaSourceMap.SourceRange(start, start + 10)))
    assertEquals(sourceTexts(map)(_.isInstanceOf[JavaUnparsableStatement]), Vector("int n <<= 2;"))
    assertEquals(sourceTexts(map) { case JavaLiteral("1", _) => true; case _ => false }, Vector("1", "1"))
  }

  test("source positions keep untrimmed whitespace comments line endings and EOF") {
    val source = " \t/* 😀 */\r\nint x = 1;\rint y = 2;\n"
    val map = located(source)
    assertSourceTree(map)
    assertEquals(map.source, source)
    assertEquals(map.position(0), Some(JavaSourceMap.Position(1, 1)))
    assertEquals(map.position(source.indexOf("int x")), Some(JavaSourceMap.Position(2, 1)))
    assertEquals(map.position(source.indexOf("int y")), Some(JavaSourceMap.Position(3, 1)))
    assertEquals(map.position(source.length), Some(JavaSourceMap.Position(4, 1)))
    val emoji = source.indexOf("😀")
    assertEquals(map.position(emoji), Some(JavaSourceMap.Position(1, emoji + 1)))
    assertEquals(map.position(emoji + 1), Some(JavaSourceMap.Position(1, emoji + 2)))
    assertEquals(map.position(emoji + 2), Some(JavaSourceMap.Position(1, emoji + 3)))
    Vector("", "// comment at EOF", "/* comment */\r\n\t").foreach { text =>
      val empty = located(text)
      assertSourceTree(empty)
      // `//` comments are statements of the syntax tree; nothing else is.
      assert(empty.program.statements.forall(_.statement.isInstanceOf[JavaCommentStatement]), clue = text)
      assertEquals(empty.text(Vector.empty), Some(text))
      assert(empty.position(text.length).nonEmpty)
    }
    assertEquals(located("").position(0), Some(JavaSourceMap.Position(1, 1)))
  }

  test("binary intermediate ranges retain associativity precedence and repeated identifiers") {
    val source = "int x = a - b - c; int y = a + b * c; boolean z = a < b && c != d;"
    val map = located(source)
    assertSourceTree(map)
    assertEquals(sourceTexts(map) { case JavaOperationBinary(_, "-", _) => true; case _ => false },
      Vector("a - b - c", "a - b"))
    assertEquals(sourceTexts(map) { case JavaOperationBinary(_, "+" | "*", _) => true; case _ => false },
      Vector("a + b * c", "b * c"))
    assertEquals(sourceTexts(map) { case JavaOperationBinary(_, "&&" | "<" | "!=", _) => true; case _ => false },
      Vector("a < b && c != d", "a < b", "c != d"))
    val reads = sourceNodes(map).collect {
      case (_, node) if node.value == JavaTarget("a") => node.range.start
    }
    assertEquals(reads, Vector(source.indexOf("a -"), source.indexOf("a +"), source.indexOf("a <")))
  }

  test("updates qualified calls subscripts and chained trailers retain their own spans") {
    val source = "int value = ++i + i--; Object item = factory().create(1).items[0]; Turtle.forward(value); data[i++] += 2;"
    val map = located(source)
    assertSourceTree(map)
    assertEquals(sourceTexts(map)(_.isInstanceOf[JavaUpdateExpression]), Vector("++i", "i--", "i++"))
    assertEquals(sourceTexts(map)(_.isInstanceOf[JavaSubscript]), Vector("factory().create(1).items[0]"))
    assertEquals(sourceTexts(map) { case JavaAttributeAccess(_, "items") => true; case _ => false },
      Vector("factory().create(1).items"))
    assertEquals(sourceTexts(map) { case JavaAttributeAccess(_, "create") => true; case _ => false },
      Vector("factory().create"))
    assertEquals(sourceTexts(map) { case JavaFunctionCall(JavaTarget("factory", _, _), _) => true; case _ => false },
      Vector("factory()"))
    assertEquals(sourceTexts(map) { case JavaAttributeAccess(_, "forward") => true; case _ => false }, Vector("Turtle.forward"))
    assertEquals(sourceTexts(map) { case JavaTarget("data", _, _) => true; case _ => false }, Vector("data[i++]"))
    assertEquals(map.text(Vector(2, 0)), Some("Turtle.forward(value);"))
  }

  test("single statement bodies produce the same AST as explicit blocks") {
    val pairs = Vector(
      "if (ready) return; else move();" -> "if (ready) { return; } else { move(); }",
      "if (a) if (b) move(1); else move(2);" -> "if (a) { if (b) { move(1); } else { move(2); } }",
      "if (a) { if (b) move(1); } else move(2);" -> "if (a) { if (b) { move(1); } } else { move(2); }",
      "if (a) while (ready) if (b) move(1); else move(2); else move(3);" ->
        "if (a) { while (ready) { if (b) { move(1); } else { move(2); } } } else { move(3); }",
      "while (n > 0) n--;" -> "while (n > 0) { n--; }",
      "for (int i = 0; i < 3; i++) move(i);" -> "for (int i = 0; i < 3; i++) { move(i); }",
      "if (ready); else move();" -> "if (ready) {;} else { move(); }",
      "for (;;);" -> "for (;;) {;}"
    )
    pairs.foreach { (single, braced) =>
      assertEquals(statement(single),
        statement(braced), clue = single)
      assertSourceTree(located(single))
    }
  }


  test("single return bodies retain their source range across comments and CRLF") {
    val source = "// 😀 return;\r\nclass C { void draw() { if (ready) /* return; */\r\n return; } }"
    val map = located(source)
    assertSourceTree(map)
    assertEquals(sourceTexts(map)(_.isInstanceOf[JavaReturnStatement]), Vector("return;"))
    assertEquals(sourceTexts(map) {
      case JavaExecutionBlock(Seq(_: JavaReturnStatement)) => true
      case _ => false
    }, Vector("return;"))
    val returned = sourceNodes(map).find(_._2.value.isInstanceOf[JavaReturnStatement]).get._2
    assertEquals(map.position(returned.range.start), Some(JavaSourceMap.Position(3, 2)))
  }



  test("parameters loop headers and synthetic else-if blocks follow AST child paths") {
    val source = "class C { static void draw(int size, double scale) { for (int i = 0; i < size; i++, --size) { if (i > 0) {} else if (size > 0) { ; } } } }"
    val map = located(source)
    assertSourceTree(map)
    assertEquals(sourceTexts(map) { case JavaVariableDeclaration("size", _, None, _) => true; case _ => false }, Vector("int size"))
    assertEquals(sourceTexts(map) { case JavaVariableDeclaration("scale", _, None, _) => true; case _ => false }, Vector("double scale"))
    assertEquals(sourceTexts(map) { case JavaVariableDeclaration("i", _, _, _) => true; case _ => false }, Vector("int i = 0"))
    assertEquals(sourceTexts(map)(_.isInstanceOf[JavaUpdateExpression]), Vector("i++", "--size"))
    val (outerPath, outer) = sourceNodes(map).find(_._2.value.isInstanceOf[JavaIfStatement]).get
    val syntheticPath = outerPath :+ 2
    val synthetic = map.at(syntheticPath).get
    assert(synthetic.value.isInstanceOf[JavaExecutionBlock])
    assertEquals(synthetic.range, synthetic.children.head.range)
    assertEquals(map.text(syntheticPath), Some("if (size > 0) { ; }"))
    sourceNodes(map).collect {
      case (path, node) if node.value.isInstanceOf[JavaExecutionBlock] && path != syntheticPath => map.text(path).get
    }.foreach { text => assert(text.startsWith("{") && text.endsWith("}"), clue = text) }
    val emptyLoop = located("for (;;) {}")
    assertSourceTree(emptyLoop)
    assertEquals(sourceTexts(emptyLoop)(_.isInstanceOf[JavaExecutionBlock]), Vector("{}"))
  }


  test("strings and comments cannot supply fake occurrence positions before Unicode source") {
    val source = "/* forward(1); 😀 */ String text = \"forward(1); 😀\";\r\nforward(1);"
    val map = located(source)
    assertSourceTree(map)
    val calls = sourceNodes(map).collect {
      case (_, node) if node.value.isInstanceOf[JavaFunctionCall] => node
    }
    assertEquals(calls.size, 1)
    val callStart = source.lastIndexOf("forward(1);")
    assertEquals(calls.head.range, JavaSourceMap.SourceRange(callStart, source.length))
    assertEquals(map.position(callStart), Some(JavaSourceMap.Position(2, 1)))
    assertEquals(map.position(source.length), Some(JavaSourceMap.Position(2, 12)))
    assertEquals(sourceTexts(map) { case JavaLiteral(_, JavaType.JAVA_STRING) => true; case _ => false },
      Vector("\"forward(1); 😀\""))
  }

}
