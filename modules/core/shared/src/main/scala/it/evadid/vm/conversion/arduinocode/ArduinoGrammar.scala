package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.arduinocode.ArduinoLexer.*

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.conversion.layer.Delimiters.{COMMA, DOT, LBRACE, LPAR, LSQB, RBRACE, RPAR, RSQB, SEMI}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
import it.evadid.vm.conversion.layer.Origin
import it.evadid.vm.conversion.layer.Phase.Parsed

/** The Arduino C grammar. It reads any text: valid Arduino C into its full tree, whether it has a shared form or not (the
  * adjusting step decides, [[ArduinoUnsupported]]); unreadable statements become [[ArduinoUnparsable]] nodes (up to the
  * next `;` or `}`). Like C, a statement that starts with a type and a name is a declaration: `a * b;` declares a
  * pointer `b`.
  */
private[arduinocode] final class ArduinoGrammar(source: String, module: ModuleId) {
  private val lines = SourceLines(source)
  private val maxBodyDepth = 32
  private val unreadable = UnsupportedReason.Unreadable

  private def span(start: Int, end: Int): SourceSpan = lines.span(start, end)

  /** The origin of the text `[start, end)` of this module. */
  private def origin(start: Int, end: Int): Origin = Origin.Source(module, span(start, end))

  private def captured[A, $: P](rule: => P[A]): P[(Origin, A)] =
    P(Index ~ rule ~ Index).map((start, value, end) => (origin(start, end), value))

  /** From `left`'s start to `right`'s end. */
  private def joined(left: ArduinoAstElement[Parsed], right: Origin | SourceSpan): Origin = origin(left.span.start, right match {
    case read: Origin => read.span.end
    case text: SourceSpan => text.end
  })

  private def ws[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep)

  private def ws1[$: P]: P[Unit] = P((WS | LINE_COMMENT | BLOCK_COMMENT).rep(1))

  /** Space between statements; line comments are statements of their own. */
  private def gap[$: P]: P[Unit] = P((WS | BLOCK_COMMENT).rep)

  private def comment[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0).!)).map((range, text) => ArduinoComment(range, text.trim))

  // Sketch

  /** Statements, and stray closing braces as unparsable text: every text is read. */
  def sketch[$: P]: P[ArduinoSketch[Parsed]] =
    captured(P(gap ~ (statement(0) | strayBrace).rep ~ gap ~ End)).map((range, statements) => ArduinoSketch(range, statements.toVector))

  private def strayBrace[$: P]: P[ArduinoStatement[Parsed]] = captured(P(RBRACE)).map((range, _) => ArduinoUnparsable(range, unreadable))

  def block[$: P](depth: Int): P[ArduinoBlock[Parsed]] =
    if depth >= maxBodyDepth then P(Fail)
    else captured(P(LBRACE ~ gap ~ statement(depth).rep ~ gap ~ RBRACE)).map((range, statements) => ArduinoBlock(range, statements.toVector))

  private def arguments[$: P]: P[Vector[ArduinoExpression[Parsed]]] = P(expression.rep(sep = ws ~ COMMA ~ ws)).map(_.toVector)

  // Statements

  def statement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    P(gap ~ (comment | directive | compoundStatement(depth) | simpleStatement | blockStatement(depth) | unparsable) ~ gap)

  private def simpleStatement[$: P]: P[ArduinoStatement[Parsed]] =
    P(returnStatement | breakStatement | continueStatement | variableDeclarations | assignment | expressionStatement | emptyStatement)

  private def compoundStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    P(structDef | functionDef(depth) | ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) | switchStatement(depth))

  private def single(statement: ArduinoStatement[Parsed]): ArduinoBlock[Parsed] = ArduinoBlock(statement.origin, Vector(statement))

  private def statementBody[$: P](depth: Int): P[ArduinoBlock[Parsed]] =
    if depth >= maxBodyDepth then P(Fail)
    else P(block(depth) | P(ifStatement(depth) | whileStatement(depth) | doWhileStatement(depth) | forStatement(depth) | switchStatement(depth) |
      simpleStatement).map(single))

  private def emptyStatement[$: P]: P[ArduinoStatement[Parsed]] = captured(P(SEMI)).map((range, _) => ArduinoEmptyStatement(range))

  private def expressionStatement[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P(expression ~ ws ~ SEMI)).map(ArduinoExpressionStatement(_, _))

  private def unparsable[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P((!SEMI ~ !RBRACE ~ AnyChar).rep(1) ~ SEMI.?)).map((range, _) => ArduinoUnparsable(range, unreadable))

  /** `#include <Arduino.h>` or `#include "x.h"`, and any other preprocessor line as written after its `#`. */
  private def directive[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P("#" ~ CharIn(" \t").rep ~ (
      P(keyword("include") ~ CharIn(" \t").rep ~ (P("<" ~ CharsWhile(_ != '>', 0).! ~ ">") | P("\"" ~ CharsWhile(_ != '"', 0).! ~ "\""))).map(Left(_)) |
        CharsWhile(ch => ch != '\n' && ch != '\r', 0).!.map(text => Right(text.trim))
      ))).map {
      case (range, Left(file)) => ArduinoInclude(range, file)
      case (range, Right(text)) => ArduinoDirective(range, text)
    }

  private def returnStatement[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P(keyword("return") ~ (ws ~ expression).? ~ ws ~ SEMI)).map(ArduinoReturn(_, _))

  private def breakStatement[$: P]: P[ArduinoStatement[Parsed]] = captured(P(keyword("break") ~ ws ~ SEMI)).map((range, _) => ArduinoBreak(range))

  private def continueStatement[$: P]: P[ArduinoStatement[Parsed]] = captured(P(keyword("continue") ~ ws ~ SEMI)).map((range, _) => ArduinoContinue(range))

  private def blockStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    if depth >= maxBodyDepth then P(Fail) else captured(block(depth + 1)).map(ArduinoBlockStatement(_, _))

  private def ifStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    captured(P(keyword("if") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1) ~
      (ws ~ keyword("else") ~ ws ~ statementBody(depth + 1)).?)).map {
      case (range, (condition, thenBlock, elseBlock)) => ArduinoIf(range, condition, thenBlock, elseBlock)
    }

  private def whileStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    captured(P(keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (condition, body)) => ArduinoWhile(range, condition, body)
    }

  private def doWhileStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    captured(P(keyword("do") ~ ws ~ statementBody(depth + 1) ~ ws ~ keyword("while") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ SEMI)).map {
      case (range, (body, condition)) => ArduinoDoWhile(range, body, condition)
    }

  private def forStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    captured(P(keyword("for") ~ ws ~ LPAR ~ ws ~ forInit.? ~ ws ~ SEMI ~ ws ~ expression.? ~ ws ~ SEMI ~ ws ~
      expression.rep(sep = ws ~ COMMA ~ ws) ~ ws ~ RPAR ~ ws ~ statementBody(depth + 1))).map {
      case (range, (init, condition, update, body)) => ArduinoFor(range, init.getOrElse(Vector.empty), condition, update.toVector, body)
    }

  private def forInit[$: P]: P[Vector[ArduinoStatement[Parsed]]] =
    P(declarationParts.map(Vector(_)) | expression.map(value => ArduinoExpressionStatement(value.origin, value)).rep(1, sep = ws ~ COMMA ~ ws).map(_.toVector))

  private def switchStatement[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    if depth >= maxBodyDepth then P(Fail)
    else captured(P(keyword("switch") ~ ws ~ LPAR ~ ws ~ expression ~ ws ~ RPAR ~ ws ~ LBRACE ~ switchCase(depth + 1).rep ~ ws ~ RBRACE)).map {
      case (range, (selector, cases)) => ArduinoSwitch(range, selector, cases.toVector)
    }

  /** `case 1:` or `default:` with its statements up to the next label. */
  private def switchCase[$: P](depth: Int): P[ArduinoSwitchCase[Parsed]] =
    P(ws ~ captured(P((keyword("case") ~ ws1 ~ conditional).map(Option(_)) | keyword("default").map(_ => None)) ~ ws ~ ":" ~
      captured(P((ws ~ !(keyword("case") | keyword("default")) ~ statement(depth)).rep)).map((range, statements) => ArduinoBlock(range, statements.toVector)))).map {
      case (range, (label, body)) => ArduinoSwitchCase(range, label, body)
    }

  // Declarations and assignments

  /** `struct Plant { int pin; };`, `typedef struct { int pin; } Plant;` or `typedef struct Plant { … } Plant;`. */
  private def structDef[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P((keyword("typedef") ~ ws1).!.? ~ keyword("struct") ~ (ws1 ~ NAME).? ~ ws ~ LBRACE ~ gap ~ field.rep ~ gap ~ RBRACE ~ (ws ~ NAME).? ~ ws ~ SEMI)
      .filter { case (_, tag, _, alias) => tag.nonEmpty || alias.nonEmpty }).map {
      case (range, (_, tag, fields, alias)) => ArduinoStructDef(range, alias.orElse(tag).get, fields.flatten.toVector)
    }

  /** A struct's fields of one declaration, `int pin, grenze;`. */
  private def field[$: P]: P[Seq[ArduinoVariableDeclaration[Parsed]]] =
    P(gap ~ declarationParts ~ ws ~ SEMI ~ gap).map(_.declarations)

  /** `int f(int a, String b) { … }`, or its prototype ending in `;`. */
  private def functionDef[$: P](depth: Int): P[ArduinoStatement[Parsed]] =
    captured(P(captured(P(arduinoType ~ ws ~ captured(NAME) ~ ws ~ LPAR ~ ws ~ parameters ~ ws ~ RPAR)) ~ ws ~ (block(depth + 1).map(Option(_)) | SEMI.map(_ => None)))).map {
      case (range, (signature, (returnType, (_, name), parameters), body)) => ArduinoFunctionDef(range, name, returnType, parameters, body, signature.span)
    }

  /** `void`, nothing, or each parameter `int a`, `int values[]`, `Plant* plant`, `String& text`. */
  private def parameters[$: P]: P[Vector[ArduinoVariableDeclaration[Parsed]]] =
    P((keyword("void") ~ ws ~ &(RPAR)).map(_ => Vector.empty[ArduinoVariableDeclaration[Parsed]]) |
      parameter.rep(sep = ws ~ COMMA ~ ws).map(_.toVector))

  private def parameter[$: P]: P[ArduinoVariableDeclaration[Parsed]] =
    captured(P(arduinoType ~ ws ~ stars ~ ws ~ captured(NAME) ~ arraySuffixes)).map {
      case (range, (base, pointers, (nameRange, name), sizes)) => ArduinoVariableDeclaration(range, name, nameRange.span, declared(base, pointers, sizes), None)
    }

  /** One declaration statement, split by normalizing when it declares several variables. */
  private def variableDeclarations[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P(declarationParts ~ ws ~ SEMI)).map { (range, parts) =>
      parts.declarations match {
        case Vector(only) => only.copy(origin = range)
        case several => ArduinoVariableDeclarations(range, several)
      }
    }

  /** Declarations without their `;`: of one statement, or of a loop's init. */
  private def declarationParts[$: P]: P[ArduinoVariableDeclarations] =
    captured(P(arduinoType ~ ws ~ declarator.rep(1, sep = ws ~ COMMA ~ ws))).map { case (range, (base, declarators)) =>
      ArduinoVariableDeclarations(range, declarators.map(_(base)).toVector)
    }

  /** A declared name with its pointers, array sizes and value, given the statement's type. */
  private def declarator[$: P]: P[ArduinoType => ArduinoVariableDeclaration[Parsed]] =
    captured(P(stars ~ ws ~ captured(NAME) ~ arraySuffixes ~ (ws ~ "=" ~ !"=" ~ ws ~ (initializer | expression)).?)).map {
      case (range, (pointers, (nameRange, name), sizes, value)) => base =>
        ArduinoVariableDeclaration(range, name, nameRange.span, declared(base, pointers, sizes), value)
    }

  private def stars[$: P]: P[Int] = P(("*" ~ ws).!.rep).map(_.size)

  /** `[3]`, `[]` or `[SIZE]` after a name, each as written. */
  private def arraySuffixes[$: P]: P[Seq[Option[String]]] =
    P((ws ~ LSQB ~ ws ~ CharsWhile(_ != ']', 0).! ~ RSQB).rep).map(_.map(size => Option(size.trim).filter(_.nonEmpty)))

  private def declared(base: ArduinoType, pointers: Int, sizes: Seq[Option[String]]): ArduinoType = {
    val pointed = (0 until pointers).foldLeft(base)((element, _) => ArduinoType.PointerTo(element))
    sizes.foldRight(pointed)((size, element) => ArduinoType.ArrayOf(element, size))
  }

  private def assignment[$: P]: P[ArduinoStatement[Parsed]] =
    captured(P(target ~ ws ~ operator("=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=") ~ ws ~ (initializer | expression) ~ ws ~ SEMI)).map {
      case (range, (target, symbol, value)) => ArduinoBinaryOperator.ofAssignment(symbol) match {
        case None => ArduinoAssignment(range, target, value)
        case Some(operator) => ArduinoCompoundAssignment(range, target, operator, value)
      }
    }

  // Expressions

  def expression[$: P]: P[ArduinoExpression[Parsed]] = P(assignmentExpression | conditional)

  /** `target = value` or `target op= value` as a value or a loop's update. */
  private def assignmentExpression[$: P]: P[ArduinoExpression[Parsed]] =
    captured(P(target ~ ws ~ operator("=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=") ~ ws ~ expression)).map {
      case (range, (target, symbol, value)) => ArduinoBinaryOperator.ofAssignment(symbol) match {
        case None => ArduinoAssignmentExpression(range, target, value)
        case Some(operator) => ArduinoCompoundAssignmentExpression(range, target, operator, value)
      }
    }

  /** An assignment target: a name with members, indices and dereferences, e.g. `plant.werte[i]`, `p->pin`, `*p`. */
  private def target[$: P]: P[ArduinoExpression[Parsed]] =
    P(captured(P("*" ~ ws ~ target)).map((range, operand) => ArduinoDereference(range, operand)) | primary)

  private def conditional[$: P]: P[ArduinoExpression[Parsed]] =
    P(logicalOr ~ (ws ~ "?" ~ ws ~ expression ~ ws ~ ":" ~ ws ~ conditional).?).map {
      case (condition, None) => condition
      case (condition, Some((whenTrue, whenFalse))) => ArduinoConditional(joined(condition, whenFalse.span), condition, whenTrue, whenFalse)
    }

  private def logicalOr[$: P]: P[ArduinoExpression[Parsed]] = binary(logicalAnd, "||")

  private def logicalAnd[$: P]: P[ArduinoExpression[Parsed]] = binary(bitwiseOr, "&&")

  private def bitwiseOr[$: P]: P[ArduinoExpression[Parsed]] = binary(bitwiseXor, "|")

  private def bitwiseXor[$: P]: P[ArduinoExpression[Parsed]] = binary(bitwiseAnd, "^")

  private def bitwiseAnd[$: P]: P[ArduinoExpression[Parsed]] = binary(equality, "&")

  private def equality[$: P]: P[ArduinoExpression[Parsed]] = binary(comparison, "==", "!=")

  private def comparison[$: P]: P[ArduinoExpression[Parsed]] = binary(shift, "<=", ">=", "<", ">")

  private def shift[$: P]: P[ArduinoExpression[Parsed]] = binary(sum, "<<", ">>")

  private def sum[$: P]: P[ArduinoExpression[Parsed]] = binary(term, "+", "-")

  private def term[$: P]: P[ArduinoExpression[Parsed]] = binary(factor, "*", "/", "%")

  private def factor[$: P]: P[ArduinoExpression[Parsed]] =
    captured(P(operator("++", "--") ~ ws ~ factor)).map { case (range, (symbol, operand)) =>
      ArduinoUpdate(range, operand, increment = symbol == "++", prefix = true)
    } | captured(P(operator("!", "-", "+", "~") ~ ws ~ factor)).map { case (range, (symbol, operand)) =>
      ArduinoUnary(range, ArduinoUnaryOperator.bySymbol(symbol), operand)
    } | captured(P("&" ~ !"&" ~ ws ~ factor)).map((range, operand) => ArduinoAddressOf(range, operand)) |
      captured(P("*" ~ ws ~ factor)).map((range, operand) => ArduinoDereference(range, operand)) |
      captured(P(keyword("sizeof") ~ ws ~ LPAR ~ ws ~ CharsWhile(_ != ')', 0).! ~ RPAR)).map((range, operand) => ArduinoSizeof(range, operand.trim)) |
      cast | postfix

  /** Only casts to a keyword type: `(name) - x` would otherwise be ambiguous with a parenthesized subtraction. */
  private def cast[$: P]: P[ArduinoExpression[Parsed]] =
    captured(P(LPAR ~ ws ~ keywordType ~ ws ~ stars ~ ws ~ RPAR ~ ws ~ factor)).map { case (range, (base, pointers, operand)) =>
      ArduinoCast(range, declared(base, pointers, Nil), operand)
    }

  private def postfix[$: P]: P[ArduinoExpression[Parsed]] =
    P(primary ~ (ws ~ captured(operator("++", "--"))).rep).map { (operand, operators) =>
      operators.foldLeft(operand) { case (expression, (range, symbol)) =>
        ArduinoUpdate(joined(expression, range), expression, increment = symbol == "++", prefix = false)
      }
    }

  private def binary[$: P](next: => P[ArduinoExpression[Parsed]], symbols: String*): P[ArduinoExpression[Parsed]] =
    P(next ~ (ws ~ operator(symbols *) ~ ws ~ next).rep).map { case (first, rest) =>
      rest.foldLeft(first) { case (left, (symbol, right)) => ArduinoBinary(joined(left, right.span), left, ArduinoBinaryOperator.bySymbol(symbol), right) }
    }

  private def primary[$: P]: P[ArduinoExpression[Parsed]] = P(atom ~ trailer.rep).map { case (base, trailers) =>
    trailers.foldLeft(base)((receiver, applyTrailer) => applyTrailer(receiver))
  }

  private def atom[$: P]: P[ArduinoExpression[Parsed]] = P(literal | functionalCast | parenthesized | nameAtom)

  /** `int(x)`, `float(x)`: a conversion written as a call of its type. */
  private def functionalCast[$: P]: P[ArduinoExpression[Parsed]] =
    captured(P(captured(primitiveWord) ~ ws ~ LPAR ~ ws ~ arguments ~ ws ~ RPAR)).map {
      case (range, (callee, primitive, args)) => ArduinoCall(range, None, primitive.spelling, args, callee.span)
    }

  private def parenthesized[$: P]: P[ArduinoExpression[Parsed]] =
    captured(P(LPAR ~ ws ~ expression ~ ws ~ RPAR)).map(ArduinoParenthesized(_, _))

  private def initializer[$: P]: P[ArduinoExpression[Parsed]] =
    captured(P(LBRACE ~ ws ~ (initializer | expression).rep(sep = ws ~ COMMA ~ ws) ~ ws ~ COMMA.? ~ ws ~ RBRACE)).map((range, values) =>
      ArduinoInitializer(range, values.toVector))

  private def trailer[$: P]: P[ArduinoExpression[Parsed] => ArduinoExpression[Parsed]] = P(memberTrailer | callTrailer | subscriptTrailer)

  private def memberTrailer[$: P]: P[ArduinoExpression[Parsed] => ArduinoExpression[Parsed]] =
    captured(P(ws ~ (DOT.map(_ => false) | "->".!.map(_ => true)) ~ ws ~ NAME)).map { case (range, (throughPointer, name)) =>
      receiver => ArduinoMember(joined(receiver, range), receiver, name, throughPointer)
    }

  /** A call of a name or a member; a call of any other value is unreadable. */
  private def callTrailer[$: P]: P[ArduinoExpression[Parsed] => ArduinoExpression[Parsed]] =
    captured(P(ws ~ LPAR ~ ws ~ arguments ~ ws ~ RPAR)).map { (range, values) =>
      receiver =>
        val whole = joined(receiver, range)
        receiver match {
          case ArduinoName(callee, name) => ArduinoCall(whole, None, name, values, callee.span)
          case ArduinoMember(callee, owner, name, false) => ArduinoCall(whole, Some(owner), name, values, callee.span)
          case callee => ArduinoCall(whole, Some(callee), "", values, callee.span)
        }
    }

  private def subscriptTrailer[$: P]: P[ArduinoExpression[Parsed] => ArduinoExpression[Parsed]] =
    captured(P(ws ~ LSQB ~ ws ~ expression ~ ws ~ RSQB)).map((range, index) => receiver => ArduinoSubscript(joined(receiver, range), receiver, index))

  private def nameAtom[$: P]: P[ArduinoExpression[Parsed]] = captured(NAME).map(ArduinoName(_, _))

  // Literals keep their spelling.

  private def literal[$: P]: P[ArduinoExpression[Parsed]] = captured(P(
    STRING_LITERAL.map(raw => ArduinoLiteralKind.Text -> raw) |
      CHAR_LITERAL.map(raw => ArduinoLiteralKind.Character -> raw) |
      NUMBER_LITERAL.map(raw => (if !isPlainNumber(raw) then ArduinoLiteralKind.OtherNumber
      else if raw.contains('.') then ArduinoLiteralKind.Decimal else ArduinoLiteralKind.Integer) -> raw) |
      P(keyword("true").!.map(_ => "true") | keyword("false").!.map(_ => "false")).map(raw => ArduinoLiteralKind.Boolean -> raw) |
      P(keyword("NULL").! | keyword("nullptr").!).map(raw => ArduinoLiteralKind.Null -> raw)
  )).map { case (range, (kind, raw)) => ArduinoLiteral(range, kind, raw) }

  // Types

  /** A type before a declared name: qualifiers, a base type and pointers or a reference (`const char*`, `String&`). */
  def arduinoType[$: P]: P[ArduinoType] =
    P((keyword("const") ~ ws1).!.? ~ baseType ~ (ws1 ~ keyword("const")).!.? ~ (ws ~ ("*" | "&" ~ !"&").!).rep).map { case (before, base, after, suffixes) =>
      val qualified = if before.nonEmpty || after.nonEmpty then ArduinoType.Const(base) else base
      suffixes.foldLeft(qualified)((element, suffix) => if suffix == "*" then ArduinoType.PointerTo(element) else ArduinoType.ReferenceTo(element))
    }

  private def baseType[$: P]: P[ArduinoType] =
    P(keywordType | keyword("String").map(_ => ArduinoType.Text) | NAME.map(ArduinoType.Named(_)))

  /** A type that starts with a keyword: a primitive (also `unsigned`, `long int`), `void` or `struct Plant`. */
  private def keywordType[$: P]: P[ArduinoType] = P(
    P(keyword("unsigned") ~ (ws1 ~ primitiveWord).?).map(primitive => ArduinoType.Unsigned(primitive.getOrElse(ArduinoType.Primitive.Int))) |
      P(keyword("signed") ~ ws1 ~ primitiveWord) |
      P(primitiveWord ~ (ws1 ~ keyword("int")).?) |
      keyword("void").map(_ => ArduinoType.Void) |
      P(keyword("struct") ~ ws1 ~ NAME).map(ArduinoType.Named(_))
  )

  private def primitiveWord[$: P]: P[ArduinoType.Primitive] =
    P(ID_START ~ ID_CONTINUE.rep).!.flatMap(word => ArduinoType.Primitive.bySpelling(word).fold(Fail.opaque("type"))(Pass(_)))
}
