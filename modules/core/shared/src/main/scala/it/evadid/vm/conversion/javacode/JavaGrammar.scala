package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.javacode.JavaLexer.*

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.conversion.layer.CodeLexer.{ASSIGN, COMMA, DOT, GREATER, LBRACE, LESS, LPAR, LSQB, RBRACE, RPAR, RSQB, SEMI}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
import it.evadid.vm.conversion.layer.Origin
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Module 2: the Java grammar. It reads any text: valid Java into its full tree, whether it has a shared form or not
  * (the lowering decides, [[JavaUnsupported]]); unreadable statements become [[JavaUnparsable]] nodes (up to the next
  * `;` or `}`).
  */
private[javacode] final class JavaGrammar(source: String, module: ModuleId) {
  private val lines = SourceLines(source)
  private val maxBodyDepth = 32
  private val unreadable = JavaProgramParser.unreadableStatement

  private def span(start: Int, end: Int): SourceSpan = lines.span(start, end)

  /** The origin of the text `[start, end)` of this module. */
  private def origin(start: Int, end: Int): Origin = Origin.Source(module, span(start, end))

  private def captured[A, $: P](rule: => P[A]): P[(Origin, A)] =
    P(Index ~ rule ~ Index).map((start, value, end) => (origin(start, end), value))

  /** From `left`'s start to `right`'s end. */
  private def joined(left: JavaAstElement[Parsed], right: Origin | SourceSpan): Origin = origin(left.span.start, right match {
    case read: Origin => read.span.end
    case text: SourceSpan => text.end
  })

  private def respan(statement: JavaStatement[Parsed], range: Origin): JavaStatement[Parsed] = statement match {
    case value: JavaVariableDeclaration[Parsed] => value.copy(origin = range)
    case value: JavaAssignment[Parsed] => value.copy(origin = range)
    case value: JavaCompoundAssignment => value.copy(origin = range)
    case value: JavaExpressionStatement[Parsed] => value.copy(origin = range)
    case other => other
  }

  private def ws[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep)
  private def ws1[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep(1))

  /** Space between statements; line comments are statements of their own. */
  private def gap[$: P]: P[Unit] = P((WS | BLOCK_COMMENT).rep)

  private def comment[$: P]: P[JavaStatement[Parsed]] =
    captured(P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0).!)).map((range, text) => JavaComment(range, text.trim))

  // Module

  /** Statements, and stray closing braces as unparsable text: every text is read. */
  def compilationUnit[$: P]: P[JavaCompilationUnit[Parsed]] =
    captured(P(gap ~ (statement(0) | strayBrace).rep ~ gap ~ End)).map((range, statements) => JavaCompilationUnit(range, statements.toVector))

  private def strayBrace[$: P]: P[JavaStatement[Parsed]] = captured(P(RBRACE)).map((range, _) => JavaUnparsable(range, unreadable))

  def block[$: P](depth: Int): P[JavaBlock[Parsed]] =
    if depth >= maxBodyDepth then P(Fail)
    else captured(P(LBRACE ~ gap ~ statement(depth).rep ~ gap ~ RBRACE)).map((range, statements) => JavaBlock(range, statements.toVector))

  private def arguments[$: P]: P[Vector[JavaExpression[Parsed]]] = P(expression.rep(sep = ws ~ COMMA ~ ws)).map(_.toVector)

  private def parameters[$: P]: P[Vector[JavaVariableDeclaration[Parsed]]] = P(parameter.rep(sep = ws ~ COMMA ~ ws)).map(_.toVector)

  // Statements

  def statement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    P(gap ~ (comment | compoundStatement(depth) | simpleStatement | otherStatement(depth) | unparsable) ~ gap)

  private def simpleStatement[$: P]: P[JavaStatement[Parsed]] = P(
    packageStatement | importStatement | returnStatement | throwStatement | yieldStatement | breakStatement | continueStatement |
      assertStatement | variableDeclaration | assignment | expressionStatement | emptyStatement
  )

  private def compoundStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    P(classDef(depth) | methodDef(depth) | ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | tryStatement(depth) | synchronizedStatement(depth))

  private def single(statement: JavaStatement[Parsed]): JavaBlock[Parsed] = JavaBlock(statement.origin, Vector(statement))

  private def statementBody[$: P](depth: Int): P[JavaBlock[Parsed]] =
    if depth >= maxBodyDepth then P(Fail)
    else P(block(depth) | P(ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | tryStatement(depth) | synchronizedStatement(depth) | returnStatement |
      throwStatement | breakStatement | continueStatement | assertStatement | assignment | expressionStatement | emptyStatement).map(single))

  private def emptyStatement[$: P]: P[JavaStatement[Parsed]] = captured(P(SEMI)).map((range, _) => JavaEmptyStatement(range))

  /** A lambda is no statement of its own: `a -> b;` stays unparsable. */
  private def expressionStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(!(lambdaParameters ~ ws ~ "->") ~ expression ~ ws ~ SEMI)).map(JavaExpressionStatement(_, _))

  private def unparsable[$: P]: P[JavaStatement[Parsed]] =
    captured(P((!SEMI ~ !RBRACE ~ AnyChar).rep(1) ~ SEMI.?)).map((range, _) => JavaUnparsable(range, unreadable))

  private def packageStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("package") ~ ws1 ~ qualifiedName ~ ws ~ SEMI)).map(JavaPackage(_, _))

  private def importStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("import") ~ ws1 ~ (keyword("static").! ~ ws1).? ~ qualifiedName ~ (DOT ~ "*".!).? ~ ws ~ SEMI)).map {
      case (range, (isStatic, name, all)) => JavaImport(range, name, isStatic.nonEmpty, all.nonEmpty)
    }

  private def returnStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("return") ~ (ws1 ~ expression).? ~ ws ~ SEMI)).map(JavaReturn(_, _))

  private def throwStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("throw") ~ ws1 ~ expression ~ ws ~ SEMI)).map(JavaThrow(_, _))

  private def yieldStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("yield") ~ ws1 ~ expression ~ ws ~ SEMI)).map(JavaYield(_, _))

  private def breakStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("break") ~ (ws1 ~ NAME).? ~ ws ~ SEMI)).map((range, label) => JavaBreak(range, label))

  private def continueStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("continue") ~ (ws1 ~ NAME).? ~ ws ~ SEMI)).map((range, label) => JavaContinue(range, label))

  private def assertStatement[$: P]: P[JavaStatement[Parsed]] =
    captured(P(keyword("assert") ~ ws ~ expression ~ (ws ~ ":" ~ ws ~ expression).? ~ ws ~ SEMI)).map {
      case (range, (condition, message)) => JavaAssert(range, condition, message)
    }

  private def synchronizedStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("synchronized") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ block(depth + 1))).map {
      case (range, (lock, body)) => JavaSynchronized(range, lock, body)
    }

  /** Blocks and labeled statements. */
  private def otherStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    if depth >= maxBodyDepth then P(Fail) else P(blockStatement(depth) | labeledStatement(depth))

  /** A nested block, or in a class body an initializer (`static { … }`). */
  private def blockStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P((keyword("static") ~ ws).!.? ~ block(depth + 1))).map { case (range, (static, body)) => JavaBlockStatement(range, static.nonEmpty, body) }

  private def labeledStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(NAME ~ ws ~ ":" ~ !":" ~ ws ~ (compoundStatement(depth + 1) | simpleStatement | otherStatement(depth + 1)))).map {
      case (range, (label, statement)) => JavaLabeled(range, label, statement)
    }

  private def ifStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("if") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1) ~
      (ws ~ keyword("else") ~ ws ~ statementBody(depth + 1)).?)).map {
      case (range, (condition, thenBlock, elseBlock)) => JavaIf(range, condition, thenBlock, elseBlock)
    }

  private def whileStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (condition, body)) => JavaWhile(range, condition, body)
    }

  private def doWhileStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("do") ~ ws ~ statementBody(depth + 1) ~ ws ~ keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ SEMI)).map {
      case (range, (body, condition)) => JavaDoWhile(range, body, condition)
    }

  private def forEachStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ parameter ~ ws ~ ":" ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (variable, iterable, body)) => JavaForEach(range, variable, iterable, body)
    }

  private def switchStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(switchParts(depth)).map { case (range, (selector, cases)) => JavaSwitch(range, selector, cases) }

  /** Switch expression bodies restart the depth count, like lambda bodies. */
  private def switchExpression[$: P]: P[JavaExpression[Parsed]] =
    captured(switchParts(0)).map { case (range, (selector, cases)) => JavaSwitchExpression(range, selector, cases) }

  private def switchParts[$: P](depth: Int): P[(JavaExpression[Parsed], Vector[JavaSwitchCase[Parsed]])] =
    if depth >= maxBodyDepth then P(Fail)
    else P(keyword("switch") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ LBRACE ~ switchCase(depth + 1).rep ~ ws ~ RBRACE)
      .map((selector, cases) => (selector, cases.toVector))

  private def switchLabel[$: P]: P[Vector[JavaExpression[Parsed]]] =
    P(keyword("case") ~ ws1 ~ (casePattern | conditional).rep(1, sep = ws ~ COMMA ~ ws).map(_.toVector) |
      keyword("default").map(_ => Vector.empty))

  /** A type pattern with its variable or a record pattern, with an optional `when` guard, or `default` after `case null`. */
  private def casePattern[$: P]: P[JavaExpression[Parsed]] = captured(P(
    P(labelPattern ~ (ws1 ~ "when" ~ !ID_CONTINUE ~ ws1 ~ expression).?).map((pattern, guard) => (Option(pattern), guard)) |
      keyword("default").map(_ => (Option.empty[JavaPattern[Parsed]], Option.empty[JavaExpression[Parsed]])))).map {
    case (range, (pattern, guard)) => JavaPatternLabel(range, pattern, guard)
  }

  /** A pattern that is no constant: a record pattern, or a type with its variable. */
  private def labelPattern[$: P]: P[JavaPattern[Parsed]] = pattern.filter {
    case JavaTypePattern(_, _, variable) => variable.nonEmpty
    case _: JavaRecordPattern[Parsed] => true
  }

  /** `final Type name`, `Type`, or a record pattern `Point(int x, var y)`. */
  private def pattern[$: P]: P[JavaPattern[Parsed]] =
    captured(P((keyword("final") ~ ws1).? ~ javaType ~ (ws ~ LPAR ~ ws ~ pattern.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR).? ~ (ws1 ~ NAME).?)).map {
      case (range, (javaType, Some(components), _)) => JavaRecordPattern(range, javaType, components.toVector)
      case (range, (javaType, None, variable)) => JavaTypePattern(range, javaType, variable)
    }

  /** `case 1, 2: ...` up to the next label, or `case 1 -> ...` with one statement or block. */
  private def switchCase[$: P](depth: Int): P[JavaSwitchCase[Parsed]] =
    P(ws ~ captured(P(switchLabel ~ ws ~ (
      P("->" ~ ws ~ (block(depth) | P(throwStatement | expressionStatement).map(single))) |
        captured(P(":" ~ (ws ~ !(keyword("case") | keyword("default")) ~ statement(depth)).rep)).map((range, statements) =>
          JavaBlock(range, statements.toVector))
    )))).map { case (range, (labels, body)) => JavaSwitchCase(range, labels, body) }

  private def forStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ forInit.? ~ ws ~ SEMI ~ ws ~ expression.? ~ ws ~ SEMI ~ ws ~
      expression.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (init, condition, update, body)) => JavaFor(range, init.getOrElse(Vector.empty), condition, update.toVector, body)
    }

  private def forInit[$: P]: P[Vector[JavaStatement[Parsed]]] =
    P(variableDeclarationNoSemi.map(Vector(_)) |
      (assignmentNoSemi | expression.map(value => JavaExpressionStatement(value.origin, value))).rep(1, sep = ws ~ COMMA ~ ws).map(_.toVector))

  private def tryStatement[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(keyword("try") ~ ws ~ resources.? ~ ws ~ block(depth + 1) ~ catchClause(depth + 1).rep ~
      (ws ~ keyword("finally") ~ ws ~ block(depth + 1)).?)).map {
      case (range, (resources, body, catches, last)) => JavaTry(range, body, catches.toVector, last, resources.getOrElse(Vector.empty))
    }

  /** try-with-resources: declarations, or names of resources declared before. */
  private def resources[$: P]: P[Vector[JavaStatement[Parsed]]] =
    P(LPAR ~ ws ~ (variableDeclarationNoSemi | expression.map(value => JavaExpressionStatement(value.origin, value)))
      .rep(1, sep = ws ~ SEMI ~ ws) ~ ws ~ SEMI.? ~ ws ~ RPAR).map(_.toVector)

  /** `catch (A e)` or `catch (A | B e)`. */
  private def catchClause[$: P](depth: Int): P[JavaCatchClause[Parsed]] =
    P(ws ~ captured(P(keyword("catch") ~ ws ~ LPAR ~ ws ~ captured(P(modifiersAndAnnotations ~ javaType.rep(1, sep = ws ~ "|" ~ !"|" ~ ws) ~ ws ~ captured(NAME))) ~
      ws ~ RPAR ~ ws ~ block(depth)))).map {
      case (range, (parameterRange, (Decorations(modifiers, annotations), types, (nameRange, name)), body)) =>
        JavaCatchClause(range, JavaVariableDeclaration(parameterRange, name, nameRange.span, types.head, None, modifiers, annotations), body, types.tail.toVector)
    }

  // Declarations and assignments

  /** `@Name` or `@Name(arguments)`; `@interface` declares an annotation type instead. */
  private def annotation[$: P]: P[JavaAnnotation[Parsed]] =
    captured(P("@" ~ ws ~ !keyword("interface") ~ qualifiedName ~ (ws ~ LPAR ~ ws ~ (arrayInitializer | expression).rep(sep = ws ~ COMMA ~ ws) ~
      ws ~ RPAR).?)).map { case (range, (name, arguments)) => JavaAnnotation(range, name, arguments.toVector.flatten) }

  private def anyModifier[$: P]: P[JavaModifier] =
    P(StringIn("public", "private", "protected", "static", "final", "abstract", "synchronized", "native", "transient", "volatile",
      "strictfp", "default", "sealed", "non-sealed").! ~ !ID_CONTINUE).map(spelling => JavaModifier.bySpelling(spelling).get)

  /** A declaration's modifiers and annotations, each as written. */
  private final case class Decorations(modifiers: Vector[JavaModifier], annotations: Vector[JavaAnnotation[Parsed]])

  /** Modifiers and annotations in any order. */
  private def modifiersAndAnnotations[$: P]: P[Decorations] =
    P((annotation.map(Right(_)) ~ ws | anyModifier.map(Left(_)) ~ ws1).rep).map(items =>
      Decorations(items.collect { case Left(modifier) => modifier }.toVector, items.collect { case Right(annotation) => annotation }.toVector))

  private def brackets[$: P]: P[Int] = P((ws ~ LSQB ~ ws ~ RSQB).!.rep).map(_.size)

  /** One or more variables of one type: `int a = 1, b[];` */
  private def variableDeclaration[$: P]: P[JavaStatement[Parsed]] =
    captured(P(modifiersAndAnnotations ~ javaType ~ ws ~ declarator.rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ SEMI)).map {
      case (range, (Decorations(modifiers, annotations), javaType, Seq(only))) => only(javaType, modifiers, annotations).copy(origin = range)
      case (range, (Decorations(modifiers, annotations), javaType, declarators)) =>
        JavaVariableDeclarations(range, declarators.map(_(javaType, modifiers, annotations)).toVector)
    }

  /** A declared name with brackets after it and its value, completed by the declaration's type and modifiers. */
  private def declarator[$: P]: P[(JavaType, Vector[JavaModifier], Vector[JavaAnnotation[Parsed]]) => JavaVariableDeclaration[Parsed]] =
    captured(P(captured(NAME) ~ brackets ~ (ws ~ ASSIGN ~ ws ~ (arrayInitializer | expression)).?)).map {
      case (range, (nameRange, name, bracketCount, value)) => (javaType, modifiers, annotations) =>
        JavaVariableDeclaration(range, name, nameRange.span, javaType, value, modifiers, annotations, bracketsAfterName = bracketCount)
    }

  private def variableDeclarationNoSemi[$: P]: P[JavaVariableDeclaration[Parsed]] =
    captured(P(modifiersAndAnnotations ~ javaType ~ ws ~ captured(NAME) ~ (ws ~ ASSIGN ~ ws ~ (arrayInitializer | expression)).?)).map {
      case (range, (Decorations(modifiers, annotations), typ, (nameRange, name), value)) => JavaVariableDeclaration(range, name, nameRange.span, typ, value, modifiers, annotations)
    }

  /** A parameter: `final int x`, `String... rest`, `int values[]`. */
  private def parameter[$: P]: P[JavaVariableDeclaration[Parsed]] =
    captured(P(modifiersAndAnnotations ~ javaType ~ (ws ~ "...").!.? ~ ws ~ captured(NAME) ~ brackets)).map {
      case (range, (Decorations(modifiers, annotations), typ, varargs, (nameRange, name), bracketCount)) =>
        JavaVariableDeclaration(range, name, nameRange.span, typ, None, modifiers, annotations, varargs.nonEmpty, bracketCount)
    }

  private def assignment[$: P]: P[JavaStatement[Parsed]] =
    captured(P(assignmentNoSemi ~ ws ~ SEMI)).map((range, value) => respan(value, range))

  private def assignmentNoSemi[$: P]: P[JavaStatement[Parsed]] =
    captured(P(target ~ ws ~ (operator(compoundAssignments*) | ASSIGN.!) ~ ws ~ expression)).map {
      case (range, (target, symbol, value)) => JavaBinaryOperator.ofAssignment(symbol).fold[JavaStatement[Parsed]](
        JavaAssignment(range, target, value))(JavaCompoundAssignment(range, target, _, value))
    }

  /** `x op= y`; the unsigned shift `>>>=` has an operator too, which later steps reject. */
  private val compoundAssignments = Seq("+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", ">>>=")

  private def methodNameAndType[$: P]: P[(Option[JavaType], String)] =
    P((javaType ~ ws1 ~ NAME).map((typ, name) => (Some(typ), name)) | NAME.map(name => (None, name)))

  /** `<T, U extends Comparable<U>>` */
  private def typeParameters[$: P]: P[Vector[JavaTypeParameter]] =
    P(LESS ~ ws ~ ((annotation ~ ws).rep ~ NAME ~ (ws1 ~ keyword("extends") ~ ws1 ~ javaType.rep(1, sep = ws ~ "&" ~ !"&" ~ ws)).?)
      .rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ GREATER).map(_.map((_, name, bounds) => JavaTypeParameter(name, bounds.toVector.flatten)).toVector)

  /** Annotations written before a declaration's modifiers. */
  private def leadingAnnotations[$: P]: P[Vector[JavaAnnotation[Parsed]]] = P((annotation ~ ws).rep).map(_.toVector)

  /** A method or constructor; a method with a result type may have no body (`;`), an annotation type's member a
    * `default` value. A record's compact constructor has no parameter list. Its signature follows its leading
    * annotations.
    */
  private def methodDef[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(leadingAnnotations ~ captured(modifiersAndAnnotations ~ (typeParameters ~ ws).? ~ methodNameAndType ~ ws ~ LPAR ~ ws ~
      parameters.? ~ ws ~ RPAR ~ brackets ~ (ws ~ keyword("throws") ~ ws1 ~ javaType.rep(1, sep = ws ~ COMMA ~ ws)).?) ~
      (ws ~ keyword("default") ~ ws1 ~ (arrayInitializer | expression)).? ~
      ws ~ (block(depth + 1).map(Option(_)) | SEMI.map(_ => Option.empty[JavaBlock[Parsed]])))
      .filter { case (_, (_, (_, _, (returnType, _), _, _, _)), _, body) => body.nonEmpty || returnType.nonEmpty }).map {
      case (range, (leading, (signature, (Decorations(modifiers, annotations), typeParameters, (returnType, name), params, bracketCount, throws)),
          defaultValue, body)) =>
        JavaMethodDef(range, name, modifiers, returnType, params.getOrElse(Vector.empty), body, signature.span, typeParameters.getOrElse(Vector.empty),
          throws.toVector.flatten, leading ++ annotations, bracketCount, defaultValue)
    } | captured(P(leadingAnnotations ~ captured(modifiersAndAnnotations ~ NAME) ~ ws ~ block(depth + 1))).map {
      case (range, (leading, (signature, (Decorations(modifiers, annotations), name)), body)) =>
        JavaMethodDef(range, name, modifiers, None, Vector.empty, Some(body), signature.span, annotations = leading ++ annotations, compact = true)
    }

  private def typeKind[$: P]: P[JavaTypeKind] = P(
    keyword("class").map(_ => JavaTypeKind.Class) | keyword("interface").map(_ => JavaTypeKind.Interface) |
      keyword("enum").map(_ => JavaTypeKind.Enum) | P("record" ~ !ID_CONTINUE).map(_ => JavaTypeKind.Record) |
      P("@" ~ ws ~ keyword("interface")).map(_ => JavaTypeKind.AnnotationType))

  /** The name a type declaration's header declares (`public class Shape`), read up to the name. */
  def typeHeader[$: P]: P[String] = P(gap ~ modifiersAndAnnotations ~ typeKind ~ ws1 ~ NAME).map(_._3)

  /** A class, interface, enum, record or annotation type with its type parameters, a record's components, its
    * supertypes and `permits`.
    */
  private def classDef[$: P](depth: Int): P[JavaStatement[Parsed]] =
    captured(P(modifiersAndAnnotations ~ typeKind ~ ws1 ~ NAME ~ (ws ~ typeParameters).? ~ (ws ~ LPAR ~ ws ~ parameters.? ~ ws ~ RPAR).? ~
      (ws1 ~ keyword("extends") ~ ws1 ~ javaType.rep(1, sep = ws ~ COMMA ~ ws)).? ~
      (ws1 ~ keyword("implements") ~ ws1 ~ javaType.rep(1, sep = ws ~ COMMA ~ ws)).? ~
      (ws1 ~ "permits" ~ !ID_CONTINUE ~ ws1 ~ javaType.rep(1, sep = ws ~ COMMA ~ ws)).? ~ ws).flatMap {
      case (decorations, kind, name, typeParameters, components, extended, implemented, permits) =>
        (if kind == JavaTypeKind.Enum then enumBody(depth + 1) else block(depth + 1).map(body => (Vector.empty[JavaEnumConstant[Parsed]], body))).map {
          (constants, body) => (decorations, kind, name, typeParameters, components, extended, implemented, permits, constants, body)
        }
    }).map {
      case (range, (Decorations(modifiers, annotations), kind, name, typeParameters, components, extended, implemented, permits, constants, body)) =>
        JavaClassDef(range, name, modifiers, extended.toVector.flatten, implemented.toVector.flatten, body, kind, typeParameters.getOrElse(Vector.empty),
          permits.toVector.flatten, components.flatten.getOrElse(Vector.empty), constants, annotations)
    }

  /** An enum's body: its constants, then after `;` its members. */
  private def enumBody[$: P](depth: Int): P[(Vector[JavaEnumConstant[Parsed]], JavaBlock[Parsed])] =
    if depth >= maxBodyDepth then P(Fail)
    else captured(P(LBRACE ~ ws ~ enumConstant(depth).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~
      (SEMI ~ gap ~ statement(depth).rep).? ~ gap ~ RBRACE)).map {
      case (range, (constants, members)) => (constants.toVector, JavaBlock(range, members.toVector.flatten))
    }

  private def enumConstant[$: P](depth: Int): P[JavaEnumConstant[Parsed]] =
    captured(P((annotation ~ ws).rep ~ NAME ~ (ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR).? ~ (ws ~ block(depth + 1)).?)).map {
      case (range, (annotations, name, arguments, body)) => JavaEnumConstant(range, name, arguments.flatten.getOrElse(Vector.empty), body, annotations.toVector)
    }

  // Expressions

  def expression[$: P]: P[JavaExpression[Parsed]] = P(lambda | assignmentExpression | conditional)

  /** Lambda bodies restart the depth count; their nesting is bounded by the source. */
  private def lambda[$: P]: P[JavaExpression[Parsed]] =
    captured(P(lambdaParameters ~ ws ~ "->" ~ ws ~ (block(0) | expression.map(value => single(JavaExpressionStatement(value.origin, value)))))).map {
      case (range, (parameters, body)) => JavaLambda(range, parameters.toVector, body)
    }

  private def lambdaParameters[$: P]: P[Seq[(String, SourceSpan)]] = {
    def untyped = captured(NAME).map((range, name) => (name, range.span))
    P(untyped.map(Seq(_)) | LPAR ~ ws ~ (parameter.map(value => (value.name, value.nameSpan)) | untyped).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR)
  }

  private def conditional[$: P]: P[JavaExpression[Parsed]] =
    P(logicalOr ~ (ws ~ "?" ~ ws ~ expression ~ ws ~ ":" ~ ws ~ expression).?).map {
      case (condition, None) => condition
      case (condition, Some((whenTrue, whenFalse))) => JavaConditional(joined(condition, whenFalse.span), condition, whenTrue, whenFalse)
    }

  private def assignmentExpression[$: P]: P[JavaExpression[Parsed]] =
    captured(P(target ~ ws ~ operator(("=" +: compoundAssignments)*) ~ ws ~ expression)).map {
      case (range, (target, symbol, value)) => JavaBinaryOperator.ofAssignment(symbol).fold[JavaExpression[Parsed]](
        JavaAssignmentExpression(range, target, value))(JavaCompoundAssignmentExpression(range, target, _, value))
    }

  private def logicalOr[$: P]: P[JavaExpression[Parsed]] = binary(logicalAnd, "||")
  private def logicalAnd[$: P]: P[JavaExpression[Parsed]] = binary(bitwiseOr, "&&")
  private def bitwiseOr[$: P]: P[JavaExpression[Parsed]] = binary(bitwiseXor, "|")
  private def bitwiseXor[$: P]: P[JavaExpression[Parsed]] = binary(bitwiseAnd, "^")
  private def bitwiseAnd[$: P]: P[JavaExpression[Parsed]] = binary(equality, "&")
  private def equality[$: P]: P[JavaExpression[Parsed]] = binary(comparison, "==", "!=")

  /** A relation, or a type test `x instanceof String` with an optional pattern variable or record pattern. */
  private def comparison[$: P]: P[JavaExpression[Parsed]] =
    P(binary(shift, "<=", ">=", "<", ">") ~ (ws1 ~ keyword("instanceof") ~ ws1 ~ pattern).?).map {
      case (value, None) => value
      case (value, Some(tested)) => JavaInstanceOf(joined(value, tested.span), value, tested)
    }

  private def shift[$: P]: P[JavaExpression[Parsed]] = binary(sum, "<<", ">>>", ">>")
  private def sum[$: P]: P[JavaExpression[Parsed]] = binary(term, "+", "-")
  private def term[$: P]: P[JavaExpression[Parsed]] = binary(factor, "*", "/", "%")

  private def factor[$: P]: P[JavaExpression[Parsed]] =
    captured(P(operator("++", "--") ~ ws ~ factor)).map { case (range, (symbol, operand)) =>
      JavaUpdate(range, operand, increment = symbol == "++", prefix = true)
    } | captured(P(operator("!", "-", "+", "~") ~ ws ~ factor)).map { case (range, (symbol, operand)) =>
      JavaUnary(range, JavaUnaryOperator.bySymbol(symbol), operand)
    } | cast | referenceCast | postfix

  /** Only primitive casts: `(name) - x` would otherwise be ambiguous with a parenthesized subtraction. */
  private def cast[$: P]: P[JavaExpression[Parsed]] =
    captured(P(LPAR ~ ws ~ primitiveJavaType ~ ws ~ RPAR ~ ws ~ factor)).map { case (range, (javaType, operand)) => JavaCast(range, javaType, operand) }

  /** `(String) value` or `(int[]) value`: the operand cannot start with `+`, `-` or `(`, so `(a) - b` stays a
    * subtraction and `(move)(40)` a call.
    */
  private def referenceCast[$: P]: P[JavaExpression[Parsed]] =
    captured(P(LPAR ~ ws ~ javaType ~ ws ~ RPAR ~ ws ~ !CharIn("+\\-(") ~ factor)).map { case (range, (javaType, operand)) =>
      JavaCast(range, javaType, operand)
    }

  /** A primary, a method reference on it (`System.out::println`) or one on an array type (`int[]::new`). */
  private def referencedPrimary[$: P]: P[JavaExpression[Parsed]] =
    captured(P(javaType.filter(_.isInstanceOf[JavaType.ArrayOf]) ~ ws ~ "::" ~ ws ~ (NAME | keyword("new").!))).map {
      case (range, (owner, name)) => JavaMethodReference(range, Left(owner), name)
    } | P(primary ~ captured(P(ws ~ "::" ~ ws ~ (NAME | keyword("new").!))).?).map {
      case (receiver, None) => receiver
      case (receiver, Some((range, name))) => JavaMethodReference(joined(receiver, range), Right(receiver), name)
    }

  private def postfix[$: P]: P[JavaExpression[Parsed]] =
    P(referencedPrimary ~ (ws ~ captured(operator("++", "--"))).rep).map { (operand, operators) =>
      operators.foldLeft(operand) { case (expression, (range, symbol)) =>
        JavaUpdate(joined(expression, range), expression, increment = symbol == "++", prefix = false)
      }
    }

  private def binary[$: P](next: => P[JavaExpression[Parsed]], symbols: String*): P[JavaExpression[Parsed]] =
    P(next ~ (ws ~ operator(symbols*) ~ ws ~ next).rep).map { case (first, rest) =>
      rest.foldLeft(first) { case (left, (symbol, right)) => JavaBinary(joined(left, right.span), left, JavaBinaryOperator.bySymbol(symbol), right) }
    }

  private def primary[$: P]: P[JavaExpression[Parsed]] = P(atom ~ trailer.rep).map { case (base, trailers) =>
    trailers.foldLeft(base)((receiver, applyTrailer) => applyTrailer(receiver))
  }

  private def atom[$: P]: P[JavaExpression[Parsed]] =
    P(switchExpression | newExpression | arrayCreation | literal | parenthesized | classLiteral | qualifiedThis | superAtom | nameAtom)

  /** `String.class`, `int[].class`, `void.class` */
  private def classLiteral[$: P]: P[JavaExpression[Parsed]] =
    captured(P((keyword("void").map(_ => JavaType.Void) | javaType) ~ ws ~ DOT ~ ws ~ keyword("class"))).map(JavaClassLiteral(_, _))

  /** `Outer.this` */
  private def qualifiedThis[$: P]: P[JavaExpression[Parsed]] =
    captured(P(qualifiedName ~ ws ~ DOT ~ ws ~ keyword("this"))).map(JavaQualifiedThis(_, _))

  private def superAtom[$: P]: P[JavaExpression[Parsed]] = captured(keyword("super")).map((range, _) => JavaSuper(range))

  private def parenthesized[$: P]: P[JavaExpression[Parsed]] =
    captured(P(LPAR ~ ws ~ expression ~ ws ~ RPAR)).map(JavaParenthesized(_, _))

  private def trailer[$: P]: P[JavaExpression[Parsed] => JavaExpression[Parsed]] = P(genericCallTrailer | attributeTrailer | callTrailer | subscriptTrailer)

  /** A call with explicit type arguments, `Collections.<String>emptyList()`. */
  private def genericCallTrailer[$: P]: P[JavaExpression[Parsed] => JavaExpression[Parsed]] =
    captured(P(ws ~ DOT ~ ws ~ typeArgumentList ~ ws ~ captured(NAME) ~ ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR)).map {
      case (range, (typeArguments, (nameRange, name), args)) => receiver =>
        JavaMethodCall(joined(receiver, range), Some(receiver), name, args.getOrElse(Vector.empty), joined(receiver, nameRange).span, typeArguments)
    }

  private def attributeTrailer[$: P]: P[JavaExpression[Parsed] => JavaExpression[Parsed]] =
    captured(P(ws ~ DOT ~ ws ~ NAME)).map((range, name) => receiver => JavaFieldAccess(joined(receiver, range), receiver, name))

  /** A call of a name or member is a method call; a call of any other value is a call on that value. */
  private def callTrailer[$: P]: P[JavaExpression[Parsed] => JavaExpression[Parsed]] =
    captured(P(ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR)).map { (range, args) => receiver =>
      val values = args.getOrElse(Vector.empty)
      val whole = joined(receiver, range)
      receiver match {
        case _: JavaThis[Parsed] => JavaConstructorCall(whole, ofSuperclass = false, values)
        case _: JavaSuper[Parsed] => JavaConstructorCall(whole, ofSuperclass = true, values)
        case JavaName(callee, name) => JavaMethodCall(whole, None, name, values, callee.span)
        case JavaFieldAccess(callee, owner, name) => JavaMethodCall(whole, Some(owner), name, values, callee.span)
        case callee => JavaCallOnValue(whole, callee, values)
      }
    }

  private def subscriptTrailer[$: P]: P[JavaExpression[Parsed] => JavaExpression[Parsed]] =
    captured(P(ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB)).map((range, index) => receiver => JavaSubscript(joined(receiver, range), receiver, index))

  private def nameAtom[$: P]: P[JavaExpression[Parsed]] =
    captured(P(keyword("this").map(_ => Option.empty[String]) | NAME.map(Option(_)))).map {
      case (range, None) => JavaThis(range)
      case (range, Some(name)) => JavaName(range, name)
    }

  /** An assignment target: a name, `this`, members of them and an optional index, e.g. `this.items[i]`. */
  private def target[$: P]: P[JavaExpression[Parsed]] =
    P(nameAtom ~ captured(P(ws ~ DOT ~ ws ~ NAME)).rep ~ captured(P(ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB)).?).map {
      case (base, members, index) =>
        val receiver = members.foldLeft(base) { case (owner, (range, name)) => JavaFieldAccess(joined(owner, range), owner, name) }
        index.fold(receiver)((range, value) => JavaSubscript(joined(receiver, range), receiver, value))
    }

  /** `new Walker(…)`, `new ArrayList<>(…)`, or an anonymous class `new Runnable() { … }`. Anonymous class bodies restart
    * the depth count, like lambda bodies.
    */
  private def newExpression[$: P]: P[JavaExpression[Parsed]] =
    captured(P(keyword("new") ~ ws1 ~ (typeArgumentList ~ ws).? ~ javaType ~ ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR ~ (ws ~ block(0)).?)).map {
      case (range, (_, typ, args, body)) => JavaNew(range, typ, args.getOrElse(Vector.empty), body)
    }

  /** `new int[3][]` or `new int[] {1, 2}`: sized dimensions, or unsized ones followed by an initializer. */
  private def arrayCreation[$: P]: P[JavaExpression[Parsed]] =
    captured(P(keyword("new") ~ ws1 ~ parameterizedOrBaseType ~ (ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB).rep ~
      (ws ~ LSQB ~ ws ~ RSQB).!.rep.map(_.size) ~ (ws ~ arrayInitializer).?)
      .filter { case (_, sized, unsized, initializer) => if sized.isEmpty then unsized > 0 && initializer.nonEmpty else initializer.isEmpty }).map {
      case (range, (base, sized, unsized, initializer)) =>
        val elementType = (0 until unsized).foldLeft(base)((element, _) => JavaType.ArrayOf(element))
        JavaArrayCreation(range, elementType, sized.toVector, initializer)
    }

  private def arrayInitializer[$: P]: P[JavaArrayInitializer[Parsed]] =
    captured(P(LBRACE ~ ws ~ (arrayInitializer | expression).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~ RBRACE)).map {
      (range, values) => JavaArrayInitializer(range, values.toVector)
    }

  // Literals keep their spelling.

  /** A literal's kind and spelling; a number outside the shared range keeps its source spelling. */
  private type LiteralRead = Either[String, (JavaLiteralKind, String)]

  private def literal[$: P]: P[JavaExpression[Parsed]] = captured(P(
    TEXT_BLOCK.map { raw =>
      val content = raw.substring(3, raw.length - 3).stripPrefix("\r\n").stripPrefix("\n")
      Right(JavaLiteralKind.Text -> it.evadid.vm.types.StringLiteral.quote(it.evadid.vm.conversion.layer.SourceText.dedent(content))): LiteralRead
    } |
      STRING_LITERAL.map(raw => Right((if raw.startsWith("'") then JavaLiteralKind.Character else JavaLiteralKind.Text) -> raw): LiteralRead) |
      NUMBER_LITERAL.!.map(raw => Right(JavaNumberLiteral.read(raw).getOrElse(JavaLiteralKind.OutOfRange -> raw)): LiteralRead) |
      P(keyword("true").!.map(_ => "true") | keyword("false").!.map(_ => "false")).map(raw => Right(JavaLiteralKind.Boolean -> raw): LiteralRead) |
      keyword("null").map(_ => Right(JavaLiteralKind.Null -> "null"): LiteralRead)
  )).map {
    case (range, Left(raw)) => JavaLiteral(range, JavaLiteralKind.OutOfRange, raw)
    case (range, Right((kind, raw))) => JavaLiteral(range, kind, raw)
  }

  // Types

  /** The whole text as one type, as written in a declaration ([[JavaProgramParser.typeOf]]). */
  def typeOnly[$: P]: P[JavaType] = P(ws ~ javaType ~ ws ~ End)

  private def javaType[$: P]: P[JavaType] = P(parameterizedOrBaseType ~ (ws ~ "[" ~ ws ~ "]").!.rep).map { (base, suffixes) =>
    suffixes.foldLeft(base)((element, _) => JavaType.ArrayOf(element))
  }

  private def parameterizedOrBaseType[$: P]: P[JavaType] = P(listType | setType | mapType | genericType | baseJavaType)

  /** `<A, B>`, also with wildcards `<? extends T>` */
  private def typeArgumentList[$: P]: P[Vector[JavaType]] =
    P(LESS ~ ws ~ (wildcard | javaType).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ GREATER).map(_.toVector)

  private def wildcard[$: P]: P[JavaType] =
    P("?" ~ (ws1 ~ (keyword("extends").map(_ => true) | keyword("super").map(_ => false)) ~ ws1 ~ javaType).?).map {
      case None => JavaType.Wildcard(None, upper = true)
      case Some((upper, bound)) => JavaType.Wildcard(Some(bound), upper)
    }

  /** Any other generic type: `TreeMap<String, Integer>`, `Map.Entry<K, V>`, `Outer<A>.Inner<B>`. */
  private def genericType[$: P]: P[JavaType] =
    P(qualifiedName ~ ws ~ typeArgumentList ~ (ws ~ DOT ~ ws ~ NAME ~ (ws ~ typeArgumentList).?).rep).map { (name, arguments, nested) =>
      nested.foldLeft[JavaType](JavaType.Generic(None, name, arguments)) { case (owner, (inner, innerArguments)) =>
        JavaType.Generic(Some(owner), inner, innerArguments.getOrElse(Vector.empty))
      }
    }

  /** `List<T>` and `ArrayList<T>`; the diamond `ArrayList<>` of a construction leaves the item type to the declaration. */
  private def listType[$: P]: P[JavaType] =
    P(StringIn("java.util.ArrayList", "java.util.List", "ArrayList", "List").! ~ ws ~ LESS ~ ws ~ javaType.? ~ ws ~ GREATER)
      .map((collection, element) => JavaType.ListOf(collection, element))

  /** `Set<T>`, `HashSet<T>` and `LinkedHashSet<T>`; the diamond `HashSet<>` leaves the item type to the declaration. */
  private def setType[$: P]: P[JavaType] =
    P(StringIn("java.util.LinkedHashSet", "java.util.HashSet", "java.util.Set", "LinkedHashSet", "HashSet", "Set").! ~ ws ~ LESS ~ ws ~ javaType.? ~ ws ~ GREATER)
      .map((collection, element) => JavaType.SetOf(collection, element))

  /** `Map<K, V>`, `HashMap<K, V>` and `LinkedHashMap<K, V>`; the diamond `HashMap<>` leaves the types to the declaration. */
  private def mapType[$: P]: P[JavaType] =
    P(StringIn("java.util.LinkedHashMap", "java.util.HashMap", "java.util.Map", "LinkedHashMap", "HashMap", "Map").! ~ ws ~ LESS ~ ws ~ (javaType ~ ws ~ COMMA ~ ws ~ javaType).? ~ ws ~ GREATER)
      .map((collection, types) => JavaType.MapOf(collection, types))

  private def baseJavaType[$: P]: P[JavaType] = P(
    primitiveJavaType |
      keyword("String").map(_ => JavaType.Text) |
      keyword("void").map(_ => JavaType.Void) |
      qualifiedName.map(JavaType.Named(_))
  )

  private def primitiveJavaType[$: P]: P[JavaType] =
    P(StringIn("boolean", "byte", "short", "int", "long", "float", "double", "char").! ~ !ID_CONTINUE)
      .map(spelling => JavaType.Primitive.values.find(_.spelling == spelling).get)
}
