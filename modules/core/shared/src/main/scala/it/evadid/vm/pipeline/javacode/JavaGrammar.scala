package it.evadid.vm.pipeline.javacode

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.parsing.generic.CodeLexer.{ASSIGN, COMMA, DOT, GREATER, LBRACE, LESS, LPAR, LSQB, RBRACE, RPAR, RSQB, SEMI}
import it.evadid.vm.parsing.java.clean.JavaLexer.*
import it.evadid.vm.parsing.source.{SourceLines, SourceSpan}

/** Module 2: the Java grammar. It reads any text: unreadable statements become [[JavaUnparsable]] nodes (up to the next
  * `;` or `}`), and valid Java without a shared form becomes [[JavaUnsupportedStatement]]/[[JavaUnsupportedExpression]]
  * nodes with the reason. Those recognizer rules run after the supported forms and before the unparsable fallback, so
  * broken text stays unparsable.
  */
private[javacode] final class JavaGrammar(source: String) {
  private val lines = SourceLines(source)
  private val maxBodyDepth = 32
  private val unreadable = JavaProgramParser.unreadableStatement

  private def span(start: Int, end: Int): SourceSpan = lines.span(start, end)

  private def captured[A, $: P](rule: => P[A]): P[(SourceSpan, A)] =
    P(Index ~ rule ~ Index).map((start, value, end) => (span(start, end), value))

  private def joined(left: JavaAstElement, right: SourceSpan): SourceSpan = span(left.span.start, right.end)

  private def respan(statement: JavaStatement, range: SourceSpan): JavaStatement = statement match {
    case value: JavaVariableDeclaration => value.copy(span = range)
    case value: JavaAssignment => value.copy(span = range)
    case value: JavaExpressionStatement => value.copy(span = range)
    case other => other
  }

  private def ws[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep)
  private def ws1[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep(1))

  /** Space between statements; line comments are statements of their own. */
  private def gap[$: P]: P[Unit] = P((WS | BLOCK_COMMENT).rep)

  private def comment[$: P]: P[JavaStatement] =
    captured(P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0).!)).map((range, text) => JavaComment(range, text.trim))

  // Module

  /** Statements, and stray closing braces as unparsable text: every text is read. */
  def compilationUnit[$: P]: P[JavaCompilationUnit] =
    captured(P(gap ~ (statement(0) | strayBrace).rep ~ gap ~ End)).map((range, statements) => JavaCompilationUnit(range, statements.toVector))

  private def strayBrace[$: P]: P[JavaStatement] = captured(P(RBRACE)).map((range, _) => JavaUnparsable(range, unreadable))

  def block[$: P](depth: Int): P[JavaBlock] =
    if depth >= maxBodyDepth then P(Fail)
    else captured(P(LBRACE ~ gap ~ statement(depth).rep ~ gap ~ RBRACE)).map((range, statements) => JavaBlock(range, statements.toVector))

  private def arguments[$: P]: P[Vector[JavaExpression]] = P(expression.rep(sep = ws ~ COMMA ~ ws)).map(_.toVector)

  private def parameters[$: P]: P[Vector[JavaVariableDeclaration]] = P(parameter.rep(sep = ws ~ COMMA ~ ws)).map(_.toVector)

  // Statements

  def statement[$: P](depth: Int): P[JavaStatement] =
    P(gap ~ (comment | typeDeclaration(depth) | compoundStatement(depth) | simpleStatement | unsupportedStatement(depth) | unparsable) ~ gap)

  private def simpleStatement[$: P]: P[JavaStatement] = P(
    packageStatement | importStatement | returnStatement | throwStatement | yieldStatement | breakStatement | continueStatement |
      variableDeclaration | assignment | expressionStatement | emptyStatement
  )

  private def compoundStatement[$: P](depth: Int): P[JavaStatement] =
    P(classDef(depth) | methodDef(depth) | ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | unsupportedTry | tryStatement(depth))

  private def single(statement: JavaStatement): JavaBlock = JavaBlock(statement.span, Vector(statement))

  private def statementBody[$: P](depth: Int): P[JavaBlock] =
    if depth >= maxBodyDepth then P(Fail)
    else P(block(depth) | P(ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | unsupportedTry | tryStatement(depth) |
      returnStatement | throwStatement | breakStatement | continueStatement | assignment | expressionStatement | emptyStatement).map(single))

  private def emptyStatement[$: P]: P[JavaStatement] = captured(P(SEMI)).map((range, _) => JavaEmptyStatement(range))

  /** A lambda is no statement of its own: `a -> b;` stays unparsable. */
  private def expressionStatement[$: P]: P[JavaStatement] =
    captured(P(!(lambdaParameters ~ ws ~ "->") ~ expression ~ ws ~ SEMI)).map(JavaExpressionStatement(_, _))

  private def unparsable[$: P]: P[JavaStatement] =
    captured(P((!SEMI ~ !RBRACE ~ AnyChar).rep(1) ~ SEMI.?)).map((range, _) => JavaUnparsable(range, unreadable))

  private def packageStatement[$: P]: P[JavaStatement] =
    captured(P(keyword("package") ~ ws1 ~ qualifiedName ~ ws ~ SEMI)).map(JavaPackage(_, _))

  private def importStatement[$: P]: P[JavaStatement] =
    captured(P(keyword("import") ~ ws1 ~ (keyword("static").! ~ ws1).? ~ qualifiedName ~ (DOT ~ "*".!).? ~ ws ~ SEMI)).map {
      case (range, (isStatic, name, all)) => JavaImport(range, name, isStatic.nonEmpty, all.nonEmpty)
    }

  private def returnStatement[$: P]: P[JavaStatement] =
    captured(P(keyword("return") ~ (ws1 ~ expression).? ~ ws ~ SEMI)).map(JavaReturn(_, _))

  private def throwStatement[$: P]: P[JavaStatement] =
    captured(P(keyword("throw") ~ ws1 ~ expression ~ ws ~ SEMI)).map(JavaThrow(_, _))

  private def yieldStatement[$: P]: P[JavaStatement] =
    captured(P(keyword("yield") ~ ws1 ~ expression ~ ws ~ SEMI)).map(JavaYield(_, _))

  private def breakStatement[$: P]: P[JavaStatement] = captured(P(keyword("break") ~ ws ~ SEMI)).map((range, _) => JavaBreak(range))

  private def continueStatement[$: P]: P[JavaStatement] = captured(P(keyword("continue") ~ ws ~ SEMI)).map((range, _) => JavaContinue(range))

  private def ifStatement[$: P](depth: Int): P[JavaStatement] =
    captured(P(keyword("if") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1) ~
      (ws ~ keyword("else") ~ ws ~ statementBody(depth + 1)).?)).map {
      case (range, (condition, thenBlock, elseBlock)) => JavaIf(range, condition, thenBlock, elseBlock)
    }

  private def whileStatement[$: P](depth: Int): P[JavaStatement] =
    captured(P(keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (condition, body)) => JavaWhile(range, condition, body)
    }

  private def doWhileStatement[$: P](depth: Int): P[JavaStatement] =
    captured(P(keyword("do") ~ ws ~ statementBody(depth + 1) ~ ws ~ keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ SEMI)).map {
      case (range, (body, condition)) => JavaDoWhile(range, body, condition)
    }

  private def forEachStatement[$: P](depth: Int): P[JavaStatement] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ parameter ~ ws ~ ":" ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (variable, iterable, body)) => JavaForEach(range, variable, iterable, body)
    }

  private def switchStatement[$: P](depth: Int): P[JavaStatement] =
    captured(switchParts(depth)).map { case (range, (selector, cases)) => JavaSwitch(range, selector, cases) }

  /** Switch expression bodies restart the depth count, like lambda bodies. */
  private def switchExpression[$: P]: P[JavaExpression] =
    captured(switchParts(0)).map { case (range, (selector, cases)) => JavaSwitchExpression(range, selector, cases) }

  private def switchParts[$: P](depth: Int): P[(JavaExpression, Vector[JavaSwitchCase])] =
    if depth >= maxBodyDepth then P(Fail)
    else P(keyword("switch") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ LBRACE ~ switchCase(depth + 1).rep ~ ws ~ RBRACE)
      .map((selector, cases) => (selector, cases.toVector))

  private def switchLabel[$: P]: P[Vector[JavaExpression]] =
    P(keyword("case") ~ ws1 ~ (casePattern | conditional).rep(1, sep = ws ~ COMMA ~ ws).map(_.toVector) |
      keyword("default").map(_ => Vector.empty))

  /** A type or record pattern with an optional `when` guard, or `default` after `case null`. */
  private def casePattern[$: P]: P[JavaExpression] = unsupportedExpression(P(
    P(anyType ~ ((ws1 ~ NAME).map(_ => ()) | ws ~ parens) ~ (ws1 ~ "when" ~ !ID_CONTINUE ~ ws1 ~ expression).?)
      .map(_ => "Patterns in switch labels are not supported.") |
      keyword("default").map(_ => "case default is not supported.")))

  /** `case 1, 2: ...` up to the next label, or `case 1 -> ...` with one statement or block. */
  private def switchCase[$: P](depth: Int): P[JavaSwitchCase] =
    P(ws ~ captured(P(switchLabel ~ ws ~ (
      P("->" ~ ws ~ (block(depth) | P(throwStatement | expressionStatement).map(single))) |
        captured(P(":" ~ (ws ~ !(keyword("case") | keyword("default")) ~ statement(depth)).rep)).map((range, statements) =>
          JavaBlock(range, statements.toVector))
    )))).map { case (range, (labels, body)) => JavaSwitchCase(range, labels, body) }

  private def forStatement[$: P](depth: Int): P[JavaStatement] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ forInit.? ~ ws ~ SEMI ~ ws ~ expression.? ~ ws ~ SEMI ~ ws ~
      expression.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (init, condition, update, body)) => JavaFor(range, init.getOrElse(Vector.empty), condition, update.toVector, body)
    }

  private def forInit[$: P]: P[Vector[JavaStatement]] =
    P(variableDeclarationNoSemi.map(Vector(_)) |
      (assignmentNoSemi | expression.map(value => JavaExpressionStatement(value.span, value))).rep(1, sep = ws ~ COMMA ~ ws).map(_.toVector))

  private def tryStatement[$: P](depth: Int): P[JavaStatement] =
    captured(P(keyword("try") ~ ws ~ block(depth + 1) ~ catchClause(depth + 1).rep ~ (ws ~ keyword("finally") ~ ws ~ block(depth + 1)).?)).map {
      case (range, (body, catches, last)) => JavaTry(range, body, catches.toVector, last)
    }

  private def catchClause[$: P](depth: Int): P[JavaCatchClause] =
    P(ws ~ captured(P(keyword("catch") ~ ws ~ LPAR ~ ws ~ parameter ~ ws ~ RPAR ~ ws ~ block(depth)))).map {
      case (range, (parameter, body)) => JavaCatchClause(range, parameter, body)
    }

  // Declarations and assignments

  private def modifiers[$: P]: P[Vector[JavaModifier]] = P((modifier ~ ws1).rep).map(_.flatMap(JavaModifier.bySpelling).toVector)

  private def variableDeclaration[$: P]: P[JavaStatement] =
    captured(P(variableDeclarationNoSemi ~ ws ~ SEMI)).map((range, value) => respan(value, range))

  private def variableDeclarationNoSemi[$: P]: P[JavaVariableDeclaration] =
    captured(P(modifiers ~ javaType ~ ws ~ NAME ~ (ws ~ ASSIGN ~ ws ~ (arrayInitializer | expression)).?)).map {
      case (range, (mods, typ, name, value)) => JavaVariableDeclaration(range, name, typ, value, mods)
    }

  private def parameter[$: P]: P[JavaVariableDeclaration] =
    captured(P(modifiers ~ javaType ~ ws ~ NAME)).map { case (range, (mods, typ, name)) => JavaVariableDeclaration(range, name, typ, None, mods) }

  private def assignment[$: P]: P[JavaStatement] =
    captured(P(assignmentNoSemi ~ ws ~ SEMI)).map((range, value) => respan(value, range))

  private def assignmentNoSemi[$: P]: P[JavaStatement] =
    captured(P(target ~ ws ~ (operator(compoundAssignments*) | ASSIGN.!) ~ ws ~ expression)).map {
      case (range, (target, symbol, value)) => JavaAssignment(range, target, JavaBinaryOperator.ofAssignment(symbol), value)
    }

  /** `x op= y`; the unsigned shift `>>>=` has an operator too, which later steps reject. */
  private val compoundAssignments = Seq("+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", ">>>=")

  private def methodNameAndType[$: P]: P[(Option[JavaType], String)] =
    P((javaType ~ ws1 ~ NAME).map((typ, name) => (Some(typ), name)) | NAME.map(name => (None, name)))

  private def methodDef[$: P](depth: Int): P[JavaStatement] =
    captured(P(modifiers ~ methodNameAndType ~ ws ~ LPAR ~ ws ~ parameters.? ~ ws ~ RPAR ~ ws ~ block(depth + 1))).map {
      case (range, (mods, (returnType, name), params, body)) => JavaMethodDef(range, name, mods, returnType, params.getOrElse(Vector.empty), body)
    }

  private def classDef[$: P](depth: Int): P[JavaStatement] =
    captured(P(modifiers ~ keyword("class") ~ ws1 ~ NAME ~ (ws1 ~ keyword("extends") ~ ws1 ~ javaType).? ~
      (ws1 ~ keyword("implements") ~ ws1 ~ javaType.rep(1, sep = ws ~ COMMA ~ ws)).? ~ ws ~ block(depth + 1))).map {
      case (range, (mods, name, extended, implemented, body)) =>
        JavaClassDef(range, name, mods, extended, implemented.map(_.toVector).getOrElse(Vector.empty), body)
    }

  // Valid syntax without a shared form

  private def unsupportedStatement[$: P](depth: Int): P[JavaStatement] =
    if depth >= maxBodyDepth then P(Fail)
    else P(annotated(depth) | synchronizedBlock | classDeclaration(depth) | methodDeclaration | initializerBlock |
      labeledStatement(depth) | labeledJump | assertStatement | declarations)

  private def unsupported[$: P](rule: => P[String]): P[JavaStatement] =
    captured(rule).map((range, reason) => JavaUnsupportedStatement(range, reason))

  /** An unsupported declaration with what it declares. */
  private def unsupportedDeclaration[$: P](rule: => P[(String, JavaDeclarationOutline)]): P[JavaStatement] =
    captured(rule).map { case (range, (reason, outline)) => JavaUnsupportedStatement(range, reason, Some(outline)) }

  private def known(modifiers: Seq[String]): Vector[JavaModifier] = modifiers.flatMap(JavaModifier.bySpelling).toVector

  /** The statements of the body `{…}` at `[start, end)` when they read up to its closing brace. The body is read
    * apart, so the declaration's own reading stays that of its balanced braces.
    */
  private def bodyStatements(start: Int, end: Int, depth: Int): Vector[JavaStatement] =
    if depth + 1 >= maxBodyDepth then Vector.empty
    else fastparse.parse(source, context => block(depth + 1)(using context), startIndex = start) match {
      case Parsed.Success(body, index) if index == end => body.statements
      case _ => Vector.empty
    }

  private def unsupportedExpression[$: P](rule: => P[String]): P[JavaExpression] =
    captured(rule).map((range, reason) => JavaUnsupportedExpression(range, reason))

  /** `open` … `close` with nested pairs, literals and comments skipped. */
  private def balanced[$: P](open: String, close: String): P[Unit] =
    P(open ~ (TEXT_BLOCK.map(_ => ()) | STRING_LITERAL.map(_ => ()) | LINE_COMMENT | BLOCK_COMMENT | balanced(open, close) |
      (!close ~ !open ~ AnyChar)).rep ~ close)

  private def braces[$: P]: P[Unit] = balanced("{", "}")
  private def parens[$: P]: P[Unit] = balanced("(", ")")

  private def typeArguments[$: P]: P[Unit] =
    P(LESS ~ ws ~ (P("?" ~ (ws1 ~ (keyword("extends") | keyword("super")) ~ ws1 ~ anyType).?) | anyType).rep(sep = ws ~ COMMA ~ ws) ~
      ws ~ GREATER)

  private def typeParameters[$: P]: P[Unit] =
    P(LESS ~ ws ~ ((annotation ~ ws).rep ~ NAME ~ (ws1 ~ keyword("extends") ~ ws1 ~ anyType.rep(1, sep = ws ~ "&" ~ ws)).?)
      .rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ GREATER).map(_ => ())

  /** Any Java type, also those without a shared form: `Map<String, List<Integer>>`, `Map.Entry<K, V>`, `int[]`. */
  private def anyType[$: P]: P[Unit] =
    P((primitiveJavaType.map(_ => ()) | P(NAME ~ (ws ~ typeArguments).? ~ (ws ~ DOT ~ ws ~ NAME ~ (ws ~ typeArguments).?).rep).map(_ => ())) ~
      (ws ~ LSQB ~ ws ~ RSQB).rep)

  private def annotation[$: P]: P[Unit] = P("@" ~ ws ~ !keyword("interface") ~ qualifiedName ~ (ws ~ parens).?).map(_ => ())

  /** Modifiers and annotations, each as written. */
  private def declarationModifiers[$: P]: P[Seq[String]] =
    P((annotation.! ~ ws | StringIn("public", "private", "protected", "static", "final", "abstract", "synchronized", "native",
      "transient", "volatile", "strictfp", "default", "sealed", "non-sealed").! ~ !ID_CONTINUE ~ ws1).rep)

  private def modifierReason(modifiers: Seq[String]): Option[String] = modifiers.find(JavaModifier.bySpelling(_).isEmpty).map(modifier =>
    if modifier.startsWith("@") then "Annotations are not supported." else s"The modifier $modifier is not supported.")

  /** Whether the supported grammar reads this type: no type arguments other than those of `List`, `ArrayList`, `Set`,
    * `HashSet` (one each), `Map` and `HashMap` (two each).
    */
  private def readableType(text: String): Boolean = {
    val single = """(?:java\.util\.)?(?:(?:Array)?List|(?:Hash)?Set)\s*<(.*)>\s*((?:\[\s*\]\s*)*)""".r
    val pair = """(?:java\.util\.)?(?:Hash)?Map\s*<(.*)>\s*((?:\[\s*\]\s*)*)""".r
    text.trim match {
      case single(inner, _) => inner.isBlank || readableType(inner)
      case pair(inner, _) => inner.isBlank || typeArguments(inner).size == 2 && typeArguments(inner).forall(readableType)
      case other => !other.contains('<')
    }
  }

  /** The comma-separated type arguments of `text`, not splitting nested ones. */
  private def typeArguments(text: String): Seq[String] = {
    val depths = text.scanLeft(0)((depth, char) => if char == '<' then depth + 1 else if char == '>' then depth - 1 else depth)
    val commas = text.indices.filter(index => text(index) == ',' && depths(index) == 0)
    (-1 +: commas).zip(commas :+ text.length).map((from, to) => text.substring(from + 1, to))
  }

  private def typeReason(text: String): Option[String] =
    Option.when(!readableType(text))(s"The generic type ${text.trim} is not supported; only List, ArrayList, Set, HashSet, Map and HashMap take type arguments.")

  /** `interface`, `enum`, `record` and `@interface` declarations, tried before the supported forms, which would read
    * `record Point(int x) {}` as a method. The members of interfaces are kept in the outline.
    */
  private def typeDeclaration[$: P](depth: Int): P[JavaStatement] = unsupportedDeclaration(P(declarationModifiers ~
    (keyword("interface").map(_ => "interface") | keyword("enum").map(_ => "enum") | P("record" ~ !ID_CONTINUE).map(_ => "record") |
      P("@" ~ ws ~ keyword("interface")).map(_ => "@interface")) ~
    ws1 ~ NAME ~ (supertypes | (parens | !CharIn("{};") ~ AnyChar).rep.map(_ => Supertypes(Vector.empty, Vector.empty))) ~
    Index ~ braces ~ Index).map { case (modifiers, keyword, name, types, start, end) =>
      val kind = keyword match {
        case "interface" => "Interfaces"
        case "enum" => "Enums"
        case "record" => "Records"
        case _ => "Annotation types"
      }
      (s"$kind are not supported.", JavaDeclarationOutline.TypeDeclaration(keyword, name, known(modifiers), types.extended, types.implemented,
        if keyword == "interface" then bodyStatements(start, end, depth) else Vector.empty))
    })

  private final case class Supertypes(extended: Vector[String], implemented: Vector[String])

  /** Type parameters and the `extends`, `implements` and `permits` clauses of a type declaration, up to its body. */
  private def supertypes[$: P]: P[Supertypes] =
    P((ws ~ typeParameters).? ~ (ws1 ~ keyword("extends") ~ ws1 ~ anyType.!.rep(1, sep = ws ~ COMMA ~ ws)).? ~
      (ws1 ~ keyword("implements") ~ ws1 ~ anyType.!.rep(1, sep = ws ~ COMMA ~ ws)).? ~
      (ws1 ~ "permits" ~ !ID_CONTINUE ~ ws1 ~ anyType.rep(1, sep = ws ~ COMMA ~ ws)).? ~ ws ~ &(LBRACE)).map((extended, implemented) =>
      Supertypes(extended.toVector.flatten, implemented.toVector.flatten))

  private def annotated[$: P](depth: Int): P[JavaStatement] = unsupportedDeclaration(P((annotation ~ ws).rep(1) ~
    (compoundStatement(depth) | simpleStatement | unsupportedStatement(depth + 1))).map(statement =>
    ("Annotations are not supported.", JavaDeclarationOutline.Annotated(statement))))

  private def synchronizedBlock[$: P]: P[JavaStatement] =
    unsupported(P(keyword("synchronized") ~ ws ~ parens ~ ws ~ braces).map(_ => "synchronized blocks are not supported."))

  /** A class with type parameters, generic supertypes, `permits` or other modifiers. */
  private def classDeclaration[$: P](depth: Int): P[JavaStatement] = unsupportedDeclaration(P(declarationModifiers ~ keyword("class") ~ ws1 ~
    NAME ~ (ws ~ typeParameters).!.? ~ (ws1 ~ keyword("extends") ~ ws1 ~ anyType.!).? ~
    (ws1 ~ keyword("implements") ~ ws1 ~ anyType.!.rep(1, sep = ws ~ COMMA ~ ws)).? ~
    (ws1 ~ "permits" ~ !ID_CONTINUE ~ ws1 ~ anyType.rep(1, sep = ws ~ COMMA ~ ws)).!.? ~ ws ~ Index ~ braces ~ Index).map {
      case (modifiers, name, parameters, extended, implemented, permits, start, end) =>
        parameters.map(_ => "Generic classes are not supported.")
          .orElse(permits.map(_ => "Sealed classes are not supported."))
          .orElse((extended.toSeq ++ implemented.toSeq.flatten).flatMap(typeReason).headOption)
          .orElse(modifierReason(modifiers))
          .map(_ -> JavaDeclarationOutline.TypeDeclaration("class", name, known(modifiers), extended.toVector,
            implemented.toVector.flatten, bodyStatements(start, end, depth)))
    }.filter(_.nonEmpty).map(_.get))

  private final case class FormalParameter(modifiers: Seq[String], typeText: String, varargs: Boolean, name: String, brackets: Boolean) {
    def outline: JavaDeclarationOutline.Parameter =
      JavaDeclarationOutline.Parameter(name, typeText + (if brackets then "[]" else "") + (if varargs then "..." else ""))
  }

  private def formalParameter[$: P]: P[FormalParameter] =
    P(declarationModifiers ~ anyType.! ~ (ws ~ "...").!.? ~ ws ~ NAME ~ (ws ~ LSQB ~ ws ~ RSQB).!.rep).map {
      case (modifiers, typeText, varargs, name, brackets) => FormalParameter(modifiers, typeText, varargs.nonEmpty, name, brackets.nonEmpty)
    }

  /** A method or constructor with type parameters, a `throws` clause, varargs, generic types, other modifiers or no
    * body.
    */
  private def methodDeclaration[$: P]: P[JavaStatement] = unsupportedDeclaration(P(declarationModifiers ~ (typeParameters ~ ws).!.? ~
    ((keyword("void") | anyType).! ~ ws1).? ~ NAME ~ ws ~ LPAR ~ ws ~ formalParameter.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR ~
    (ws ~ LSQB ~ ws ~ RSQB).!.rep ~ (ws ~ keyword("throws") ~ ws1 ~ anyType.rep(1, sep = ws ~ COMMA ~ ws)).!.? ~ ws ~
    (braces.map(_ => true) | SEMI.map(_ => false))).map {
      case (modifiers, parameters, returnType, name, formals, brackets, throws, hasBody) =>
        if !hasBody && returnType.isEmpty then None
        else parameters.map(_ => "Generic methods are not supported.")
          .orElse(throws.map(_ => "throws clauses are not supported."))
          .orElse(Option.when(formals.exists(_.varargs))("Variable arguments (...) are not supported."))
          .orElse(Option.when(brackets.nonEmpty || formals.exists(_.brackets))("Array brackets after a name are not supported; write them after the type."))
          .orElse(Option.when(!hasBody)("Methods without a body are not supported."))
          .orElse((returnType.filter(_ != "void").toSeq ++ formals.map(_.typeText)).flatMap(typeReason).headOption)
          .orElse((modifiers +: formals.map(_.modifiers)).flatMap(modifierReason).headOption)
          .map(_ -> JavaDeclarationOutline.Method(name, known(modifiers), returnType, formals.map(_.outline).toVector, hasBody))
    }.filter(_.nonEmpty).map(_.get))

  private def initializerBlock[$: P]: P[JavaStatement] = unsupported(P((keyword("static") ~ ws).!.? ~ braces).map {
    case Some(_) => "Static initializer blocks are not supported."
    case None => "Nested blocks and instance initializers are not supported."
  })

  private def labeledStatement[$: P](depth: Int): P[JavaStatement] = unsupported(P(NAME ~ ws ~ ":" ~ !":" ~ ws ~
    (compoundStatement(depth + 1) | simpleStatement | unsupportedStatement(depth + 1))).map(_ => "Labeled statements are not supported."))

  private def labeledJump[$: P]: P[JavaStatement] = unsupported(P((keyword("break") | keyword("continue")) ~ ws1 ~ NAME ~ ws ~ SEMI)
    .map(_ => "break and continue with a label are not supported."))

  private def assertStatement[$: P]: P[JavaStatement] = unsupported(P(keyword("assert") ~ ws ~ expression ~
    (ws ~ ":" ~ ws ~ expression).? ~ ws ~ SEMI).map(_ => "assert statements are not supported."))

  /** try-with-resources and multi-catch (`catch (A | B e)`), tried before the supported `try`. */
  private def unsupportedTry[$: P]: P[JavaStatement] = unsupported(P(keyword("try") ~ ws ~ (parens ~ ws).!.? ~ braces ~
    (ws ~ keyword("catch") ~ ws ~ LPAR ~ ws ~ declarationModifiers ~ anyType.!.rep(1, sep = ws ~ "|" ~ ws) ~ ws ~ NAME ~ ws ~ RPAR ~ ws ~ braces)
      .map((_, types, _) => types.size).rep ~ (ws ~ keyword("finally") ~ ws ~ braces).?).map {
      case (Some(_), _) => Some("try-with-resources is not supported.")
      case (None, catches) => Option.when(catches.exists(_ > 1))("Catching several exception types in one clause is not supported.")
    }.filter(_.nonEmpty).map(_.get))

  /** A declared name and whether brackets follow it. */
  private def declarator[$: P]: P[(String, Boolean)] =
    P(NAME ~ (ws ~ LSQB ~ ws ~ RSQB).!.rep ~ (ws ~ ASSIGN ~ ws ~ (arrayInitializer | expression)).?).map((name, brackets, _) => (name, brackets.nonEmpty))

  /** Several variables in one declaration, brackets after a name, generic types or other modifiers. */
  private def declarations[$: P]: P[JavaStatement] = unsupportedDeclaration(P(declarationModifiers ~ anyType.! ~ ws ~
    declarator.rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ SEMI).map {
      case (modifiers, typeText, declarators) =>
        Option.when(declarators.size > 1)("Declaring several variables in one statement is not supported.")
          .orElse(Option.when(declarators.exists(_._2))("Array brackets after a name are not supported; write them after the type."))
          .orElse(typeReason(typeText))
          .orElse(modifierReason(modifiers))
          .map(_ -> JavaDeclarationOutline.Fields(known(modifiers), typeText, declarators.map(_._1).toVector))
    }.filter(_.nonEmpty).map(_.get))

  // Expressions

  def expression[$: P]: P[JavaExpression] = P(lambda | assignmentExpression | conditional)

  /** Lambda bodies restart the depth count; their nesting is bounded by the source. */
  private def lambda[$: P]: P[JavaExpression] =
    captured(P(lambdaParameters ~ ws ~ "->" ~ ws ~ (block(0) | expression.map(value => single(JavaExpressionStatement(value.span, value)))))).map {
      case (range, (parameters, body)) => JavaLambda(range, parameters.toVector, body)
    }

  private def lambdaParameters[$: P]: P[Seq[String]] =
    P(NAME.map(Seq(_)) | LPAR ~ ws ~ (parameter.map(_.name) | NAME).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR)

  private def conditional[$: P]: P[JavaExpression] =
    P(logicalOr ~ (ws ~ "?" ~ ws ~ expression ~ ws ~ ":" ~ ws ~ expression).?).map {
      case (condition, None) => condition
      case (condition, Some((whenTrue, whenFalse))) => JavaConditional(joined(condition, whenFalse.span), condition, whenTrue, whenFalse)
    }

  private def assignmentExpression[$: P]: P[JavaExpression] =
    captured(P(target ~ ws ~ operator(("=" +: compoundAssignments)*) ~ ws ~ expression)).map {
      case (range, (target, symbol, value)) => JavaAssignmentExpression(range, target, JavaBinaryOperator.ofAssignment(symbol), value)
    }

  private def logicalOr[$: P]: P[JavaExpression] = binary(logicalAnd, "||")
  private def logicalAnd[$: P]: P[JavaExpression] = binary(bitwiseOr, "&&")
  private def bitwiseOr[$: P]: P[JavaExpression] = binary(bitwiseXor, "|")
  private def bitwiseXor[$: P]: P[JavaExpression] = binary(bitwiseAnd, "^")
  private def bitwiseAnd[$: P]: P[JavaExpression] = binary(equality, "&")
  private def equality[$: P]: P[JavaExpression] = binary(comparison, "==", "!=")

  /** A relation, or a type test `x instanceof String` (with an optional pattern variable), which has no shared form. */
  private def comparison[$: P]: P[JavaExpression] =
    P(binary(shift, "<=", ">=", "<", ">") ~
      captured(P(ws1 ~ keyword("instanceof") ~ ws1 ~ (keyword("final") ~ ws1).? ~ anyType ~ (ws ~ parens).? ~ (ws1 ~ NAME).?)).?).map {
      case (value, None) => value
      case (value, Some((range, _))) => JavaUnsupportedExpression(joined(value, range), "instanceof is not supported.")
    }

  private def shift[$: P]: P[JavaExpression] = binary(sum, "<<", ">>>", ">>")
  private def sum[$: P]: P[JavaExpression] = binary(term, "+", "-")
  private def term[$: P]: P[JavaExpression] = binary(factor, "*", "/", "%")

  private def factor[$: P]: P[JavaExpression] =
    captured(P(operator("++", "--") ~ ws ~ factor)).map { case (range, (symbol, operand)) =>
      JavaUpdate(range, operand, increment = symbol == "++", prefix = true)
    } | captured(P(operator("!", "-", "+", "~") ~ ws ~ factor)).map { case (range, (symbol, operand)) =>
      JavaUnary(range, JavaUnaryOperator.bySymbol(symbol), operand)
    } | cast | referenceCast | postfix

  /** Only primitive casts: `(name) - x` would otherwise be ambiguous with a parenthesized subtraction. */
  private def cast[$: P]: P[JavaExpression] =
    captured(P(LPAR ~ ws ~ primitiveJavaType ~ ws ~ RPAR ~ ws ~ factor)).map { case (range, (javaType, operand)) => JavaCast(range, javaType, operand) }

  /** `(String) value` or `(int[]) value`: the operand cannot start with `+`, `-` or `(`, so `(a) - b` stays a
    * subtraction and `(move)(40)` a call.
    */
  private def referenceCast[$: P]: P[JavaExpression] =
    captured(P(LPAR ~ ws ~ javaType ~ ws ~ RPAR ~ ws ~ !CharIn("+\\-(") ~ factor)).map { case (range, (javaType, operand)) =>
      JavaCast(range, javaType, operand)
    }

  /** A primary, a method reference on it (`System.out::println`) or one on an array type (`int[]::new`). */
  private def referencedPrimary[$: P]: P[JavaExpression] =
    captured(P(javaType.filter(_.isInstanceOf[JavaType.ArrayOf]) ~ ws ~ "::" ~ ws ~ (NAME | keyword("new").!))).map {
      case (range, (owner, name)) => JavaMethodReference(range, Left(owner), name)
    } | P(primary ~ captured(P(ws ~ "::" ~ ws ~ (NAME | keyword("new").!))).?).map {
      case (receiver, None) => receiver
      case (receiver, Some((range, name))) => JavaMethodReference(joined(receiver, range), Right(receiver), name)
    }

  private def postfix[$: P]: P[JavaExpression] =
    P(referencedPrimary ~ (ws ~ captured(operator("++", "--"))).rep).map { (operand, operators) =>
      operators.foldLeft(operand) { case (expression, (range, symbol)) =>
        JavaUpdate(joined(expression, range), expression, increment = symbol == "++", prefix = false)
      }
    }

  private def binary[$: P](next: => P[JavaExpression], symbols: String*): P[JavaExpression] =
    P(next ~ (ws ~ operator(symbols*) ~ ws ~ next).rep).map { case (first, rest) =>
      rest.foldLeft(first) { case (left, (symbol, right)) => JavaBinary(joined(left, right.span), left, JavaBinaryOperator.bySymbol(symbol), right) }
    }

  private def primary[$: P]: P[JavaExpression] = P(unsupportedPrimary | P(atom ~ trailer.rep).map { case (base, trailers) =>
    trailers.foldLeft(base)((receiver, applyTrailer) => applyTrailer(receiver))
  })

  /** `super`, constructor chaining `this(...)`, class literals, qualified `this` and explicit type arguments, with
    * their trailers.
    */
  private def unsupportedPrimary[$: P]: P[JavaExpression] = unsupportedExpression(P((
    keyword("super").map(_ => "super is not supported.") |
      P(keyword("this") ~ &(ws ~ LPAR)).map(_ => "Calling another constructor with this(...) is not supported.") |
      P((keyword("void") | anyType) ~ ws ~ DOT ~ ws ~ keyword("class")).map(_ => "Class literals are not supported.") |
      P(qualifiedName ~ ws ~ DOT ~ ws ~ keyword("this")).map(_ => "Qualified this is not supported.") |
      P(qualifiedName ~ ws ~ DOT ~ ws ~ typeArguments ~ ws ~ NAME).map(_ => "Explicit type arguments are not supported.")
  ) ~ trailer.rep).map(_._1))

  private def atom[$: P]: P[JavaExpression] = P(switchExpression | newExpression | arrayCreation | literal | parenthesized | nameAtom)

  private def parenthesized[$: P]: P[JavaExpression] =
    captured(P(LPAR ~ ws ~ expression ~ ws ~ RPAR)).map(JavaParenthesized(_, _))

  private def trailer[$: P]: P[JavaExpression => JavaExpression] = P(attributeTrailer | callTrailer | subscriptTrailer)

  private def attributeTrailer[$: P]: P[JavaExpression => JavaExpression] =
    captured(P(ws ~ DOT ~ ws ~ NAME)).map((range, name) => receiver => JavaFieldAccess(joined(receiver, range), receiver, name))

  /** A call of a name or member is a method call; a call of any other value is a call on that value. */
  private def callTrailer[$: P]: P[JavaExpression => JavaExpression] =
    captured(P(ws ~ LPAR ~ ws ~ arguments.? ~ ws ~ RPAR)).map { (range, args) => receiver =>
      val values = args.getOrElse(Vector.empty)
      val whole = joined(receiver, range)
      receiver match {
        case JavaName(callee, name) => JavaMethodCall(whole, None, name, values, callee)
        case JavaFieldAccess(callee, owner, name) => JavaMethodCall(whole, Some(owner), name, values, callee)
        case callee => JavaCallOnValue(whole, callee, values)
      }
    }

  private def subscriptTrailer[$: P]: P[JavaExpression => JavaExpression] =
    captured(P(ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB)).map((range, index) => receiver => JavaSubscript(joined(receiver, range), receiver, index))

  private def nameAtom[$: P]: P[JavaExpression] =
    captured(P(keyword("this").map(_ => Option.empty[String]) | NAME.map(Option(_)))).map {
      case (range, None) => JavaThis(range)
      case (range, Some(name)) => JavaName(range, name)
    }

  /** An assignment target: a name, `this`, members of them and an optional index, e.g. `this.items[i]`. */
  private def target[$: P]: P[JavaExpression] =
    P(nameAtom ~ captured(P(ws ~ DOT ~ ws ~ NAME)).rep ~ captured(P(ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB)).?).map {
      case (base, members, index) =>
        val receiver = members.foldLeft(base) { case (owner, (range, name)) => JavaFieldAccess(joined(owner, range), owner, name) }
        index.fold(receiver)((range, value) => JavaSubscript(joined(receiver, range), receiver, value))
    }

  /** `new Walker(…)`; constructions of other generic types and anonymous classes (`new Runnable() {…}`) have no shared
    * form.
    */
  private def newExpression[$: P]: P[JavaExpression] =
    captured(P(keyword("new") ~ ws1 ~ (P(javaType ~ &(ws ~ LPAR)).map(Option(_)) | anyType.map(_ => Option.empty[JavaType])) ~ ws ~ LPAR ~ ws ~
      arguments.? ~ ws ~ RPAR ~ (ws ~ braces).!.?)).map {
      case (range, (Some(typ), args, None)) => JavaNew(range, typ, args.getOrElse(Vector.empty))
      case (range, (_, _, body)) => JavaUnsupportedExpression(range,
        if body.nonEmpty then "Anonymous classes are not supported." else "Constructing generic types other than lists, sets and maps is not supported.")
    }

  /** `new int[3][]` or `new int[] {1, 2}`: sized dimensions, or unsized ones followed by an initializer. */
  private def arrayCreation[$: P]: P[JavaExpression] =
    captured(P(keyword("new") ~ ws1 ~ parameterizedOrBaseType ~ (ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB).rep ~
      (ws ~ LSQB ~ ws ~ RSQB).!.rep.map(_.size) ~ (ws ~ arrayInitializer).?)
      .filter { case (_, sized, unsized, initializer) => if sized.isEmpty then unsized > 0 && initializer.nonEmpty else initializer.isEmpty }).map {
      case (range, (base, sized, unsized, initializer)) =>
        val elementType = (0 until unsized).foldLeft(base)((element, _) => JavaType.ArrayOf(element))
        JavaArrayCreation(range, elementType, sized.toVector, initializer)
    }

  private def arrayInitializer[$: P]: P[JavaArrayInitializer] =
    captured(P(LBRACE ~ ws ~ (arrayInitializer | expression).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~ RBRACE)).map {
      (range, values) => JavaArrayInitializer(range, values.toVector)
    }

  // Literals keep their spelling.

  /** A literal's kind and spelling, or why it has no shared form. */
  private type LiteralRead = Either[String, (JavaLiteralKind, String)]

  private def literal[$: P]: P[JavaExpression] = captured(P(
    TEXT_BLOCK.map(_ => Left("Text blocks are not supported."): LiteralRead) |
      STRING_LITERAL.map(raw => Right((if raw.startsWith("'") then JavaLiteralKind.Character else JavaLiteralKind.Text) -> raw): LiteralRead) |
      NUMBER_LITERAL.map(raw =>
        if !isPlainNumber(raw) then Left(s"The number literal $raw is not supported; write it as a plain decimal."): LiteralRead
        else Right((if raw.contains('.') then JavaLiteralKind.Decimal else JavaLiteralKind.Integer) -> raw): LiteralRead) |
      P(keyword("true").!.map(_ => "true") | keyword("false").!.map(_ => "false")).map(raw => Right(JavaLiteralKind.Boolean -> raw): LiteralRead) |
      keyword("null").map(_ => Right(JavaLiteralKind.Null -> "null"): LiteralRead)
  )).map {
    case (range, Left(reason)) => JavaUnsupportedExpression(range, reason)
    case (range, Right((kind, raw))) => JavaLiteral(range, kind, raw)
  }

  // Types

  private def javaType[$: P]: P[JavaType] = P(parameterizedOrBaseType ~ (ws ~ "[" ~ ws ~ "]").!.rep).map { (base, suffixes) =>
    suffixes.foldLeft(base)((element, _) => JavaType.ArrayOf(element))
  }

  private def parameterizedOrBaseType[$: P]: P[JavaType] = P(listType | setType | mapType | baseJavaType)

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
