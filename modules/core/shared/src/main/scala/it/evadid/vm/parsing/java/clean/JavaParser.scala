package it.evadid.vm.parsing.java.clean

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionLocation}
import it.evadid.vm.code.errors.BeSourcePlaceholder.Role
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
  private val grammar = new JavaGrammar

  def parse(source: String): Either[Parsed.Failure, JavaSourceMap] =
    fastparse.parse(source, c => grammar.javaProgram(using c)) match {
      case Parsed.Success(root, _) => Right(new JavaSourceMap(source, root))
      case failure: Parsed.Failure => Left(failure)
    }
}

private class JavaGrammar {
  private val maxBodyDepth = 32

  private def captured[A, $: P](rule: => P[A]): P[(SourceRange, A)] =
    P(Index ~ rule ~ Index).map { (start, value, end) => (SourceRange(start, end), value) }

  private def node[A <: JavaAST](value: A, range: SourceRange,
      children: => Seq[Node[JavaAST]] = Seq.empty): Node[A] =
    Node(value, range, children.toVector)

  private def leaf[A <: JavaAST, $: P](rule: => P[A]): P[Node[A]] =
    captured(rule).map { (range, value) => node(value, range) }

  private def joined(left: Node[?], right: SourceRange): SourceRange = SourceRange(left.range.start, right.end)

  private def withRange[A <: JavaAST](value: Node[A], range: SourceRange): Node[A] =
    value.copy(range = range)

  // ==========================================
  // 1. HELPER
  // ==========================================

  private def ws[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep)
  private def ws1[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep(1))

  /** Space between statements; line comments are statements of their own when retained. */
  private def gap[$: P]: P[Unit] = P((WS | BLOCK_COMMENT).rep)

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
    P(gap ~ (commentStatement | typeDeclaration | compoundStatement(depth) | simpleStatement | unsupportedStatement(depth) | unparsable) ~ gap)

  def simpleStatement[$: P]: P[Node[JavaStatement]] = P(
    packageStatement | importStatement | returnStatement | throwStatement | yieldStatement | breakStatement | continueStatement |
      variableDeclaration | assignment | expressionStatement | emptyStatement
  )

  def compoundStatement[$: P](depth: Int): P[Node[JavaStatement]] =
    P(classDef(depth) | methodDef(depth) | ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | unsupportedTry | tryStatement(depth))

