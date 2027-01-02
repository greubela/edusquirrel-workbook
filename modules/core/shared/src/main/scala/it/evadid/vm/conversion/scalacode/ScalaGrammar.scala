package it.evadid.vm.conversion.scalacode

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.conversion.layer.Delimiters.{COMMA, DOT, LBRACE, LPAR, LSQB, RBRACE, RPAR, RSQB, SEMI}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.{Origin, SourceLines, SourceSpan}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.scalacode.ScalaLexer.*
import it.evadid.vm.diagnostics.UnsupportedReason as Reason
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.types.StringLiteral

/** The Scala grammar. It reads any text: valid Scala into its tree, whether it has a shared form or not (the adjusting
  * step decides, [[ScalaUnsupported]]); unreadable statements become [[ScalaUnparsable]] nodes. Where statements and
  * indented blocks end is `layout`'s to say, so blocks with braces and by indentation are one rule each way ([[body]]).
  * What never has a shared form (`match`, lambdas, `yield`, …) is skipped as one node with its reason.
  */
private[scalacode] final class ScalaGrammar(source: String, module: ModuleId, layout: ScalaBlocks) {
  private val lines = SourceLines(source)

  private type Statement = ScalaStatement[Parsed]
  private type Expression = ScalaExpression[Parsed]

  private def origin(start: Int, end: Int): Origin = Origin.Source(module, lines.span(start, end))

  private def captured[A, $: P](rule: => P[A]): P[(Origin, A)] =
    P(Index ~ rule ~ Index).map((start, value, end) => (origin(start, end), value))

  private def from(first: ScalaAstElement[Parsed], end: Int): Origin = origin(first.span.start, end)

  /** Space between statements; line comments are statements of their own. */
  private def gap[$: P]: P[Unit] = P((WS | NESTED_COMMENT).rep)

  /** Space within a statement: it ends where another statement or a block starts. */
  private def ws[$: P]: P[Unit] = P((WS | LINE_COMMENT | NESTED_COMMENT).rep ~ Index.filter(offset => !layout.startsStatement(offset) && !layout.blocks.contains(offset))).map(_ => ())

  private def ws1[$: P]: P[Unit] = P(&(CharIn(" \t\r\n/")) ~ ws)

  /** The text up to `end`, unread. */
  private def skipTo[$: P](end: Int): P[Unit] = P(Index.flatMapX(start => AnyChar.rep(exactly = (end - start).max(0))))

  /** An expression without a shared form. */
  private def without(range: Origin, reason: Reason): Expression = ScalaOtherExpression(range, reason)

  private def statementValue(range: Origin, statement: Statement): Expression = ScalaStatementValue(range, statement)

  // Statements and blocks

  def unit[$: P]: P[ScalaUnit[Parsed]] = captured(P(statements(source.length) ~ gap ~ End)).map(ScalaUnit(_, _))

  /** The statements up to `close`; each ends by itself, readable or not. */
  private def statements[$: P](close: Int): P[Vector[Statement]] =
    P((gap ~ Index.filter(_ < close) ~ statement ~ (WS.? ~ SEMI).rep).rep).map(_.flatMap(_._2).toVector)

  private def indented[$: P]: P[ScalaBlock[Parsed]] =
    P((WS.? ~ Index).filter(layout.blocks.contains).flatMapX { start =>
      val close = layout.blocks(start)
      P(statements(close) ~ (Index.filter(_ >= close) | gap ~ Index.filter(_ >= close))).map((read, _) => ScalaBlock(origin(start, close), read))
    })

  private def braced[$: P]: P[ScalaBlock[Parsed]] = captured(P(LBRACE ~ inBraces ~ gap ~ RBRACE)).map(ScalaBlock(_, _))

  private def inBraces[$: P]: P[Vector[Statement]] = P((gap ~ !RBRACE ~ statement ~ (WS.? ~ SEMI).rep).rep).map(_.flatten.toVector)

  /** What follows `=`, `then`, `do`, …: a block, or the one statement on its line. */
  private def body[$: P]: P[ScalaBlock[Parsed]] =
    P(indented | ws ~ (braced ~ Index.filter(end => !source.startsWith(".", layout.next(end))) map (_._1)) | ws ~ captured(statement)
      .map((range, read) => ScalaBlock(range, read.toVector)))

  private def statement[$: P]: P[Option[Statement]] = P(Index.flatMapX(start =>
    P(comment.map(Option(_)) | P(silent | readable.map(Option(_))) ~ Index.filter(layout.ends(start, _)).map(_ => ()) |
      captured(skipTo(layout.statementEnd(start))).map((range, _) => Option(ScalaUnparsable(range, Reason.Unreadable))))))

  /** What says nothing of its own: `()`, `end if`. */
  private def silent[$: P]: P[Option[Statement]] = P((LPAR ~ ws ~ RPAR) | keyword("end") ~ CharIn(" \t").rep(1) ~ ID_START ~ ID_CONTINUE.rep).map(_ => None)

  private def readable[$: P]: P[Statement] = P(imports | definition | ifStatement | whileStatement | forStatement | tryStatement | doStatement | returnStatement |
    throwStatement | locallyBlock | assignmentOrExpression | nestedBlock)

  private def comment[$: P]: P[Statement] =
    captured(P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0).!)).map((range, text) => ScalaComment(range, text.trim))

  private def nestedBlock[$: P]: P[Statement] = P(!lambdaInBraces ~ captured(braced)).map(ScalaBlockStatement(_, _))

  private def locallyBlock[$: P]: P[Statement] = captured(P("locally" ~ !ID_CONTINUE ~ ws ~ !lambdaInBraces ~ braced)).map(ScalaBlockStatement(_, _))

  private def imports[$: P]: P[Statement] = P(Index ~ (keyword("import").map(_ => true) | keyword("package").map(_ => false)) ~ WS).flatMapX((start, isImport) =>
    captured(skipTo(layout.statementEnd(start))).map { (range, _) =>
      val text = source.substring(range.span.start, range.span.end).trim
      val whole = origin(start, range.span.end)
      if isImport then ScalaImport(whole, text) else ScalaPackage(whole, text)
    })

  /** A statement without a shared form, skipped to its end. */
  private def other[$: P](first: => P[Unit], reason: Reason): P[Statement] = P(Index ~ first).flatMapX(start =>
    skipTo(layout.statementEnd(start)).map(_ => ScalaOtherStatement(origin(start, layout.statementEnd(start)), reason)))

  // Definitions

  private final case class Marks(annotations: Vector[ScalaAnnotation], modifiers: Vector[ScalaModifier])

  private def marks[$: P]: P[Marks] = P((annotation ~ ws1).rep ~ (modifier ~ ws1).rep).map((annotations, modifiers) => Marks(annotations.toVector, modifiers.toVector))

  private def annotation[$: P]: P[ScalaAnnotation] = P("@" ~ name ~ (&(LPAR) ~ bracket).?).map(ScalaAnnotation(_))

  /** A bracket with what it holds, unread. */
  private def bracket[$: P]: P[Unit] = P(Index.flatMapX(start => skipTo(layout.closes(start))))

  private def modifier[$: P]: P[ScalaModifier] =
    P((ID_START ~ ID_CONTINUE.rep).!.filter(ScalaModifier.words) ~ (&(LSQB) ~ bracket).?).map(ScalaModifier(_)) |
      P(keyword("case") ~ &(ws1 ~ (keyword("class") | keyword("object")))).map(_ => ScalaModifier.Case)

  private def definition[$: P]: P[Statement] = P(Index ~ marks).flatMapX((start, marks) => variableDef(start, marks) | functionDef(start, marks) | classDef(start, marks)) |
    other(P(marks ~ (keyword("val") | keyword("var")) ~ ws1 ~ (name ~ ws).? ~ &(LPAR | COMMA)).map(_ => ()), Reason.UnpackingAssignments) |
    other(P(marks ~ keyword("type")).map(_ => ()), Reason.TypeAliases) |
    other(P(marks ~ keyword("given")).map(_ => ()), Reason.Construct("given")) |
    other(P(keyword("extension") ~ ws ~ &(LPAR | LSQB)), Reason.Construct("extension")) |
    other(keyword("export"), Reason.Construct("export"))

  private def variableDef[$: P](start: Int, marks: Marks): P[Statement] =
    P((keyword("val").map(_ => false) | keyword("var").map(_ => true)) ~ ws1 ~ captured(name) ~ typed.? ~ (ws ~ symbol("=") ~ value).? ~ Index).map {
      case (mutable, (nameRange, name), declared, value, end) =>
        ScalaVariableDef(origin(start, end), mutable, name, nameRange.span, declared, value.filterNot(isUninitialized), marks.modifiers, marks.annotations)
    }

  /** `= uninitialized` (or `= _`) starts an attribute with its type's default, as one without a value. */
  private def isUninitialized(value: Expression): Boolean = value match {
    case ScalaName(_, "uninitialized") => true
    case ScalaOtherExpression(range, _) => range.span.text(source) == "_"
    case _ => false
  }

  private def typed[$: P]: P[ScalaType] = P(ws ~ symbol(":") ~ ws ~ scalaType)

  /** What is assigned: an expression, also on the next line. */
  private def value[$: P]: P[Expression] = P(indented.map { block =>
    block.statements.filterNot(_.isTrivia) match {
      case Vector(ScalaExpressionStatement(_, only)) => only
      case Vector(only@(_: ScalaIf[Parsed] | _: ScalaTry[Parsed])) => ScalaStatementValue(block.origin, only)
      case _ => ScalaStatementValue(block.origin, ScalaBlockStatement(block.origin, block))
    }
  } | ws ~ expression)

  private def typeParameters[$: P]: P[Option[String]] = P((&(LSQB) ~ bracket.!).?)

  private def functionDef[$: P](start: Int, marks: Marks): P[Statement] =
    P(keyword("def") ~ ws1 ~ (keyword("this").map(_ => "this") | name) ~ typeParameters ~ (ws ~ parameterList).rep ~ typed.? ~ Index ~
      (ws ~ symbol("=") ~ body | ws ~ braced).? ~ Index).map { case (name, types, lists, returned, signatureEnd, body, end) =>
      // The older `def f() { … }` has no result.
      val result = returned.orElse(body.filter(block => source.startsWith("{", layout.next(signatureEnd)) && block.span.start == layout.next(signatureEnd)).map(_ => ScalaType.Unit))
      ScalaFunctionDef(origin(start, end), name, types, lists.toVector, result, body, lines.span(start, signatureEnd), marks.modifiers, marks.annotations)
    }

  private def parameterList[$: P]: P[Vector[ScalaParameter[Parsed]]] =
    P(LPAR ~ ws ~ parameter.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~ RPAR).map(_.toVector)

  private def parameter[$: P]: P[ScalaParameter[Parsed]] =
    captured(P((modifier ~ ws1).rep ~ ((keyword("val").map(_ => false) | keyword("var").map(_ => true)) ~ ws1).? ~ captured(name) ~ typed ~
      (ws ~ "*").!.? ~ (ws ~ symbol("=") ~ ws ~ expression).?)).map {
      case (range, (modifiers, attribute, (nameRange, name), declared, repeated, default)) =>
        ScalaParameter(range, name, nameRange.span, declared, default, attribute, modifiers.toVector, repeated.nonEmpty)
    }

  private def classDef[$: P](start: Int, marks: Marks): P[Statement] =
    P(classWord ~ ws1 ~ name ~ typeParameters ~ (ws ~ modifier ~ &(ws ~ LPAR)).? ~ (ws ~ parameterList).rep ~
      (ws ~ keyword("extends") ~ ws ~ parent.rep(1, sep = P(ws ~ (COMMA | keyword("with")) ~ ws))).?).flatMapX {
      case (kind, name, types, constructorModifier, lists, parents) =>
        // An enumeration's cases are no statements; it has no shared form.
        val members: P[Vector[Statement]] = if kind == ScalaClassKind.Enum then skipTo(layout.statementEnd(start)).map(_ => Vector.empty) else
          P((ws ~ symbol(":") ~ indented | ws ~ braced).map(_.statements) | Pass(Vector.empty))
        P(members ~ Index).map((members, end) => ScalaClassDef(origin(start, end), kind, name, types, lists.toVector, parents.toVector.flatten, members,
          marks.modifiers, marks.annotations ++ constructorModifier.map(modifier => ScalaAnnotation(modifier.word))))
    }

  private def classWord[$: P]: P[ScalaClassKind] = P(keyword("class").map(_ => ScalaClassKind.Class) | keyword("object").map(_ => ScalaClassKind.Object) |
    keyword("trait").map(_ => ScalaClassKind.Trait) | keyword("enum").map(_ => ScalaClassKind.Enum))

  private def parent[$: P]: P[ScalaParent[Parsed]] = captured(P(simpleType ~ (ws ~ arguments).?)).map {
    case (range, (parent, arguments)) => ScalaParent(range, parent, arguments.getOrElse(Vector.empty))
  }

  // Control structures

  /** `if condition then`, `while condition do`, or the older condition in brackets, with the body. */
  private def conditioned[$: P](word: => P[Unit]): P[(Expression, ScalaBlock[Parsed])] =
    P(ws ~ expression ~ ws ~ word ~ body | ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ body)

  /** `word` of the control structure that starts at `start`, not of one around it. */
  private def own[$: P](start: Int, word: String): P[Unit] = P(ws ~ Index.filter(layout.depth(_) == layout.depth(start)) ~ keyword(word)).map(_ => ())

  private def ifStatement[$: P]: P[Statement] = P(Index ~ keyword("if")).flatMapX(start =>
    P(conditioned(keyword("then")) ~ (own(start, "else") ~ body).? ~ Index).map { case (condition, thenBlock, elseBlock, end) =>
      ScalaIf(origin(start, end), condition, thenBlock, elseBlock)
    })

  private def whileStatement[$: P]: P[Statement] = captured(P(keyword("while") ~ conditioned(keyword("do")))).map {
    case (range, (condition, body)) => ScalaWhile(range, condition, body)
  }

  private def doStatement[$: P]: P[Statement] = other(keyword("do"), Reason.Construct("do ... while"))

  /** What separates the generators of a `for`. */
  private def separator[$: P]: P[Unit] = P(gapWithComments ~ (SEMI ~ gapWithComments).?)

  private def gapWithComments[$: P]: P[Unit] = P((WS | LINE_COMMENT | NESTED_COMMENT).rep)

  private def generators[$: P]: P[Vector[ScalaGenerator[Parsed]]] = P(generator.rep(1, sep = separator)).map(_.toVector)

  private def generator[$: P]: P[ScalaGenerator[Parsed]] =
    captured(P(captured(name | "_".!) ~ ws ~ symbol("<-") ~ ws ~ expression ~ (separator ~ keyword("if") ~ ws ~ expression).rep)).map {
      case (range, (nameRange, name, collection, guards)) => ScalaGenerator(range, name, nameRange.span, collection, guards.toVector)
    }

  private def forStatement[$: P]: P[Statement] = captured(P(keyword("for") ~ (
    gapWithComments ~ generators ~ ws ~ keyword("do") ~ body |
      ws ~ (LPAR ~ gapWithComments ~ generators ~ gapWithComments ~ RPAR | LBRACE ~ gapWithComments ~ generators ~ gapWithComments ~ RBRACE) ~
        ws ~ !keyword("yield") ~ keyword("do").? ~ body))).map {
    case (range, (generators, body)) => ScalaFor(range, generators, body)
  } | other(keyword("for"), Reason.Construct("for ..."))

  private def tryStatement[$: P]: P[Statement] = P(Index ~ keyword("try")).flatMapX(start =>
    P(body ~ (own(start, "catch") ~ catches).? ~ (own(start, "finally") ~ body).? ~ Index).map { case (body, catches, finallyBlock, end) =>
      ScalaTry(origin(start, end), body, catches.getOrElse(Vector.empty), finallyBlock)
    })

  private def catches[$: P]: P[Vector[ScalaCatch[Parsed]]] = P(
    (WS.? ~ Index).filter(layout.blocks.contains).flatMapX(start => cases(layout.blocks(start))) |
      ws ~ LBRACE ~ cases(source.length) ~ gapWithComments ~ RBRACE |
      ws ~ catchCase(source.length).map(Vector(_)))

  private def cases[$: P](close: Int): P[Vector[ScalaCatch[Parsed]]] = P((gapWithComments ~ catchCase(close)).rep(1)).map(_.toVector)

  private def catchCase[$: P](close: Int): P[ScalaCatch[Parsed]] =
    captured(P(keyword("case") ~ ws ~ (name.map(Option(_)) | "_".!.map(_ => None)) ~ (ws ~ symbol(":") ~ ws ~ caughtType).? ~ ws ~ symbol("=>") ~ (
      indented | captured(P((gap ~ !RBRACE ~ !keyword("case") ~ Index.filter(_ < close) ~ statement).rep)).map((range, read) =>
        ScalaBlock(range, read.flatMap(_._2).toVector))))).map {
      case (range, (variable, caught, body)) => ScalaCatch(range, variable, caught, body)
    }

  private def returnStatement[$: P]: P[Statement] = captured(P(keyword("return") ~ (ws ~ expression).?)).map(ScalaReturn(_, _))

  private def throwStatement[$: P]: P[Statement] = captured(P(keyword("throw") ~ ws ~ expression)).map(ScalaThrow(_, _))

  private def assignmentOrExpression[$: P]: P[Statement] =
    P(expression ~ (ws ~ assignmentOperator ~ value).? ~ Index).map {
      case (only, None, _) => ScalaExpressionStatement(only.origin, only)
      case (target, Some(("", value)), end) => ScalaAssignment(from(target, end), target, value)
      case (target, Some((operator, value)), end) => ScalaCompoundAssignment(from(target, end), target, operator, value)
    }

  // Expressions

  def expression[$: P]: P[Expression] = P(lambda | controlValue | P(infix ~ (ws ~ keyword("match") ~ matched ~ Index).?).map {
    case (value, None) => value
    case (value, Some(end)) => without(from(value, end), Reason.Construct("match"))
  })

  private def matched[$: P]: P[Unit] = P((WS.? ~ Index).filter(layout.blocks.contains).flatMapX(start => skipTo(layout.blocks(start))) | ws ~ &(LBRACE) ~ bracket)

  private def controlValue[$: P]: P[Expression] = captured(P(ifStatement | tryStatement)).map(statementValue(_, _)) |
    captured(P(keyword("for") ~ (WS.? ~ &(LPAR | LBRACE) ~ bracket | (!keyword("yield") ~ AnyChar).rep) ~ gapWithComments ~ keyword("yield") ~ body))
      .map((range, _) => without(range, Reason.Construct("for ... yield"))) |
    captured(P(keyword("throw") ~ ws ~ expression)).map((range, _) => without(range, Reason.Construct("throw")))

  private def lambda[$: P]: P[Expression] = captured(P(lambdaHead ~ body)).map((range, _) => without(range, Reason.Lambdas))

  /** `x =>` or `(x, y) =>` */
  private def lambdaHead[$: P]: P[Unit] = P((name.map(_ => ()) | "_" | &(LPAR) ~ bracket) ~ ws ~ symbol("=>"))

  private def lambdaInBraces[$: P]: P[Unit] = P(&(LBRACE ~ gapWithComments ~ (lambdaHead | keyword("case"))))

  /** Values with operators or methods between them, by how tightly each binds, from left to right. */
  private def infix[$: P]: P[Expression] = P(prefixed ~ (ws ~ captured(infixOperator | name) ~ ws ~ prefixed).rep).map { (first, rest) =>
    @scala.annotation.tailrec
    def combine(values: List[Expression], operators: List[(Origin, String)], remaining: List[(Origin, String, Expression)]): Expression =
      (values, operators, remaining) match {
        case (right :: left :: outer, (range, operator) :: others, _)
          if remaining.headOption.forall(next => precedence(next._2) <= precedence(operator)) => combine(joined(left, range, operator, right) :: outer, others, remaining)
        case (_, _, (range, operator, next) :: later) => combine(next :: values, (range, operator) :: operators, later)
        case _ => values.head
      }

    combine(List(first), Nil, rest.map { case (range, operator, value) => (range, operator, value) }.toList)
  }

  private def joined(left: Expression, operatorRange: Origin, operator: String, right: Expression): Expression = {
    val whole = from(left, right.span.end)
    if ScalaTokens.isOperatorPart(operator.head) then ScalaBinary(whole, left, operator, right) else ScalaInfix(whole, left, operator, operatorRange.span, right)
  }

  private def prefixed[$: P]: P[Expression] = P(captured(P(prefixOperator ~ ws ~ prefixed)).map { case (range, (operator, operand)) =>
    ScalaUnary(range, operator, operand)
  } | primary)

  private def primary[$: P]: P[Expression] = P(atom ~ trailer.rep).map((base, trailers) => trailers.foldLeft(base)((value, next) => next(value)))

  private def trailer[$: P]: P[Expression => Expression] = P(memberTrailer | typesTrailer | callTrailer | braceTrailer)

  private def memberTrailer[$: P]: P[Expression => Expression] =
    P(ws ~ DOT ~ ws ~ name ~ Index).map((name, end) => receiver => ScalaMember(from(receiver, end), receiver, name))

  private def arguments[$: P]: P[Vector[Expression]] =
    P(LPAR ~ ws ~ (namedArgument | expression).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~ RPAR).map(_.toVector)

  private def namedArgument[$: P]: P[Expression] = captured(P(name ~ ws ~ symbol("=") ~ ws ~ expression)).map {
    case (range, (name, value)) => ScalaNamedArgument(range, name, value)
  }

  private def callTrailer[$: P]: P[Expression => Expression] = P(ws ~ arguments ~ Index).map((values, end) => called(_, Vector.empty, values, end))

  private def typesTrailer[$: P]: P[Expression => Expression] =
    P(ws ~ LSQB ~ ws ~ scalaType.rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ RSQB ~ (ws ~ arguments).? ~ Index).map((types, values, end) =>
      called(_, types.toVector, values.getOrElse(Vector.empty), end))

  /** A function's last argument as a block, `xs.foreach { … }`. */
  private def braceTrailer[$: P]: P[Expression => Expression] =
    P(CharIn(" \t").rep ~ &(LBRACE) ~ bracket ~ Index).map(end => receiver => without(from(receiver, end), Reason.Lambdas))

  private def called(callee: Expression, types: Vector[ScalaType], values: Vector[Expression], end: Int): Expression = {
    val whole = from(callee, end)
    callee match {
      case ScalaName(range, name) => ScalaCall(whole, None, name, types, values, range.span)
      case ScalaMember(range, owner, name) => ScalaCall(whole, Some(owner), name, types, values, range.span)
      case _: ScalaThis[Parsed] => without(whole, Reason.Construct("this(...)"))
      case computed if types.isEmpty => ScalaApply(whole, computed, values)
      case _ => without(whole, Reason.ExplicitTypeArguments)
    }
  }

  private def atom[$: P]: P[Expression] = P(literal | interpolated | created | current | bracketed | blockValue | placeholder | captured(name).map(ScalaName(_, _)))

  private def current[$: P]: P[Expression] =
    captured(keyword("this")).map((range, _) => ScalaThis(range)) | captured(keyword("super")).map((range, _) => ScalaSuper(range))

  private def placeholder[$: P]: P[Expression] = captured(P("_" ~ !ID_CONTINUE)).map((range, _) => without(range, Reason.Lambdas))

  private def created[$: P]: P[Expression] = captured(P(keyword("new") ~ ws ~ simpleType ~ (ws ~ arguments).? ~ (ws ~ &(LBRACE) ~ bracket).!.?)).map {
    case (range, (_, _, Some(_))) => without(range, Reason.AnonymousClasses)
    case (range, (created, values, None)) => ScalaNew(range, created, values.getOrElse(Vector.empty))
  }

  /** A value in brackets; several are a tuple, none is `()`. */
  private def bracketed[$: P]: P[Expression] = captured(P(LPAR ~ ws ~ expression.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR)).map {
    case (range, Seq(only)) => ScalaParenthesized(range, only)
    case (range, several) => without(range, Reason.Construct(if several.isEmpty then "()" else "(..., ...)"))
  }

  private def blockValue[$: P]: P[Expression] = captured(P(lambdaInBraces ~ bracket)).map((range, _) => without(range, Reason.Lambdas)) |
    captured(braced).map((range, block) => statementValue(range, ScalaBlockStatement(range, block)))

  // Literals keep their spelling.

  private def literal[$: P]: P[Expression] = captured(P(
    &(CharIn("0-9")) ~ Index.flatMapX(start => skipTo(ScalaTokens.numberEnd(source, start)).!).map(raw =>
      (if isPlainNumber(raw) then if raw.contains('.') then ScalaLiteralKind.Decimal else ScalaLiteralKind.Integer else ScalaLiteralKind.OtherNumber) -> raw) |
      P("\"\"\"" ~ (!"\"\"\"" ~ AnyChar).rep ~ "\"".rep(3)).!.map(ScalaLiteralKind.Text -> _) |
      STRING_LITERAL.map(ScalaLiteralKind.Text -> _) |
      P("'" ~ ("\\" ~ (!"'" ~ AnyChar).rep(1) | AnyChar) ~ "'").!.map(ScalaLiteralKind.Character -> _) |
      P(keyword("true") | keyword("false")).!.map(ScalaLiteralKind.Boolean -> _) |
      keyword("null").!.map(ScalaLiteralKind.Null -> _))).map { case (range, (kind, raw)) => ScalaLiteral(range, kind, raw) }

  private def interpolated[$: P]: P[Expression] =
    captured(P("s\"\"\"" ~ (inserted | P((!"\"\"\"" ~ !"$" ~ AnyChar).rep(1)).!.map(Left(_))).rep ~ "\"".rep(3))).map((range, parts) => ScalaInterpolated(range, parts.toVector)) |
      captured(P("s\"" ~ (inserted | P((("\\" ~ AnyChar) | !"\"" ~ !"$" ~ AnyChar).rep(1)).!.map(raw => Left(StringLiteral.content(s"\"$raw\"")))).rep ~ "\"")).map((range, parts) =>
        ScalaInterpolated(range, parts.toVector)) |
      P(Index ~ CharIn("a-zA-Z").rep(1) ~ &("\"")).flatMapX { start =>
        val end = textEnd(start)
        skipTo(end).map(_ => without(origin(start, end), Reason.TextFormatting))
      }

  /** Where the text token at `start` ends. */
  private def textEnd(start: Int): Int = ScalaTokens.scan(source.substring(start))._1.headOption.fold(source.length)(start + _.end)

  /** `$name`, `${…}` or `$$` in an interpolated text. */
  private def inserted[$: P]: P[Either[String, Expression]] =
    P("$" ~ ("$".!.map(Left(_)) | "{" ~ ws ~ expression.map(Right(_)) ~ ws ~ "}" |
      captured(P(CharPred(SourceNames.nameStart) ~ CharsWhile(SourceNames.namePart, 0)).!).map((range, name) =>
        Right(if name == "this" then ScalaThis[Parsed](range) else ScalaName[Parsed](range, name)))))

  // Types

  /** The type of a caught error, before the `=>` that starts what handles it: `A | B` is none a class has. */
  private def caughtType[$: P]: P[ScalaType] = P(Index ~ simpleType ~ (ws ~ symbol("|") ~ ws ~ simpleType).rep ~ Index).map {
    case (start, first, others, end) => if others.isEmpty then first else ScalaType.Other(source.substring(start, end))
  }

  def scalaType[$: P]: P[ScalaType] = P(Index ~ (simpleType | otherType) ~ (ws ~ (symbol("=>") | symbol("|") | symbol("&")) ~ ws ~ scalaType).rep ~ Index).map {
    case (_, only, Seq(), _) => only
    case (start, _, _, end) => ScalaType.Other(source.substring(start, end))
  }

  private def simpleType[$: P]: P[ScalaType] = P(name.rep(1, sep = ".") ~ (LSQB ~ ws ~ scalaType.rep(1, sep = ws ~ COMMA ~ ws) ~ ws ~ RSQB).?).map {
    case (path, None) => ScalaType.Named(path.toVector)
    case (path, Some(arguments)) => ScalaType.Applied(ScalaType.Named(path.toVector), arguments.toVector)
  }

  private def otherType[$: P]: P[ScalaType] = P((&(LPAR) ~ bracket | "?" | "_" | symbol("=>") ~ ws ~ simpleType).!).map(ScalaType.Other(_))
}
