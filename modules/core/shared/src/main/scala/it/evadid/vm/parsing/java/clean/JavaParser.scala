package it.evadid.vm.parsing.java.clean

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionLocation}
import it.evadid.vm.parsing.java.clean.model.JavaAST.*
import it.evadid.vm.parsing.java.clean.JavaLexer.*
import it.evadid.vm.parsing.generic.CodeLexer.{LPAR, RPAR, LSQB, RSQB, LBRACE, RBRACE, DOT, COMMA, SEMI, LESS, GREATER, ASSIGN}
import it.evadid.vm.parsing.java.clean.model.JavaType.*
import it.evadid.vm.parsing.java.clean.model.{JavaAST, JavaType}
import it.evadid.vm.parsing.java.clean.JavaSourceMap.{Node, SourceRange}

/** The Java grammar (step 2 of [[it.evadid.vm.parsing.source.SourceParsing]], its only caller): a located syntax
  * tree in which parentheses and `//` comments are kept as nodes.
  */
private[parsing] object JavaParser {
  private val grammar = new JavaGrammar(retainParentheses = true, trackLocations = true, retainComments = true)

  def parse(source: String): Either[Parsed.Failure, JavaSourceMap] =
    fastparse.parse(source, c => grammar.javaProgram(using c)) match {
      case Parsed.Success(root, _) => Right(new JavaSourceMap(source, root))
      case failure: Parsed.Failure => Left(failure)
    }
}

private class JavaGrammar(retainParentheses: Boolean, trackLocations: Boolean, retainComments: Boolean) {
  private val emptyRange = SourceRange(0, 0)
  private val maxBodyDepth = 32

  private def captured[A, $: P](rule: => P[A]): P[(SourceRange, A)] =
    if trackLocations then P(Index ~ rule ~ Index).map { (start, value, end) => (SourceRange(start, end), value) }
    else rule.map(value => (emptyRange, value))

  private def node[A <: JavaAST](value: A, range: SourceRange,
      children: => Seq[Node[JavaAST]] = Seq.empty): Node[A] =
    Node(value, range, if trackLocations then children.toVector else Vector.empty)

  private def leaf[A <: JavaAST, $: P](rule: => P[A]): P[Node[A]] =
    captured(rule).map { (range, value) => node(value, range) }

  private def joined(left: Node[?], right: SourceRange): SourceRange = SourceRange(left.range.start, right.end)

  private def withRange[A <: JavaAST](value: Node[A], range: SourceRange): Node[A] =
    if trackLocations then value.copy(range = range) else value

  // ==========================================
  // 1. HELPER
  // ==========================================

  private def ws[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep)
  private def ws1[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep(1))

  /** Space between statements; line comments are statements of their own when retained. */
  private def gap[$: P]: P[Unit] = if retainComments then P((WS | BLOCK_COMMENT).rep) else ws