  private def statementBody[$: P](depth: Int): P[Node[JavaExecutionBlock]] =
    if depth >= maxBodyDepth then P(Fail)
    else P(block(depth) | P(ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) |
      forEachStatement(depth) | switchStatement(depth) | unsupportedTry | tryStatement(depth) |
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
    P(keyword("case") ~ ws1 ~ (casePattern | conditional).rep(1, sep = ws ~ COMMA ~ ws) | keyword("default").map(_ => Seq.empty))

  /** A type or record pattern with an optional `when` guard, or `default` after `case null`. */
  private def casePattern[$: P]: P[Node[JavaExpression]] = unsupportedExpression(P(
    P(anyType ~ ((ws1 ~ NAME).map(_ => ()) | ws ~ parens) ~ (ws1 ~ "when" ~ !ID_CONTINUE ~ ws1 ~ expression).?)
      .map(_ => "Patterns in switch labels are not supported.") |
      keyword("default").map(_ => "case default is not supported.")))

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
    captured(P(target ~ ws ~ (operator(compoundAssignments*) | ASSIGN.!) ~ ws ~ expression)).map {
      case (range, (target, "=", value)) => node(JavaAssignment(target.value, value.value), range, Seq(target, value))
      case (range, (target, op, value)) => node(JavaAugAssignment(target.value, op, value.value), range, Seq(target, value))
    }

  /** `x op= y` stands for `x = x op y`; the adapter expands it. */
  private val compoundAssignments = Seq("+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", ">>>=")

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
  // 6. VALID SYNTAX WITHOUT A SHARED FORM
  // ==========================================

  /** Valid Java that the shared tree cannot represent, kept as source text with the reason. These rules run after
    * every supported form and before [[unparsable]], so broken text stays unparsable; a rule whose text the supported
    * grammar would read fails, which leaves its errors to the supported grammar.
    */
  def unsupportedStatement[$: P](depth: Int): P[Node[JavaStatement]] =
    if depth >= maxBodyDepth then P(Fail)
    else P(annotated(depth) | synchronizedBlock | classDeclaration | methodDeclaration | initializerBlock |
      labeledStatement(depth) | labeledJump | assertStatement | declarations)

  /** `rule`'s text kept with the reason it gives, standing where `role` says (a statement unless a declaration). */
  private def unsupported[$: P](rule: => P[String], role: Role = Role.Statement): P[Node[JavaStatement]] = {
    val input = summon[P[Any]].input
    captured(rule).map((range, reason) => node(JavaUnsupportedStatement(input.slice(range.start, range.end), reason, role), range))
  }

  private def unsupportedExpression[$: P](rule: => P[String]): P[Node[JavaExpression]] = {
    val input = summon[P[Any]].input
    captured(rule).map((range, reason) => node(JavaUnsupportedExpression(input.slice(range.start, range.end), reason), range))
  }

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

  private val supportedModifiers = Set("public", "private", "protected", "static", "final", "abstract")

  /** Why these modifiers have no shared form, if they have none. */
  private def modifierReason(modifiers: Seq[String]): Option[String] = modifiers.find(!supportedModifiers(_)).map(modifier =>
    if modifier.startsWith("@") then "Annotations are not supported." else s"The modifier $modifier is not supported.")

  /** Whether the supported grammar reads this type: no type arguments other than those of `List` and `ArrayList`. */
  private def readableType(text: String): Boolean = {
    val list = """(?:java\.util\.)?(?:Array)?List\s*<(.*)>\s*((?:\[\s*\]\s*)*)""".r
    text.trim match {
      case list(inner, _) => inner.isBlank || readableType(inner)
      case other => !other.contains('<')
    }
  }

  private def typeReason(text: String): Option[String] =
    Option.when(!readableType(text))(s"The generic type ${text.trim} is not supported; only List and ArrayList take type arguments.")

  /** `interface`, `enum`, `record` and `@interface` declarations; tried before the supported forms, which would read
    * `record Point(int x) {}` as a method.
    */
  private def typeDeclaration[$: P]: P[Node[JavaStatement]] = unsupported(P(declarationModifiers ~
    (keyword("interface").map(_ => "Interfaces") | keyword("enum").map(_ => "Enums") | P("record" ~ !ID_CONTINUE).map(_ => "Records") |
      P("@" ~ ws ~ keyword("interface")).map(_ => "Annotation types")) ~
    ws1 ~ NAME ~ (parens | !CharIn("{};") ~ AnyChar).rep ~ braces).map((_, kind, _) => s"$kind are not supported."), Role.TypeDeclaration)

  /** A statement or member with annotations, e.g. `@Override public String toString() {…}`. */
  private def annotated[$: P](depth: Int): P[Node[JavaStatement]] = unsupported(P((annotation ~ ws).rep(1) ~
    (compoundStatement(depth) | simpleStatement | unsupportedStatement(depth + 1))).map(_ => "Annotations are not supported."))

  private def synchronizedBlock[$: P]: P[Node[JavaStatement]] =
    unsupported(P(keyword("synchronized") ~ ws ~ parens ~ ws ~ braces).map(_ => "synchronized blocks are not supported."))

  /** A class with type parameters, generic supertypes, `permits` or other modifiers. */
  private def classDeclaration[$: P]: P[Node[JavaStatement]] = unsupported(P(declarationModifiers ~ keyword("class") ~ ws1 ~ NAME ~
    (ws ~ typeParameters).!.? ~ (ws1 ~ keyword("extends") ~ ws1 ~ anyType.!).? ~
    (ws1 ~ keyword("implements") ~ ws1 ~ anyType.!.rep(1, sep = ws ~ COMMA ~ ws)).? ~
    (ws1 ~ "permits" ~ !ID_CONTINUE ~ ws1 ~ anyType.rep(1, sep = ws ~ COMMA ~ ws)).!.? ~ ws ~ braces).map {
      case (modifiers, _, parameters, extended, implemented, permits) =>
        parameters.map(_ => "Generic classes are not supported.")
          .orElse(permits.map(_ => "Sealed classes are not supported."))
          .orElse((extended.toSeq ++ implemented.toSeq.flatten).flatMap(typeReason).headOption)
          .orElse(modifierReason(modifiers))
    }.filter(_.nonEmpty).map(_.get), Role.TypeDeclaration)

  private final case class FormalParameter(modifiers: Seq[String], typeText: String, varargs: Boolean, brackets: Boolean)

  private def formalParameter[$: P]: P[FormalParameter] =
    P(declarationModifiers ~ anyType.! ~ (ws ~ "...").!.? ~ ws ~ NAME ~ (ws ~ LSQB ~ ws ~ RSQB).!.rep).map {
      case (modifiers, typeText, varargs, _, brackets) => FormalParameter(modifiers, typeText, varargs.nonEmpty, brackets.nonEmpty)
    }

  /** A method or constructor with type parameters, a `throws` clause, varargs, generic types, other modifiers or no
    * body.
    */
  private def methodDeclaration[$: P]: P[Node[JavaStatement]] = unsupported(P(declarationModifiers ~ (typeParameters ~ ws).!.? ~
    ((keyword("void") | anyType).! ~ ws1).? ~ NAME ~ ws ~ LPAR ~ ws ~ formalParameter.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR ~
    (ws ~ LSQB ~ ws ~ RSQB).!.rep ~ (ws ~ keyword("throws") ~ ws1 ~ anyType.rep(1, sep = ws ~ COMMA ~ ws)).!.? ~ ws ~
    (braces.map(_ => true) | SEMI.map(_ => false))).map {
      case (modifiers, parameters, returnType, _, formals, brackets, throws, hasBody) =>
        if !hasBody && returnType.isEmpty then None
        else parameters.map(_ => "Generic methods are not supported.")
          .orElse(throws.map(_ => "throws clauses are not supported."))
          .orElse(Option.when(formals.exists(_.varargs))("Variable arguments (...) are not supported."))
          .orElse(Option.when(brackets.nonEmpty || formals.exists(_.brackets))("Array brackets after a name are not supported; write them after the type."))
          .orElse(Option.when(!hasBody)("Methods without a body are not supported."))
          .orElse((returnType.filter(_ != "void").toSeq ++ formals.map(_.typeText)).flatMap(typeReason).headOption)
          .orElse((modifiers +: formals.map(_.modifiers)).flatMap(modifierReason).headOption)
    }.filter(_.nonEmpty).map(_.get), Role.MemberDeclaration)

  /** `static {…}`, an instance initializer or a nested block. */
  private def initializerBlock[$: P]: P[Node[JavaStatement]] = unsupported(P((keyword("static") ~ ws).!.? ~ braces).map {
    case Some(_) => "Static initializer blocks are not supported."
    case None => "Nested blocks and instance initializers are not supported."
  })

  private def labeledStatement[$: P](depth: Int): P[Node[JavaStatement]] = unsupported(P(NAME ~ ws ~ ":" ~ !":" ~ ws ~
    (compoundStatement(depth + 1) | simpleStatement | unsupportedStatement(depth + 1))).map(_ => "Labeled statements are not supported."))

  private def labeledJump[$: P]: P[Node[JavaStatement]] = unsupported(P((keyword("break") | keyword("continue")) ~ ws1 ~ NAME ~ ws ~ SEMI)
    .map(_ => "break and continue with a label are not supported."))

  private def assertStatement[$: P]: P[Node[JavaStatement]] = unsupported(P(keyword("assert") ~ ws ~ expression ~
    (ws ~ ":" ~ ws ~ expression).? ~ ws ~ SEMI).map(_ => "assert statements are not supported."))

  /** try-with-resources and multi-catch (`catch (A | B e)`), which the supported grammar does not read; tried before
    * it, which would stop before such a catch clause.
    */
  private def unsupportedTry[$: P]: P[Node[JavaStatement]] = unsupported(P(keyword("try") ~ ws ~ (parens ~ ws).!.? ~ braces ~
    (ws ~ keyword("catch") ~ ws ~ LPAR ~ ws ~ declarationModifiers ~ anyType.!.rep(1, sep = ws ~ "|" ~ ws) ~ ws ~ NAME ~ ws ~ RPAR ~ ws ~ braces)
      .map((_, types, _) => types.size).rep ~ (ws ~ keyword("finally") ~ ws ~ braces).?).map {
      case (Some(_), _) => Some("try-with-resources is not supported.")
      case (None, catches) => Option.when(catches.exists(_ > 1))("Catching several exception types in one clause is not supported.")
    }.filter(_.nonEmpty).map(_.get))

  private def declarator[$: P]: P[Boolean] =
    P(NAME ~ (ws ~ LSQB ~ ws ~ RSQB).!.rep ~ (ws ~ ASSIGN ~ ws ~ (arrayInitializer | expression)).?).map((_, brackets, _) => brackets.nonEmpty)

  /** Several variables in one declaration, brackets after a name, generic types or other modifiers. */
  private def declarations[$: P]: P[Node[JavaStatement]] = unsupported(P(declarationModifiers ~ anyType.! ~ ws ~
    declarator.rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ SEMI).map {
      case (modifiers, typeText, declarators) =>
        Option.when(declarators.size > 1)("Declaring several variables in one statement is not supported.")
          .orElse(Option.when(declarators.exists(identity))("Array brackets after a name are not supported; write them after the type."))
          .orElse(typeReason(typeText))
          .orElse(modifierReason(modifiers))
    }.filter(_.nonEmpty).map(_.get))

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
    captured(P(target ~ ws ~ operator(("=" +: compoundAssignments)*) ~ ws ~ expression)).map {
      case (range, (target, op, value)) => node(JavaAssignmentExpression(target.value, op, value.value), range, Seq(target, value))
    }

  // ==========================================
  // 8. INDIVIDUAL EXPRESSIONS
  // ==========================================

  def logicalOr[$: P]: P[Node[JavaExpression]] = binary(logicalAnd, "||")
  def logicalAnd[$: P]: P[Node[JavaExpression]] = binary(bitwiseOr, "&&")
  def bitwiseOr[$: P]: P[Node[JavaExpression]] = binary(bitwiseXor, "|")
  def bitwiseXor[$: P]: P[Node[JavaExpression]] = binary(bitwiseAnd, "^")
  def bitwiseAnd[$: P]: P[Node[JavaExpression]] = binary(equality, "&")
  def equality[$: P]: P[Node[JavaExpression]] = binary(comparison, "==", "!=")

  /** A relation, or a type test `x instanceof String` (with an optional pattern variable), which has no shared form. */
  def comparison[$: P]: P[Node[JavaExpression]] = {
    val input = summon[P[Any]].input
    P(binary(shift, "<=", ">=", "<", ">") ~
      captured(P(ws1 ~ keyword("instanceof") ~ ws1 ~ (keyword("final") ~ ws1).? ~ anyType ~ (ws ~ parens).? ~ (ws1 ~ NAME).?)).?).map {
      case (value, None) => value
      case (value, Some((range, _))) =>
        val whole = joined(value, range)
        node(JavaUnsupportedExpression(input.slice(whole.start, whole.end), "instanceof is not supported."), whole)
    }
  }

  def shift[$: P]: P[Node[JavaExpression]] = binary(sum, "<<", ">>>", ">>")
  def sum[$: P]: P[Node[JavaExpression]] = binary(term, "+", "-")
  def term[$: P]: P[Node[JavaExpression]] = binary(factor, "*", "/", "%")
  def factor[$: P]: P[Node[JavaExpression]] =
    captured(P(operator("++", "--") ~ ws ~ factor)).map { case (range, (operator, operand)) =>
      node(JavaUpdateExpression(operand.value, operator, prefix = true), range, Seq(operand))
    } | captured(P(operator("!", "-", "+", "~") ~ ws ~ factor)).map { case (range, (op, operand)) =>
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

  def primary[$: P]: P[Node[JavaExpression]] = P(unsupportedPrimary | P(atom ~ trailer.rep).map { case (base, trailers) =>
    trailers.foldLeft(base) { case (receiver, applyTrailer) => applyTrailer(receiver) }
  })

  /** `super`, constructor chaining `this(...)`, class literals, qualified `this` and explicit type arguments, with
    * their trailers.
    */
  private def unsupportedPrimary[$: P]: P[Node[JavaExpression]] = unsupportedExpression(P((
    keyword("super").map(_ => "super is not supported.") |
      P(keyword("this") ~ &(ws ~ LPAR)).map(_ => "Calling another constructor with this(...) is not supported.") |
      P((keyword("void") | anyType) ~ ws ~ DOT ~ ws ~ keyword("class")).map(_ => "Class literals are not supported.") |
      P(qualifiedName ~ ws ~ DOT ~ ws ~ keyword("this")).map(_ => "Qualified this is not supported.") |
      P(qualifiedName ~ ws ~ DOT ~ ws ~ typeArguments ~ ws ~ NAME).map(_ => "Explicit type arguments are not supported.")
  ) ~ trailer.rep).map(_._1))

  def atom[$: P]: P[Node[JavaExpression]] = P(switchExpression | newExpression | arrayCreation | literal | parenthesized | targetAtom)

  def parenthesized[$: P]: P[Node[JavaExpression]] =
    captured(P(LPAR ~ ws ~ expression ~ ws ~ RPAR)).map { (range, expression) =>
      node(JavaParenthesizedExpression(expression.value), range, Seq(expression))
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

  /** `new Walker(…)`; constructions of other generic types and anonymous classes (`new Runnable() {…}`) have no shared
    * form.
    */
  def newExpression[$: P]: P[Node[JavaExpression]] = {
    val input = summon[P[Any]].input
    captured(P(keyword("new") ~ ws1 ~ (P(javaType ~ &(ws ~ LPAR)).map(typ => Some(typ): Option[JavaType[?]]) | anyType.map(_ => None: Option[JavaType[?]])) ~ ws ~ LPAR ~ ws ~
      arguments.? ~ ws ~ RPAR ~ (ws ~ braces).!.?)).map {
      case (range, (Some(typ), args, None)) =>
        val arguments = args.getOrElse(Seq.empty)
        node(JavaNewExpression(typ, arguments.map(_.value)), range, arguments)
      case (range, (_, _, body)) =>
        node(JavaUnsupportedExpression(input.slice(range.start, range.end),
          if body.nonEmpty then "Anonymous classes are not supported." else "Constructing generic types other than lists is not supported."), range)
    }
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

  def literal[$: P]: P[Node[JavaExpression]] = leaf(P(
    // Texts keep their source spelling; numbers are canonical (SourceLiterals.number): decimal, without suffixes.
    TEXT_BLOCK.map(raw => JavaLiteral(raw, JAVA_STRING): JavaExpression) |
    STRING_LITERAL.map(raw => JavaLiteral(raw, JAVA_STRING): JavaExpression) |
      NUMBER_LITERAL.map(raw => number(raw) match {
        case None => JavaUnsupportedExpression(raw, s"The number literal $raw is not supported.")
        case Some((value, decimal)) => (if decimal then JavaLiteral(value, JAVA_FLOAT) else JavaLiteral(value, JAVA_INTEGER)): JavaExpression
      }) |
      P(keyword("true").!.map(_ => "true") | keyword("false").!.map(_ => "false")).map(raw => JavaLiteral(raw, JAVA_BOOL)) |
      P(keyword("null").!).map(raw => JAVA_UNPARSABLE_TYPE(raw).createLiteralUnsafe(raw): JavaExpression)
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
      // byte and char have no shared form (Python has neither); the adapter reports them as unsupported.
      keyword("byte").map(_ => JAVA_UNPARSABLE_TYPE("byte")) |
      keyword("short").map(_ => JAVA_INTEGER) |
      keyword("int").map(_ => JAVA_INTEGER) |
      keyword("long").map(_ => JAVA_INTEGER) |
      keyword("float").map(_ => JAVA_FLOAT) |
      keyword("double").map(_ => JAVA_FLOAT) |
      keyword("char").map(_ => JAVA_UNPARSABLE_TYPE("char"))
  )
}