  def commentStatement[$: P]: P[Node[JavaStatement]] =
    leaf(P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0).!).map(text => JavaCommentStatement(text.trim)))

  // ==========================================
  // 2. PROGRAM
  // ==========================================

  def javaProgram[$: P]: P[Node[JavaProgram]] = captured(P(gap ~ statement(0).rep ~ gap ~ End)).map { (range, statements) =>
    val wrapped = statements.zipWithIndex.map { (statement, index) =>
      node(StatementWithLineNumber(statement.value, index), statement.range, Seq(statement))
    }
    node(JavaProgram(wrapped.map(_.value)), range, wrapped)
  }

  // ==========================================
  // 3. SEQUENCES OF STATEMENTS OR EXPRESSIONS
  // ==========================================

  def block[$: P](depth: Int): P[Node[JavaExecutionBlock]] =
    if depth >= maxBodyDepth then P(Fail)
    else captured(P(LBRACE ~ gap ~ statement(depth).rep ~ gap ~ RBRACE)).map {
      (range, statements) => node(JavaExecutionBlock(statements.map(_.value)), range, statements)
    }

  def arguments[$: P]: P[Seq[Node[JavaExpression]]] = P(expression.rep(sep = ws ~ COMMA ~ ws))

  def parameters[$: P]: P[Seq[Node[JavaVariableDeclaration]]] = P(parameter.rep(sep = ws ~ COMMA ~ ws))

  // ==========================================
  // 4. STATEMENTS TYPES
  // ==========================================

  def statement[$: P](depth: Int): P[Node[JavaStatement]] =
    if retainComments then P(gap ~ (commentStatement | compoundStatement(depth) | simpleStatement | unparsable) ~ gap)
    else P(ws ~ (compoundStatement(depth) | simpleStatement | unparsable) ~ ws)

  def simpleStatement[$: P]: P[Node[JavaStatement]] = P(
    packageStatement | importStatement | returnStatement | throwStatement | yieldStatement | breakStatement | continueStatement |
      variableDeclaration | assignment | expressionStatement | emptyStatement
  )

  def compoundStatement[$: P](depth: Int): P[Node[JavaStatement]] =
    P(classDef(depth) | methodDef(depth) | ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | tryStatement(depth))

  private def statementBody[$: P](depth: Int): P[Node[JavaExecutionBlock]] =
    if depth >= maxBodyDepth then P(Fail)
    else P(block(depth) | P(ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | tryStatement(depth) |
      returnStatement | throwStatement | breakStatement | continueStatement | assignment | expressionStatement | emptyStatement)
      .map(statement => node(JavaExecutionBlock(Seq(statement.value)), statement.range, Seq(statement))))

  def emptyStatement[$: P]: P[Node[JavaStatement]] = leaf(P(SEMI).map(_ => JavaEmptyStatement))

  /** A lambda is no statement of its own: `a -> b;` stays unparsable. */
  def expressionStatement[$: P]: P[Node[JavaStatement]] =
    captured(P(!(lambdaParameters ~ ws ~ "->") ~ expression ~ ws ~ SEMI)).map { (range, value) => withRange(value, range) }

  def unparsable[$: P]: P[Node[JavaUnparsableStatement]] =
    leaf(P((!SEMI ~ !RBRACE ~ AnyChar).rep(1).! ~ SEMI.?).map(JavaUnparsableStatement(_)))

  // ==========================================
  // 5. INDIVIDUAL STATEMENTS
  // ==========================================

  def packageStatement[$: P]: P[Node[JavaPackageStatement]] =
    leaf(P(keyword("package") ~ ws1 ~ qualifiedName ~ ws ~ SEMI).map(JavaPackageStatement(_)))

  def importStatement[$: P]: P[Node[JavaImportStatement]] =
    leaf(P(keyword("import") ~ ws1 ~ (keyword("static").!.map(_ => "static") ~ ws1).? ~ qualifiedName ~ (DOT ~ "*".!).? ~ ws ~ SEMI).map {
      case (isStatic, name, all) => JavaImportStatement(name, isStatic.nonEmpty, all.nonEmpty)
    })

  def returnStatement[$: P]: P[Node[JavaReturnStatement]] =
    captured(P(keyword("return") ~ (ws1 ~ expression).? ~ ws ~ SEMI)).map { (range, value) =>
      node(JavaReturnStatement(value.map(_.value)), range, value.toSeq)
    }

  def throwStatement[$: P]: P[Node[JavaThrowStatement]] =
    captured(P(keyword("throw") ~ ws1 ~ expression ~ ws ~ SEMI)).map { (range, value) =>
      node(JavaThrowStatement(value.value), range, Seq(value))
    }

  def yieldStatement[$: P]: P[Node[JavaYieldStatement]] =
    captured(P(keyword("yield") ~ ws1 ~ expression ~ ws ~ SEMI)).map { (range, value) =>
      node(JavaYieldStatement(value.value), range, Seq(value))
    }

  def breakStatement[$: P]: P[Node[JavaStatement]] = leaf(P(keyword("break") ~ ws ~ SEMI).map(_ => JavaBreakStatement))

  def continueStatement[$: P]: P[Node[JavaStatement]] = leaf(P(keyword("continue") ~ ws ~ SEMI).map(_ => JavaContinueStatement))

  def ifStatement[$: P](depth: Int): P[Node[JavaIfStatement]] =
    captured(P(keyword("if") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1) ~ (ws ~ keyword("else") ~ ws ~ statementBody(depth + 1)).?)).map {
      case (range, (cond, thenBlock, elseBlock)) =>
        node(JavaIfStatement(cond.value, thenBlock.value, elseBlock.map(_.value)), range, Seq(cond, thenBlock) ++ elseBlock)
    }

  def whileStatement[$: P](depth: Int): P[Node[JavaWhileStatement]] =
    captured(P(keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (cond, body)) => node(JavaWhileStatement(cond.value, body.value), range, Seq(cond, body))
    }

  def doWhileStatement[$: P](depth: Int): P[Node[JavaDoWhileStatement]] =
    captured(P(keyword("do") ~ ws ~ statementBody(depth + 1) ~ ws ~ keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ SEMI)).map {
      case (range, (body, cond)) => node(JavaDoWhileStatement(body.value, cond.value), range, Seq(body, cond))
    }

  def forEachStatement[$: P](depth: Int): P[Node[JavaForEachStatement]] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ parameter ~ ws ~ ":" ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (variable, iterable, body)) =>
        node(JavaForEachStatement(variable.value, iterable.value, body.value), range, Seq(variable, iterable, body))
    }

  def switchStatement[$: P](depth: Int): P[Node[JavaSwitchStatement]] =
    captured(switchParts(depth)).map {
      case (range, (selector, cases)) => node(JavaSwitchStatement(selector.value, cases.map(_.value)), range, selector +: cases)
    }

  /** Switch expression bodies restart the depth count, like lambda bodies. */
  def switchExpression[$: P]: P[Node[JavaSwitchExpression]] =
    captured(switchParts(0)).map {
      case (range, (selector, cases)) => node(JavaSwitchExpression(selector.value, cases.map(_.value)), range, selector +: cases)
    }

  private def switchParts[$: P](depth: Int): P[(Node[JavaExpression], Seq[Node[JavaSwitchCase]])] =
    if depth >= maxBodyDepth then P(Fail)
    else P(keyword("switch") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ LBRACE ~ switchCase(depth + 1).rep ~ ws ~ RBRACE)

  private def switchLabel[$: P]: P[Seq[Node[JavaExpression]]] =
    P(keyword("case") ~ ws1 ~ conditional.rep(1, sep = ws ~ COMMA ~ ws) | keyword("default").map(_ => Seq.empty))

  /** `case 1, 2: ...` up to the next label, or `case 1 -> ...` with one statement or block. */
  private def switchCase[$: P](depth: Int): P[Node[JavaSwitchCase]] =
    P(ws ~ captured(P(switchLabel ~ ws ~ (
      P("->" ~ ws ~ (block(depth) | P(throwStatement | expressionStatement).map(statement =>
        node(JavaExecutionBlock(Seq(statement.value)), statement.range, Seq(statement))))) |
      captured(P(":" ~ (ws ~ !(keyword("case") | keyword("default")) ~ statement(depth)).rep)).map { (range, statements) =>
        node(JavaExecutionBlock(statements.map(_.value)), range, statements)
      }
    )))).map { case (range, (labels, body)) => node(JavaSwitchCase(labels.map(_.value), body.value), range, labels :+ body) }

  def forStatement[$: P](depth: Int): P[Node[JavaForStatement]] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ forInit.? ~ ws ~ SEMI ~ ws ~ expression.? ~ ws ~ SEMI ~ ws ~ expression.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (init, cond, update, body)) =>
        val initial = init.getOrElse(Seq.empty)
        node(JavaForStatement(initial.map(_.value), cond.map(_.value), update.map(_.value), body.value),
          range, initial ++ cond ++ update ++ Seq(body))
    }

  def tryStatement[$: P](depth: Int): P[Node[JavaTryStatement]] =
    captured(P(keyword("try") ~ ws ~ block(depth + 1) ~ catchClause(depth + 1).rep ~ (ws ~ keyword("finally") ~ ws ~ block(depth + 1)).?)).map {
      case (range, (body, catches, last)) =>
        node(JavaTryStatement(body.value, catches.map(_.value), last.map(_.value)), range, Seq(body) ++ catches ++ last)
    }

  def catchClause[$: P](depth: Int): P[Node[JavaCatchClause]] =
    P(ws ~ captured(P(keyword("catch") ~ ws ~ LPAR ~ ws ~ parameter ~ ws ~ RPAR ~ ws ~ block(depth)))).map {
      case (range, (parameter, body)) => node(JavaCatchClause(parameter.value, body.value), range, Seq(parameter, body))
    }

  // Assignments and declarations

  def modifiers[$: P]: P[Seq[String]] = P((modifier ~ ws1).rep)

  def variableDeclaration[$: P]: P[Node[JavaVariableDeclaration]] =
    captured(P(variableDeclarationNoSemi ~ ws ~ SEMI)).map { (range, value) => withRange(value, range) }

  def variableDeclarationNoSemi[$: P]: P[Node[JavaVariableDeclaration]] =
    captured(P(modifiers ~ javaType ~ ws ~ NAME ~ (ws ~ ASSIGN ~ ws ~ (arrayInitializer | expression)).?)).map {
      case (range, (mods, typ, name, value)) => node(JavaVariableDeclaration(name, typ, value.map(_.value), mods), range, value.toSeq)
    }

  def parameter[$: P]: P[Node[JavaVariableDeclaration]] =
    captured(P(modifiers ~ javaType ~ ws ~ NAME)).map {
      case (range, (mods, typ, name)) => node(JavaVariableDeclaration(name, typ, None, mods), range)
    }

  def assignment[$: P]: P[Node[JavaStatement]] =
    captured(P(assignmentNoSemi ~ ws ~ SEMI)).map { (range, value) => withRange(value, range) }

  def assignmentNoSemi[$: P]: P[Node[JavaStatement]] =
    captured(P(target ~ ws ~ (operator("+=", "-=", "*=", "/=", "%=") | ASSIGN.!) ~ ws ~ expression)).map {
      case (range, (target, "=", value)) => node(JavaAssignment(target.value, value.value), range, Seq(target, value))
      case (range, (target, op, value)) => node(JavaAugAssignment(target.value, op, value.value), range, Seq(target, value))
    }

  // Definitions

  private def methodNameAndType[$: P]: P[(Option[JavaType[?]], String)] =
    P((javaType ~ ws1 ~ NAME).map((typ, name) => (Some(typ), name)) | NAME.map(name => (None, name)))

  def methodDef[$: P](depth: Int): P[Node[JavaMethodDef]] =
    captured(P(modifiers ~ methodNameAndType ~ ws ~ LPAR ~ ws ~ parameters.? ~ ws ~ RPAR ~ ws ~ block(depth + 1))).map {
      case (range, (mods, (returnType, name), params, body)) =>
        val parameters = params.getOrElse(Seq.empty)
        node(JavaMethodDef(name, mods, returnType, parameters.map(_.value), body.value), range, parameters :+ body)
    }

  def classDef[$: P](depth: Int): P[Node[JavaClassDef]] =
    captured(P(modifiers ~ keyword("class") ~ ws1 ~ NAME ~ (ws1 ~ keyword("extends") ~ ws1 ~ javaType).? ~ (ws1 ~ keyword("implements") ~ ws1 ~ javaType.rep(1, sep = ws ~ COMMA ~ ws)).? ~ ws ~ block(depth + 1))).map {
      case (range, (mods, name, ext, impl, body)) =>
        node(JavaClassDef(name, mods, ext, impl.getOrElse(Seq.empty), body.value), range, Seq(body))
    }

  private def forInit[$: P]: P[Seq[Node[JavaStatement]]] =
    P(variableDeclarationNoSemi.map(Seq(_)) | (assignmentNoSemi | expression).rep(1, sep = ws ~ COMMA ~ ws))

  // ==========================================
  // 7. EXPRESSION TYPES
  // ==========================================

  def expression[$: P]: P[Node[JavaExpression]] = P(lambda | assignmentExpression | conditional)

  /** Lambda bodies restart the depth count; their nesting is bounded by the source. */
  def lambda[$: P]: P[Node[JavaExpression]] =
    captured(P(lambdaParameters ~ ws ~ "->" ~ ws ~ (block(0) | expression.map(value =>
      node(JavaExecutionBlock(Seq(value.value)), value.range, Seq(value)))))).map {
      case (range, (parameters, body)) => node(JavaLambdaExpression(parameters, body.value), range, Seq(body))
    }

  private def lambdaParameters[$: P]: P[Seq[String]] =
    P(NAME.map(Seq(_)) | LPAR ~ ws ~ (parameter.map(_.value.name) | NAME).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR)

  def conditional[$: P]: P[Node[JavaExpression]] =
    P(logicalOr ~ (ws ~ "?" ~ ws ~ expression ~ ws ~ ":" ~ ws ~ expression).?).map {
      case (condition, None) => condition
      case (condition, Some((whenTrue, whenFalse))) =>
        node(JavaConditionalExpression(condition.value, whenTrue.value, whenFalse.value), joined(condition, whenFalse.range),
          Seq(condition, whenTrue, whenFalse))
    }

  def assignmentExpression[$: P]: P[Node[JavaExpression]] =
    captured(P(target ~ ws ~ operator("+=", "-=", "*=", "/=", "%=", "=") ~ ws ~ expression)).map {
      case (range, (target, op, value)) => node(JavaAssignmentExpression(target.value, op, value.value), range, Seq(target, value))
    }

  // ==========================================
  // 8. INDIVIDUAL EXPRESSIONS
  // ==========================================

  def logicalOr[$: P]: P[Node[JavaExpression]] = binary(logicalAnd, "||")
  def logicalAnd[$: P]: P[Node[JavaExpression]] = binary(equality, "&&")
  def equality[$: P]: P[Node[JavaExpression]] = binary(comparison, "==", "!=")
  def comparison[$: P]: P[Node[JavaExpression]] = binary(sum, "<=", ">=", "<", ">")
  def sum[$: P]: P[Node[JavaExpression]] = binary(term, "+", "-")
  def term[$: P]: P[Node[JavaExpression]] = binary(factor, "*", "/", "%")
  def factor[$: P]: P[Node[JavaExpression]] =
    captured(P(operator("++", "--") ~ ws ~ factor)).map { case (range, (operator, operand)) =>
      node(JavaUpdateExpression(operand.value, operator, prefix = true), range, Seq(operand))
    } | captured(P(operator("!", "-", "+") ~ ws ~ factor)).map { case (range, (op, operand)) =>
      node(JavaOperationUnary(op, operand.value), range, Seq(operand))
    } | cast | referenceCast | postfix

  /** Only primitive casts: `(name) - x` would otherwise be ambiguous with a parenthesized subtraction. */
  private def cast[$: P]: P[Node[JavaExpression]] =
    captured(P(LPAR ~ ws ~ primitiveJavaType ~ ws ~ RPAR ~ ws ~ factor)).map { case (range, (javaType, operand)) =>
      node(JavaCastExpression(javaType, operand.value), range, Seq(operand))
    }

  /** `(String) value` or `(int[]) value`: as in Java, the operand cannot start with `+` or `-`, so `(a) - b` stays a subtraction;
    * nor with `(`, so `(move)(40)` stays a call.
    */
  private def referenceCast[$: P]: P[Node[JavaExpression]] =
    captured(P(LPAR ~ ws ~ javaType ~ ws ~ RPAR ~ ws ~ !CharIn("+\\-(") ~ factor)).map { case (range, (javaType, operand)) =>
      node(JavaCastExpression(javaType, operand.value), range, Seq(operand))
    }

  /** A primary, a method reference on it (`System.out::println`) or one on an array type (`int[]::new`). */
  private def referencedPrimary[$: P]: P[Node[JavaExpression]] =
    captured(P(javaType.filter(_.isInstanceOf[JAVA_ARRAY[?]]) ~ ws ~ "::" ~ ws ~ (NAME | keyword("new").!))).map {
      case (range, (owner, name)) => node(JavaMethodReference(Left(owner), name), range)
    } | P(primary ~ captured(P(ws ~ "::" ~ ws ~ (NAME | keyword("new").!))).?).map {
      case (receiver, None) => receiver
      case (receiver, Some((range, name))) => node(JavaMethodReference(Right(receiver.value), name), joined(receiver, range), Seq(receiver))
    }

  private def postfix[$: P]: P[Node[JavaExpression]] =
    P(referencedPrimary ~ (ws ~ captured(operator("++", "--"))).rep).map { (operand, operators) =>
      operators.foldLeft(operand) { case (expression, (range, operator)) =>
        node(JavaUpdateExpression(expression.value, operator, prefix = false), joined(expression, range), Seq(expression))
      }
    }

  private def binary[$: P](next: => P[Node[JavaExpression]], ops: String*): P[Node[JavaExpression]] =
    P(next ~ (ws ~ operator(ops*) ~ ws ~ next).rep).map { case (first, rest) =>
      rest.foldLeft(first) { case (left, (op, right)) =>
        node(JavaOperationBinary(left.value, op, right.value), joined(left, right.range), Seq(left, right))
      }
    }

  // ==========================================
  // 8. ATOMAR SEQUENCES
  // ==========================================

  def primary[$: P]: P[Node[JavaExpression]] = P(atom ~ trailer.rep).map { case (base, trailers) =>
    trailers.foldLeft(base) { case (receiver, applyTrailer) => applyTrailer(receiver) }
  }

  def atom[$: P]: P[Node[JavaExpression]] = P(switchExpression | newExpression | arrayCreation | literal | parenthesized | targetAtom)

  def parenthesized[$: P]: P[Node[JavaExpression]] =
    captured(P(LPAR ~ ws ~ expression ~ ws ~ RPAR)).map { (range, expression) =>
      if retainParentheses then node(JavaParenthesizedExpression(expression.value), range, Seq(expression))
      else withRange(expression, range)
    }

  private def trailer[$: P]: P[Node[JavaExpression] => Node[JavaExpression]] = P(attributeTrailer | callTrailer | subscriptTrailer)

  private def attributeTrailer[$: P]: P[Node[JavaExpression] => Node[JavaExpression]] =
    captured(P(ws ~ DOT ~ ws ~ NAME)).map { (range, name) => receiver =>
      node(JavaAttributeAccess(receiver.value, name), joined(receiver, range), Seq(receiver))
    }

  private def callTrailer[$: P]: P[Node[JavaExpression] => Node[JavaExpression]] =
    captured(P(ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR)).map { (range, args) => receiver =>
      val arguments = args.getOrElse(Seq.empty)
      val value = receiver.value match {
        case target: JavaTarget => JavaFunctionCall(target, arguments.map(_.value))
        case callee => JavaCallExpression(callee, arguments.map(_.value))
      }
      node(value, joined(receiver, range), receiver +: arguments)
    }

  private def subscriptTrailer[$: P]: P[Node[JavaExpression] => Node[JavaExpression]] =
    captured(P(ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB)).map { (range, index) => receiver =>
      node(JavaSubscript(receiver.value, Seq(index.value)), joined(receiver, range), Seq(receiver, index))
    }

  private def targetAtom[$: P]: P[Node[JavaTarget]] = leaf(P(keyword("this").! | NAME).map(JavaTarget(_)))

  def functionCall[$: P]: P[Node[JavaExpression]] = captured(P(target ~ ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR)).map {
    case (range, (func, args)) =>
      val arguments = args.getOrElse(Seq.empty)
      node(JavaFunctionCall(func.value, arguments.map(_.value)), range, func +: arguments)
  }

  def newExpression[$: P]: P[Node[JavaExpression]] =
    captured(P(keyword("new") ~ ws1 ~ javaType ~ ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR)).map {
      case (range, (typ, args)) =>
        val arguments = args.getOrElse(Seq.empty)
        node(JavaNewExpression(typ, arguments.map(_.value)), range, arguments)
    }

  /** `new int[3][]` or `new int[] {1, 2}`: sized dimensions, or unsized ones followed by an initializer. */
  def arrayCreation[$: P]: P[Node[JavaExpression]] =
    captured(P(keyword("new") ~ ws1 ~ parameterizedOrBaseType ~ (ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB).rep ~
      (ws ~ LSQB ~ ws ~ RSQB).!.rep.map(_.size) ~ (ws ~ arrayInitializer).?)
      .filter { case (_, sized, unsized, initializer) => if sized.isEmpty then unsized > 0 && initializer.nonEmpty else initializer.isEmpty }).map {
      case (range, (base, sized, unsized, initializer)) =>
        val elementType = (0 until unsized).foldLeft(base)((element, _) => JAVA_ARRAY(element.asInstanceOf[JavaType[Any]]))
        node(JavaArrayCreation(elementType, sized.map(_.value), initializer.map(_.value)), range, sized ++ initializer)
    }

  def arrayInitializer[$: P]: P[Node[JavaArrayInitializer]] =
    captured(P(LBRACE ~ ws ~ (arrayInitializer | expression).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~ RBRACE)).map {
      (range, values) => node(JavaArrayInitializer(values.map(_.value)), range, values)
    }

  def target[$: P]: P[Node[JavaTarget]] = captured(P((P(keyword("this").! ~ (ws ~ DOT ~ ws ~ NAME).rep).map((first, rest) => (first +: rest).mkString(".")) | qualifiedName) ~ (ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB).?)).map {
    case (range, (name, slice)) =>
      val parts = name.split('.').toSeq
      node(JavaTarget(parts.last, parts.dropRight(1), slice.map(_.value)), range, slice.toSeq)
  }

  // ==========================================
  // 9. Value Literals
  // ==========================================

  def literal[$: P]: P[Node[JavaLiteral[?]]] = leaf(P(
    // Literals keep their source spelling.
    STRING_LITERAL.map(raw => JavaLiteral(raw, JAVA_STRING): JavaLiteral[?]) |
      NUMBER_LITERAL.map(raw => if (raw.contains('.')) JavaLiteral(raw, JAVA_FLOAT) else JavaLiteral(raw, JAVA_INTEGER)) |
      P(keyword("true").!.map(_ => "true") | keyword("false").!.map(_ => "false")).map(raw => JavaLiteral(raw, JAVA_BOOL)) |
      P(keyword("null").!).map(raw => JAVA_UNPARSABLE_TYPE(raw).createLiteralUnsafe(raw): JavaLiteral[?])
  ))

  // ==========================================
  // 10. Type Literals
  // ==========================================

  def javaType[$: P]: P[JavaType[?]] = P(parameterizedOrBaseType ~ (ws ~ "[".! ~ ws ~ "]").rep).map { case (base, arraySuffixes: Seq[String]) =>
    arraySuffixes.foldLeft(base) { case (elementType, _) => JAVA_ARRAY(elementType.asInstanceOf[JavaType[Any]]) }
  }

  private def parameterizedOrBaseType[$: P]: P[JavaType[?]] = P(listType | baseJavaType)

  /** `List<T>` and `ArrayList<T>`; the diamond `ArrayList<>` of a construction leaves the item type to the declaration. */
  private def listType[$: P]: P[JavaType[?]] =
    P(("java.util.ArrayList" | "java.util.List" | "ArrayList" | "List") ~ ws ~ LESS ~ ws ~ javaType.? ~ ws ~ GREATER)
      .map(elementType => JAVA_LIST(elementType.getOrElse(JAVA_ANY).asInstanceOf[JavaType[Any]]))

  private def baseJavaType[$: P]: P[JavaType[?]] = P(
    primitiveJavaType |
      keyword("String").map(_ => JAVA_STRING) |
      keyword("void").map(_ => JAVA_UNPARSABLE_TYPE("void")) |
      qualifiedName.map(JAVA_UNPARSABLE_TYPE(_))
  )

  private def primitiveJavaType[$: P]: P[JavaType[?]] = P(
    keyword("boolean").map(_ => JAVA_BOOL) |
      keyword("byte").map(_ => JAVA_INTEGER) |
      keyword("short").map(_ => JAVA_INTEGER) |
      keyword("int").map(_ => JAVA_INTEGER) |
      keyword("long").map(_ => JAVA_INTEGER) |
      keyword("float").map(_ => JAVA_FLOAT) |
      keyword("double").map(_ => JAVA_FLOAT) |
      keyword("char").map(_ => JAVA_STRING)
  )
}
