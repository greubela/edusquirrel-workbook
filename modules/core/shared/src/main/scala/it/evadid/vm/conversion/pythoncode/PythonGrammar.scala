package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.UnsupportedReason
import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.conversion.layer.Delimiters.*
import it.evadid.vm.conversion.pythoncode.PythonLexer.*
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.Origin
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.pythoncode.PythonTypeHint.*
import it.evadid.vm.types.StringLiteral

/** Module 2: the Python grammar. It reads the normalized text ([[PythonSourceText]]) and gives every node the span of
  * the `original` text. Any text is read: valid Python into its full tree, whether it has a shared form or not (the
  * adjusting step decides, [[PythonUnsupported]]); a line the grammar cannot read becomes a [[PythonUnparsable]] node.
  */
private[pythoncode] final class PythonGrammar(original: String, input: PythonSourceText, module: ModuleId) {
  private val lines = SourceLines(original)

  /** The original span of the normalized characters `[start, end)`, without trailing whitespace. */
  private def span(start: Int, end: Int): SourceSpan = {
    val last = (end - 1 to start by -1).find(index => !input.text(index).isWhitespace)
    val from = input.originalOffset(start)
    last.fold(lines.span(from, from))(index => lines.span(from, input.originalOffset(index) + 1))
  }

  /** The origin of the original text of `[start, end)`. */
  private def origin(range: SourceSpan): Origin = Origin.Source(module, range)

  private def captured[A, $: P](rule: => P[A]): P[(Origin, A)] =
    P(Index ~~ rule ~~ Index).map((start, value, end) => (origin(span(start, end)), value))

  private def blockOf(range: Origin, statements: Seq[PythonStatement[Parsed]]): PythonBlock[Parsed] =
    PythonBlock[Parsed](if statements.isEmpty then range else origin(lines.span(statements.head.span.start, statements.last.span.end)), statements.toVector)

  /** A dotted name such as `turtle.forward` of a target, without its subscript. */
  private def dottedName(target: PythonExpression[Parsed]): String = target match {
    case PythonName(_, name) => name
    case PythonAttribute(_, receiver, name) => s"${dottedName(receiver)}.$name"
    case PythonSubscript(_, receiver, _) => dottedName(receiver)
    case _ => ""
  }

  /** The last name of a target: `size` of `self.size`. */
  private def lastName(target: PythonExpression[Parsed]): String = target match {
    case PythonAttribute(_, _, name) => name
    case PythonSubscript(_, receiver, _) => lastName(receiver)
    case other => dottedName(other)
  }

  /** Why a line cannot be read, for common mistakes. */
  private def unreadable(text: String): UnsupportedReason =
    Seq("if" -> UnsupportedReason.ColonMissing("if"), "while" -> UnsupportedReason.ColonMissing("while"), "for" -> UnsupportedReason.ForRange,
      "else" -> UnsupportedReason.ColonMissing("else"))
      .collectFirst { case (keyword, reason) if text == keyword || text.startsWith(keyword + " ") || text.startsWith(keyword + "(") => reason }
      .getOrElse(UnsupportedReason.Unreadable)

  // ==========================================
  // 1. HELPER
  // ==========================================

  /** Exactly the block's indentation; deeper lines belong to nested blocks. */
  private def checkIndent[$: P](level: Int): P[Unit] = P(" ".rep(exactly = level) ~~ !" ")

  private def INLINE_WS[$: P]: P[Unit] = P(CharsWhileIn(" \t", 0))

  /** A block is indented like its first line that is neither blank nor only a comment. */
  private def nextExecutionBlock[$: P](level: Int): P[PythonBlock[Parsed]] = {
    val text = summon[P[Any]].input
    P(Index).flatMapX { start =>
      blockIndent(text.slice(start, text.length)) match {
        case Some(indent) if indent > level => executionBlock(indent, enclosingLevels(text.slice(0, start)))
        case _ => Fail
      }
    }
  }

  /** The indentation of the blocks enclosing a block that starts after `before`: its header's and that of each header
    * around it, read from the last line backwards (the text joins logical lines).
    */
  private def enclosingLevels(before: String): Set[Int] =
    before.split("\n").reverseIterator.map(line => line.takeWhile(_ == ' ').length -> line.trim)
      .filter((_, content) => content.nonEmpty && !content.startsWith("#"))
      .foldLeft(List(Int.MaxValue))((levels, line) => if line._1 < levels.head then line._1 :: levels else levels).tail.toSet + 0

  /** The block after a header's `:`: indented lines, or simple statements on the header's own line (`if x: y = 1`). */
  private def suite[$: P](level: Int): P[PythonBlock[Parsed]] =
    P(SPACES.? ~~ NEWLINE ~~ nextExecutionBlock(level)) |
      P(INLINE_WS ~~ captured(simpleLine(level)) ~~ NEWLINE).map(blockOf(_, _))

  private def blockIndent(rest: String): Option[Int] =
    rest.split("\n", -1).iterator.map(line => line.takeWhile(_ == ' ').length -> line.trim)
      .find((_, content) => content.nonEmpty && !content.startsWith("#")).map(_._1)

  // ==========================================
  // 2. PROGRAM
  // ==========================================

  def module[$: P]: P[Vector[PythonStatement[Parsed]]] = P(NEWLINE.rep ~~ statement(0).rep ~~ End).map(_.flatten.toVector)

  // ==========================================
  // 3. SEQUENCES OF STATEMENTS OR EXPRESSIONS
  // ==========================================

  /** A block's statements at `indent`, within blocks at the `enclosing` levels. */
  private def executionBlock[$: P](indent: Int, enclosing: Set[Int]): P[PythonBlock[Parsed]] =
    P(captured(indentedStatement(indent, enclosing).rep(1))).map((range, statements) => blockOf(range, statements.flatten))

  private def parameters[$: P]: P[Seq[PythonParameter[Parsed]]] = P(parameter.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)))

  private def hint[$: P]: P[PythonTypeHint] = P(SPACES.? ~~ COLON ~~ SPACES.? ~~ typeHint)

  /** A parameter of any kind; `withHints` is false in lambdas, whose `:` ends the parameters. */
  private def parameterOf[$: P](withHints: Boolean): P[PythonParameter[Parsed]] = {
    def annotation = if withHints then hint.? else P(Pass).map(_ => Option.empty[PythonTypeHint])

    P(captured("**" ~~ SPACES.? ~~ NAME ~~ annotation).map { case (range, (name, typeHint)) =>
      PythonParameter[Parsed](range, name, typeHint, None, PythonParameterKind.VariableKeyword)
    }
      | captured("*" ~~ SPACES.? ~~ NAME ~~ annotation).map { case (range, (name, typeHint)) =>
      PythonParameter[Parsed](range, name, typeHint, None, PythonParameterKind.VariablePositional)
    }
      | captured("*").map((range, _) => PythonParameter[Parsed](range, "", None, None, PythonParameterKind.KeywordOnlyMarker))
      | captured("/").map((range, _) => PythonParameter[Parsed](range, "", None, None, PythonParameterKind.PositionalOnlyMarker))
      | captured(NAME ~~ annotation ~~ (SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression).?).map { case (range, (name, typeHint, value)) =>
      PythonParameter[Parsed](range, name, typeHint, value)
    })
  }

  private def parameter[$: P]: P[PythonParameter[Parsed]] = parameterOf(withHints = true)

  private def argumentExpressions[$: P]: P[Seq[PythonExpression[Parsed]]] = P(argument.rep(sep = P(SPACES.? ~ COMMA ~ SPACES.?)))

  /** A positional argument, a keyword argument such as `file=sys.stderr` (not `a == b`), an unpacked one (`*args`,
    * `**options`) or a generator expression.
    */
  private def argument[$: P]: P[PythonExpression[Parsed]] =
    P(captured(NAME ~~ SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ expression).map { case (range, (name, value)) => PythonKeywordArgument[Parsed](range, name, value) }
      | captured(("**".! | "*".!) ~~ SPACES.? ~~ expression).map { case (range, (stars, value)) => PythonStarred[Parsed](range, value, stars == "**") }
      | captured(expression ~~ comprehensionClauses.?).map {
      case (_, (value, None)) => value
      case (range, (element, Some(clauses))) => PythonComprehension[Parsed](range, PythonComprehensionKind.Generator, element, None, clauses)
    })

  // ==========================================
  // 4. STATEMENTS TYPES
  // ==========================================

  private def emptyLine[$: P]: P[Unit] = P(INLINE_WS ~~ NEWLINE)

  /** A line of a block at `level`. A line indented deeper than the block, or less deeply but at none of the `enclosing`
    * levels, which it therefore cannot close, is an unparsable line of the block: only that line is lost, not the
    * statements around it.
    */
  private def indentedStatement[$: P](level: Int, enclosing: Set[Int]): P[Seq[PythonStatement[Parsed]]] =
    P(" ".rep(level) ~~ commentLine).map(Seq(_))
      | P(checkIndent(level) ~~ statement(level))
      | emptyLine.map(_ => Nil)
      | P(" ".rep(exactly = level) ~~ captured(" ".rep(1) ~~ ANYLINE) ~~ NEWLINE).map((range, _) =>
      Seq(PythonUnparsable[Parsed](range, UnsupportedReason.UnexpectedIndentation)))
      | P(!commentLine ~~ captured(" ".rep(1).!.filter(spaces => spaces.length < level && !enclosing(spaces.length)) ~~ ANYLINE) ~~ NEWLINE)
      .map((range, _) => Seq(PythonUnparsable[Parsed](range, UnsupportedReason.IndentationMismatch)))

  private def comment[$: P]: P[PythonComment[Parsed]] =
    P(captured("#" ~~ CharsWhile(_ != '\n', 0).!)).map((range, text) => PythonComment[Parsed](range, text.trim))

  private def commentLine[$: P]: P[PythonComment[Parsed]] = P(INLINE_WS ~~ comment ~~ NEWLINE)

  private def trailingComment[$: P]: P[Option[PythonComment[Parsed]]] = P(INLINE_WS ~~ comment.? ~~ INLINE_WS)

  /** Simple statements separated by `;`, with a trailing comment. */
  private def simpleLine[$: P](level: Int): P[Seq[PythonStatement[Parsed]]] =
    P(simpleStatement(level).rep(1, sep = P(SPACES ~~ SEMI ~~ SPACES)) ~~ (SPACES ~~ SEMI).? ~~ trailingComment)
      .map((statements, comment) => statements.flatten ++ comment)

  private def statement[$: P](level: Int): P[Seq[PythonStatement[Parsed]]] = P(
    commentLine.map(Seq(_))
      | (simpleLine(level) ~~ NEWLINE)
      | compoundStatement(level).map(Seq(_))
      | emptyLine.map(_ => Nil)
      | P(captured(INLINE_WS ~~ ANYLINE) ~~ NEWLINE).map((range, text) => Seq(PythonUnparsable[Parsed](range, unreadable(text.trim))))
  )

  private def compoundStatement[$: P](level: Int): P[PythonStatement[Parsed]] =
    P(ifStatement(level) | whileStatement(level) | forStatement(level) | tryStatement(level) | classDef(level) | functionDef(level) |
      withStatement(level) | matchStatement(level))

  /** A simple statement; a blank rest of the line is none. */
  private def simpleStatement[$: P](level: Int): P[Option[PythonStatement[Parsed]]] = P(
    P(importStatement | typeAlias | assignment).map(Some(_)) | emptyLine.map(_ => None)
      | P(captured(PASS).map((range, _) => PythonPass[Parsed](range))
      | captured(BREAK).map((range, _) => PythonBreak[Parsed](range))
      | captured(CONTINUE).map((range, _) => PythonContinue[Parsed](range))
      | captured(DEL ~~ SPACES ~~ tupleOrExpression).map(PythonDelete[Parsed](_, _))
      | captured(ASSERT ~~ SPACES ~~ expression ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ expression).?).map { case (range, (condition, message)) =>
      PythonAssert[Parsed](range, condition, message)
    }
      | captured(NONLOCAL ~~ SPACES ~~ NAME.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map((range, names) => PythonNonlocal[Parsed](range, names.toVector))
      | captured(yieldExpression).map(PythonExpressionStatement[Parsed](_, _))
      | captured(RETURN ~~ (SPACES ~~ tupleOrExpression).?).map(PythonReturn[Parsed](_, _))
      | captured(RAISE ~~ (SPACES ~~ expression).? ~~ (SPACES ~~ FROM ~~ SPACES ~~ expression).?).map { case (range, (value, cause)) =>
      PythonRaise[Parsed](range, value, cause)
    }
      | captured(GLOBAL ~~ SPACES ~~ NAME.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map((range, names) => PythonGlobal[Parsed](range, names.toVector))
      | captured(tupleOrExpression).map(PythonExpressionStatement[Parsed](_, _))).map(Some(_))
  )

  /** `import a`, `import a as b, c`, `from m import x`, `from m import (x as y)`, `from . import x`, `from m import *`. */
  private def importStatement[$: P]: P[PythonStatement[Parsed]] =
    P(captured(FROM ~~ SPACES.? ~~ importSource ~~ SPACES ~~ IMPORT ~~ SPACES.? ~~ STAR).map { case (range, (level, module)) =>
      PythonImportFrom[Parsed](range, module, Vector.empty, true, level)
    }
      | captured(FROM ~~ SPACES.? ~~ importSource ~~ SPACES ~~ IMPORT ~~ SPACES.? ~~ (P(LPAR ~~ SPACES.? ~~ importedNames ~~ SPACES.? ~~ RPAR) |
      importedNames)).map { case (range, (level, module, names)) =>
      PythonImportFrom[Parsed](range, module, names.map(_._1).toVector, false, level,
        if names.exists(_._2.nonEmpty) then names.map(_._2).toVector else Vector.empty)
    }
      | captured(IMPORT ~~ SPACES ~~ importedModule.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map { (range, modules) =>
      PythonImport[Parsed](range, modules.head._1, modules.head._2, modules.tail.toVector)
    })

  /** A module and its `as` name. */
  private def importedModule[$: P]: P[(String, Option[String])] = P(moduleName ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).?)

  /** The dots of a relative import (its level) and the module after them, if any. */
  private def importSource[$: P]: P[(Int, String)] =
    P(".".rep.! ~~ SPACES.? ~~ moduleName.?).filter((dots, module) => dots.nonEmpty || module.nonEmpty).map((dots, module) => (dots.length, module.getOrElse("")))

  /** Imported names with their `as` names, with an optional trailing comma. */
  private def importedNames[$: P]: P[Seq[(String, Option[String])]] =
    P(P(NAME ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).?).rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  /** `type Pair[T] = tuple[T, T]` */
  private def typeAlias[$: P]: P[PythonStatement[Parsed]] =
    P(captured(NAME_OR_TYPE ~~ SPACES ~~ NAME ~~ (SPACES.? ~~ typeParameterList).? ~~ SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression)).map {
      case (range, (name, parameters, value)) => PythonTypeAlias[Parsed](range, name, parameters.getOrElse(Vector.empty), value)
    }

  private def typeParameterList[$: P]: P[Vector[String]] = P(LSQB ~~ SPACES.? ~~ P("*".rep(max = 2) ~~ NAME ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~
    expression).?).!.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ SPACES.? ~~ RSQB).map(_.toVector)

  /** A module path such as `turtle` or `os.path`. */
  private def moduleName[$: P]: P[String] = P(NAME ~~ (SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME).rep).!.map(_.replaceAll("\\s", ""))

  // ==========================================
  // 5. INDIVIDUAL STATEMENTS
  // ==========================================

  /** `if … elif … else …`; an `elif` is an else block holding the nested `if`. */
  private def ifStatement[$: P](level: Int): P[PythonStatement[Parsed]] =
    P(captured(IF ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ P(elifBranch(level) | elseBranch(level)).?)).map {
      case (range, (condition, body, otherwise)) => PythonIf[Parsed](range, condition, body, otherwise)
    }

  private def elifBranch[$: P](level: Int): P[PythonBlock[Parsed]] =
    P(checkIndent(level) ~~ captured(ELIF ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ P(elifBranch(level) | elseBranch(level)).?))
      .map { case (range, (condition, body, otherwise)) => PythonBlock[Parsed](range, Vector(PythonIf[Parsed](range, condition, body, otherwise))) }

  private def elseBranch[$: P](level: Int): P[PythonBlock[Parsed]] = P(checkIndent(level) ~~ ELSE ~~ SPACES.? ~~ COLON ~~ suite(level))

  private def whileStatement[$: P](level: Int): P[PythonStatement[Parsed]] =
    P(captured(WHILE ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ elseBranch(level).?)).map {
      case (range, (condition, body, otherwise)) => PythonWhile[Parsed](range, condition, body, otherwise)
    }

  private def forStatement[$: P](level: Int): P[PythonStatement[Parsed]] =
    P(captured((ASYNC ~~ SPACES.?).? ~~ FOR ~~ SPACES ~~ loopTargets ~~ SPACES ~~ IN ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~
      elseBranch(level).?)).map { case (range, (async, element, iterable, body, otherwise)) =>
      PythonFor[Parsed](range, element, iterable, body, otherwise, async.nonEmpty)
    }

  /** A loop variable; a full expression would read `x in range(3)` as a membership test. */
  private def loopTarget[$: P]: P[PythonExpression[Parsed]] = P(captured(("_" ~~ !ID_CONTINUE).!).map(PythonName[Parsed](_, _)) | targetAtom)

  /** One loop variable, or several (`for i, x in …`), a tuple. */
  private def loopTargets[$: P]: P[PythonExpression[Parsed]] =
    P(captured(loopTarget ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ loopTarget).rep ~~ (SPACES.? ~~ COMMA).!.?)).map {
      case (_, (single, Seq(), None)) => single
      case (range, (first, rest, _)) => PythonTuple[Parsed](range, (first +: rest).toVector)
    }

  private def tryStatement[$: P](level: Int): P[PythonStatement[Parsed]] =
    P(captured(TRY ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ exceptHandler(level).rep ~~ NEWLINE.? ~~ elseBranch(level).? ~~ finallyBlock(level).?)).map {
      case (range, (body, handlers, otherwise, finalBody)) => PythonTry[Parsed](range, body, handlers.toVector, otherwise, finalBody)
    }

  private def finallyBlock[$: P](level: Int): P[PythonBlock[Parsed]] = P(checkIndent(level) ~~ FINALLY ~~ SPACES ~~ COLON ~~ suite(level))

  private def exceptHandler[$: P](level: Int): P[PythonExceptHandler[Parsed]] =
    P(checkIndent(level) ~~ captured(EXCEPT ~~ SPACES ~~ STAR ~~ SPACES ~~ expression ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ SPACES.? ~~ COLON ~~
      suite(level))).map { case (range, (exception, name, body)) => PythonExceptHandler[Parsed](range, Some(exception), name, true, body) }
      | P(checkIndent(level) ~~ captured(EXCEPT ~~ SPACES ~~ expression.? ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ SPACES.? ~~ COLON ~~
      suite(level))).map { case (range, (exception, name, body)) => PythonExceptHandler[Parsed](range, exception, name, false, body) }

  // Assignments

  /** Assignments of any form: `x = 1`, `x: int = 1`, `x: int`, `a = b = 1`, `a, b = pair`, `total += 1`. */
  private def assignment[$: P]: P[PythonStatement[Parsed]] = P(annotatedAssignment | chainedAssignment | augmentedAssignment)

  /** A value assigned: `yield …` or an expression or tuple. */
  private def assignedValue[$: P]: P[PythonExpression[Parsed]] = P(yieldExpression | tupleOrExpression)

  /** What Python can assign to: a name, an attribute, a subscript, or a tuple or list of targets (not a call). */
  private def assignable(target: PythonExpression[Parsed]): Boolean = target match {
    case _: PythonName[Parsed] | _: PythonAttribute[Parsed] | _: PythonSubscript[Parsed] => true
    case PythonTuple(_, items) => items.nonEmpty && items.forall(assignable)
    case PythonList(_, items) => items.forall(assignable)
    case PythonStarred(_, value, false) => assignable(value)
    case _ => false
  }

  private def targetPrimary[$: P]: P[PythonExpression[Parsed]] = P(primary.filter(assignable))

  /** An assignment target, or `*rest` that unpacks. */
  private def assignTargetItem[$: P]: P[PythonExpression[Parsed]] =
    P(captured("*" ~~ SPACES.? ~~ targetPrimary).map((range, value) => PythonStarred[Parsed](range, value, double = false)) | targetPrimary)

  /** One target, or several separated by commas (a tuple). */
  private def assignTargets[$: P]: P[PythonExpression[Parsed]] =
    P(captured(assignTargetItem ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ assignTargetItem).rep ~~ (SPACES.? ~~ COMMA).!.?)).map {
      case (_, (single, Seq(), None)) => single
      case (range, (first, rest, _)) => PythonTuple[Parsed](range, (first +: rest).toVector)
    }

  private def annotatedAssignment[$: P]: P[PythonStatement[Parsed]] =
    P(captured(targetPrimary ~~ hint ~~ (SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ assignedValue).?)).map { case (range, (target, typeHint, value)) =>
      PythonAssignment[Parsed](range, target, Some(typeHint), value)
    }

  private def chainedAssignment[$: P]: P[PythonStatement[Parsed]] =
    P(captured((assignTargets ~~ SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.?).rep(1) ~~ assignedValue)).map {
      case (range, (Seq(target), value)) => PythonAssignment[Parsed](range, target, None, Some(value))
      case (range, (targets, value)) => PythonChainedAssignment[Parsed](range, targets.toVector, value)
    }

  private def augmentedAssignment[$: P]: P[PythonStatement[Parsed]] =
    P(captured(targetPrimary ~~ SPACES.? ~~ AUGASSIGN ~~ SPACES.? ~~ assignedValue)).map { case (range, (target, operator, value)) =>
      PythonAugmentedAssignment(range, target, PythonBinaryOperator.bySymbol(operator.dropRight(1)), value)
    }

  // Definitions

  /** Decorators as written without `@`, e.g. `staticmethod` or `lru_cache(None)`. */
  private def decorators[$: P](level: Int): P[Vector[String]] =
    P("@" ~~ SPACES.? ~~ expression.! ~~ trailingComment ~~ NEWLINE ~~ checkIndent(level)).map((decorator, _) => decorator.trim).rep.map(_.toVector)

  private def functionDef[$: P](level: Int): P[PythonStatement[Parsed]] = P(captured(decorators(level) ~~ captured((ASYNC ~~ SPACES).!.? ~~ DEF ~~
    SPACES ~~ NAME ~~ SPACES.? ~~ LPAR ~~ SPACES.? ~~ parameters ~~ SPACES.? ~~ (COMMA ~~ SPACES.?).? ~~ RPAR ~~
    (SPACES.? ~~ RARROW ~~ SPACES.? ~~ typeHint).? ~~ SPACES.? ~~ COLON) ~~ suite(level))).map {
    case (range, (decorators, (signature, (async, name, parameterSeq, returnType)), body)) =>
      PythonFunctionDef[Parsed](range, name, parameterSeq.toVector, returnType, body, async.nonEmpty, decorators, signature.span)
  }

  private def classDef[$: P](level: Int): P[PythonStatement[Parsed]] = P(captured(decorators(level) ~~ (ASYNC ~~ SPACES).!.? ~~ CLASS ~~ SPACES ~~ NAME ~~
    (SPACES.? ~~ LPAR ~~ SPACES.? ~~ argumentExpressions ~~ (SPACES.? ~~ COMMA).? ~~ SPACES.? ~~ RPAR).? ~~ SPACES.? ~~ COLON ~~
    suite(level))).map { case (range, (decorators, async, name, bases, body)) =>
    PythonClassDef[Parsed](range, name, bases.toVector.flatten, body, async.nonEmpty, decorators)
  }

  private def withItem[$: P]: P[PythonWithItem[Parsed]] =
    P(captured(expression ~~ (SPACES ~~ AS ~~ SPACES ~~ primary).?)).map { case (range, (context, target)) => PythonWithItem[Parsed](range, context, target) }

  private def withItems[$: P]: P[Seq[PythonWithItem[Parsed]]] = P(withItem.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  private def withStatement[$: P](level: Int): P[PythonStatement[Parsed]] = P(captured((ASYNC ~~ SPACES).!.? ~~ WITH ~~ SPACES.? ~~
    (P(LPAR ~~ SPACES.? ~~ withItems ~~ SPACES.? ~~ RPAR) | withItems) ~~ SPACES.? ~~ COLON ~~ suite(level))).map {
    case (range, (async, items, body)) => PythonWith[Parsed](range, items.toVector, body, async.nonEmpty)
  }

  /** `match subject:` and its `case` clauses, indented deeper. */
  private def matchStatement[$: P](level: Int): P[PythonStatement[Parsed]] = {
    val text = summon[P[Any]].input
    P(captured(NAME_OR_MATCH ~~ SPACES.? ~~ tupleOrExpression ~~ SPACES.? ~~ COLON ~~ trailingComment ~~ NEWLINE ~~ Index.flatMapX { start =>
      blockIndent(text.slice(start, text.length)) match {
        case Some(indent) if indent > level =>
          P((emptyLine.map(_ => None) | P(" ".rep(indent) ~~ commentLine).map(_ => None) | P(checkIndent(indent) ~~ matchCase(indent)).map(Some(_)))
            .rep(1)).map(_.flatten.toVector).filter(_.nonEmpty)
        case _ => Fail
      }
    })).map { case (range, (subject, _, cases)) => PythonMatch[Parsed](range, subject, cases) }
  }

  private def matchCase[$: P](level: Int): P[PythonMatchCase[Parsed]] = P(captured("case" ~~ !ID_CONTINUE ~~ SPACES ~~ tupleOrExpression ~~
    (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ (SPACES ~~ IF ~~ SPACES ~~ expression).? ~~ SPACES.? ~~ COLON ~~ suite(level))).map {
    case (range, (pattern, alias, guard, body)) => PythonMatchCase[Parsed](range, pattern, alias, guard, body)
  }

  /** `yield`, `yield value` or `yield from values` */
  private def yieldExpression[$: P]: P[PythonExpression[Parsed]] =
    P(captured(YIELD ~~ (SPACES ~~ (P(FROM ~~ SPACES ~~ expression).map(value => (true, value)) |
      tupleOrExpression.map(value => (false, value)))).?)).map {
      case (range, None) => PythonYield[Parsed](range, None, from = false)
      case (range, Some((from, value))) => PythonYield[Parsed](range, Some(value), from)
    }

  // ==========================================
  // 7. EXPRESSION TYPES
  // ==========================================

  private def expression[$: P]: P[PythonExpression[Parsed]] = P(lambdaExpression | namedExpression | conditionalExpression)

  /** `a if c else b` */
  private def conditionalExpression[$: P]: P[PythonExpression[Parsed]] =
    P(captured(disjunction ~~ (SPACES.? ~~ IF ~~ SPACES ~~ disjunction ~~ SPACES ~~ ELSE ~~ SPACES ~~ expression).?)).map {
      case (_, (value, None)) => value
      case (range, (whenTrue, Some((condition, whenFalse)))) => PythonConditional[Parsed](range, condition, whenTrue, whenFalse)
    }

  /** An expression, or a tuple without parentheses such as `a, b` in `return a, b`. */
  private def tupleOrExpression[$: P]: P[PythonExpression[Parsed]] =
    P(captured(listItem ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ listItems).?)).map {
      case (_, (single, None)) => single
      case (range, (head, Some(rest))) => PythonTuple[Parsed](range, (head +: rest).toVector)
    }

  /** An item of a display or tuple; `*rest` unpacks. */
  private def listItem[$: P]: P[PythonExpression[Parsed]] =
    P(captured("*" ~~ !"*" ~~ SPACES.? ~~ bitwiseOr).map((range, value) => PythonStarred[Parsed](range, value, double = false))
      | expression)

  /** Items after a first one, with an optional trailing comma. */
  private def listItems[$: P]: P[Seq[PythonExpression[Parsed]]] =
    P(listItem.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  /** The `for … in … if …` clauses of a comprehension. */
  private def comprehensionClauses[$: P]: P[Vector[PythonComprehensionClause[Parsed]]] =
    P((SPACES.? ~~ captured((ASYNC ~~ SPACES).!.? ~~ FOR ~~ SPACES ~~ captured(primary.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~
      (SPACES.? ~~ COMMA).!.?) ~~ SPACES ~~ IN ~~ SPACES ~~ disjunction ~~ (SPACES.? ~~ IF ~~ SPACES ~~ disjunction).rep)).rep(1)).map(_.map {
      case (range, (async, (targetRange, (targets, comma)), iterable, conditions)) =>
        val target = if targets.size == 1 && comma.isEmpty then targets.head else PythonTuple[Parsed](targetRange, targets.toVector)
        PythonComprehensionClause[Parsed](range, target, iterable, conditions.toVector, async.nonEmpty)
    }.toVector)

  /** `lambda x, y=1: body` */
  private def lambdaExpression[$: P]: P[PythonExpression[Parsed]] =
    P(captured("lambda" ~~ !ID_CONTINUE ~~ SPACES.? ~~ parameterOf(withHints = false).rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~
      (SPACES.? ~~ COMMA).? ~~ SPACES.? ~~ ":" ~~ SPACES.? ~~ expression)).map { case (range, (parameters, body)) =>
      PythonLambda[Parsed](range, parameters.toVector, body)
    }

  private def namedExpression[$: P]: P[PythonExpression[Parsed]] =
    P(captured(target ~~ SPACES.? ~~ COLONEQUAL ~~ SPACES.? ~~ expression)).map { case (range, (Target(name, _), value)) =>
      PythonNamedExpression[Parsed](range, dottedName(name), value)
    }

  // ==========================================
  // 8. INDIVIDUAL EXPRESSIONS
  // ==========================================

  private def binaryLeft[$: P](next: => P[PythonExpression[Parsed]], operator: => P[PythonBinaryOperator]): P[PythonExpression[Parsed]] =
    P(Index ~~ next ~~ (SPACES.? ~ operator ~ SPACES.? ~ next ~~ Index).rep).map { (start, first, rest) =>
      rest.foldLeft(first) { case (left, (symbol, right, end)) => PythonBinary[Parsed](origin(span(start, end)), left, symbol, right) }
    }

  private def operator[$: P](rule: => P[Unit], value: PythonBinaryOperator): P[PythonBinaryOperator] = P(rule).map(_ => value)

  private def disjunction[$: P]: P[PythonExpression[Parsed]] = binaryLeft(conjunction, operator(OR, PythonBinaryOperator.Or))

  private def conjunction[$: P]: P[PythonExpression[Parsed]] = binaryLeft(inversion, operator(AND, PythonBinaryOperator.And))

  private def inversion[$: P]: P[PythonExpression[Parsed]] = comparison |
    P(captured(NOT ~ SPACES.? ~ inversion)).map((range, operand) => PythonUnary[Parsed](range, PythonUnaryOperator.Not, operand))

  /** Python chains comparisons: `a < b < c` means `a < b and b < c`. */
  private def comparison[$: P]: P[PythonExpression[Parsed]] =
    P(Index ~~ bitwiseOr ~~ (SPACES.? ~ COMPAREOP ~ SPACES.? ~ bitwiseOr ~~ Index).rep).map { (start, first, rest) =>
      rest match {
        case Seq() => first
        case Seq((symbol, right, end)) => PythonBinary[Parsed](origin(span(start, end)), first, PythonBinaryOperator.bySymbol(symbol), right)
        case chain => PythonComparison(origin(span(start, chain.last._3)), first,
          chain.map((symbol, right, _) => PythonBinaryOperator.bySymbol(symbol) -> right).toVector)
      }
    }

  private def bitwiseOr[$: P]: P[PythonExpression[Parsed]] = binaryLeft(bitwiseXor, operator(VBAR, PythonBinaryOperator.BitOr))

  private def bitwiseXor[$: P]: P[PythonExpression[Parsed]] = binaryLeft(bitwiseAnd, operator(CIRCUMFLEX, PythonBinaryOperator.BitXor))

  private def bitwiseAnd[$: P]: P[PythonExpression[Parsed]] = binaryLeft(shift, operator(AMPER, PythonBinaryOperator.BitAnd))

  private def shift[$: P]: P[PythonExpression[Parsed]] = binaryLeft(sum, SHIFTOP.map(PythonBinaryOperator.bySymbol))

  private def sum[$: P]: P[PythonExpression[Parsed]] =
    binaryLeft(term, operator(PLUS, PythonBinaryOperator.Plus) | operator(MINUS, PythonBinaryOperator.Minus))

  private def term[$: P]: P[PythonExpression[Parsed]] = binaryLeft(factor, MULTLIKEOP.map(PythonBinaryOperator.bySymbol))

  private def factor[$: P]: P[PythonExpression[Parsed]] =
    P(captured(UNARYPREFIX ~ SPACES.? ~ factor)).map { case (range, (symbol, operand)) =>
      PythonUnary[Parsed](range, PythonUnaryOperator.bySymbol(symbol), operand)
    } | power

  private def power[$: P]: P[PythonExpression[Parsed]] =
    P(Index ~~ (awaitExpression | primary) ~~ (SPACES.? ~ DOUBLESTAR ~ SPACES.? ~ factor ~~ Index).?).map {
      case (start, base, Some((exponent, end))) => PythonBinary[Parsed](origin(span(start, end)), base, PythonBinaryOperator.Power, exponent)
      case (_, base, None) => base
    }

  private def awaitExpression[$: P]: P[PythonExpression[Parsed]] =
    P(captured(AWAIT ~~ SPACES ~~ primary)).map(PythonAwait[Parsed](_, _))

  /** `(yield value)` */
  private def parenthesizedYield[$: P]: P[PythonExpression[Parsed]] = P(LPAR ~~ SPACES.? ~~ yieldExpression ~~ SPACES.? ~~ RPAR)

  /** `(a)`, a tuple `(a, b)` or `()`, or a generator expression `(x for x in xs)`. */
  private def parenthesizedOrTuple[$: P]: P[PythonExpression[Parsed]] =
    P(captured(LPAR ~~ SPACES.? ~~ (listItem ~~ SPACES.? ~~ (comprehensionClauses.map(Left(_)) |
      (COMMA ~~ SPACES.? ~~ listItems).?.map(Right(_)))).? ~~ SPACES.? ~~ RPAR)).map {
      case (range, None) => PythonTuple[Parsed](range, Vector.empty)
      case (range, Some((element, Left(clauses)))) => PythonComprehension[Parsed](range, PythonComprehensionKind.Generator, element, None, clauses)
      case (range, Some((head, Right(None)))) => PythonParenthesized[Parsed](range, head)
      case (range, Some((head, Right(Some(rest))))) => PythonTuple[Parsed](range, (head +: rest).toVector)
    }

  // ==========================================
  // 9. ATOMIC SEQUENCES
  // ==========================================

  private def primary[$: P]: P[PythonExpression[Parsed]] = P(Index ~~ atom ~~ (trailer ~~ Index).rep).map { (start, base, trailers) =>
    trailers.foldLeft(base) { case (receiver, (make, end)) => make(receiver, origin(span(start, end))) }
  }

  private def atom[$: P]: P[PythonExpression[Parsed]] = P(listDisplay | braceDisplay | parenthesizedYield | parenthesizedOrTuple | ellipsis | literal | targetAtom)

  private def ellipsis[$: P]: P[PythonExpression[Parsed]] = P(captured(ELLIPSIS)).map((range, _) => PythonLiteral[Parsed](range, PythonLiteralKind.Ellipsis, "..."))

  private type Trailer = (PythonExpression[Parsed], Origin) => PythonExpression[Parsed]

  private def trailer[$: P]: P[Trailer] = P(attributeTrailer | callTrailer | subscriptTrailer)

  private def attributeTrailer[$: P]: P[Trailer] =
    P(SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME).map(name => (receiver, range) => PythonAttribute[Parsed](range, receiver, name))

  private def callTrailer[$: P]: P[Trailer] =
    P(SPACES.? ~~ LPAR ~~ SPACES.? ~~ argumentExpressions.? ~~ SPACES.? ~~ RPAR).map { arguments =>
      (receiver, range) =>
        PythonCall[Parsed](range, receiver, arguments.getOrElse(Nil).toVector)
    }

  /** `xs[i]`, `m[i, j]`, or a slice `xs[a:b:c]`. */
  private def subscriptTrailer[$: P]: P[Trailer] =
    P(SPACES.? ~~ LSQB ~~ SPACES.? ~~ subscriptItem.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).? ~~
      SPACES.? ~~ RSQB).map(items => (receiver, range) => PythonSubscript[Parsed](range, receiver, items.toVector))

  /** An index, or a slice with its optional parts. */
  private def subscriptItem[$: P]: P[PythonExpression[Parsed]] =
    P(captured(expression.? ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression.? ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression.?).?).?)
      .filter { case (_, (index, slice)) => index.nonEmpty || slice.nonEmpty }).map {
      case (_, (Some(index), None)) => index
      case (range, (lower, Some((upper, step)))) => PythonSlice[Parsed](range, lower, upper, step.flatten)
      case (range, (None, None)) => PythonSlice[Parsed](range, None, None, None)
    }

  private def targetAtom[$: P]: P[PythonExpression[Parsed]] = P(captured(NAME)).map(PythonName[Parsed](_, _))

  /** An assignment target with its type hint: a dotted name, or one subscript of it (`items[0]`). */
  private final case class Target(name: PythonExpression[Parsed], hint: Option[PythonTypeHint])

  private def target[$: P]: P[Target] =
    P(identifierWithSubscript ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ typeHint).map((name, hint) => Target(name, Some(hint))) |
      identifierWithSubscript.map(Target(_, None))

  private def identifierWithSubscript[$: P]: P[PythonExpression[Parsed]] =
    P(captured(identifier ~~ SPACES.? ~~ LSQB ~~ SPACES.? ~~ expression ~~ SPACES.? ~~ RSQB)).map { case (range, (receiver, index)) =>
      PythonSubscript[Parsed](range, receiver, Vector(index))
    } | identifier

  /** A dotted name such as `self.size`. */
  private def identifier[$: P]: P[PythonExpression[Parsed]] =
    P(Index ~~ NAME ~~ Index ~~ (SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME ~~ Index).rep).map { (start, first, firstEnd, rest) =>
      rest.foldLeft[PythonExpression[Parsed]](PythonName[Parsed](origin(span(start, firstEnd)), first)) { case (receiver, (name, end)) =>
        PythonAttribute[Parsed](origin(span(start, end)), receiver, name)
      }
    }

  // ==========================================
  // 10. VALUE LITERALS
  // ==========================================

  /** `[a, b]`, or a list comprehension. */
  private def listDisplay[$: P]: P[PythonExpression[Parsed]] =
    P(captured(LSQB ~~ SPACES.? ~~ (listItem ~~ (comprehensionClauses.map(Left(_)) |
      (SPACES.? ~~ COMMA ~~ SPACES.? ~~ listItems).?.map(rest => Right(rest.getOrElse(Nil))))).? ~~ SPACES.? ~~ RSQB)).map {
      case (range, None) => PythonList[Parsed](range, Vector.empty)
      case (range, Some((element, Left(clauses)))) => PythonComprehension[Parsed](range, PythonComprehensionKind.List, element, None, clauses)
      case (range, Some((head, Right(rest)))) => PythonList[Parsed](range, (head +: rest).toVector)
    }

  /** A dict `{k: v, **defaults}` or set `{a}`, or a dict or set comprehension. Mixing entries and items is no Python. */
  private def braceDisplay[$: P]: P[PythonExpression[Parsed]] =
    P(captured(LBRACE ~~ SPACES.? ~~ (braceItem ~~ (comprehensionClauses.map(Left(_)) |
      (SPACES.? ~~ COMMA ~~ SPACES.? ~~ braceItem.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?).?
        .map(rest => Right(rest.getOrElse(Nil))))).? ~~ SPACES.? ~~ RBRACE))
      .map {
        case (range, None) => Some(PythonDict[Parsed](range, Vector.empty, Vector.empty))
        case (range, Some((BraceItem.Entry(key, value), Left(clauses)))) =>
          Some(PythonComprehension[Parsed](range, PythonComprehensionKind.Dict, key, Some(value), clauses))
        case (range, Some((BraceItem.Value(element), Left(clauses)))) =>
          Some(PythonComprehension[Parsed](range, PythonComprehensionKind.Set, element, None, clauses))
        case (_, Some((_: BraceItem.Unpacked, Left(_)))) => None
        case (range, Some((head, Right(rest)))) =>
          val items = head +: rest
          val entries = items.collect { case BraceItem.Entry(key, value) => (key, value) }.toVector
          val values = items.collect { case BraceItem.Value(value) => value }.toVector
          val unpacked = items.collect { case BraceItem.Unpacked(mapping) => mapping }.toVector
          if values.nonEmpty && (entries.nonEmpty || unpacked.nonEmpty) then None
          else if values.nonEmpty then Some(PythonSet[Parsed](range, values))
          else Some(PythonDict[Parsed](range, entries, unpacked))
      }.filter(_.nonEmpty).map(_.get)

  private enum BraceItem {
    case Entry(key: PythonExpression[Parsed], value: PythonExpression[Parsed])
    case Value(value: PythonExpression[Parsed])
    case Unpacked(mapping: PythonStarred[Parsed])
  }

  private def braceItem[$: P]: P[BraceItem] =
    P(captured("**" ~~ SPACES.? ~~ bitwiseOr).map((range, value) => BraceItem.Unpacked(PythonStarred[Parsed](range, value, double = true))) |
      P(expression ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression).?).map {
        case (key, Some(value)) => BraceItem.Entry(key, value)
        case (value, None) => BraceItem.Value(value)
      } | listItem.map(BraceItem.Value(_)))

  private def literalOf[$: P](kind: PythonLiteralKind, rule: => P[Unit]): P[PythonExpression[Parsed]] =
    P(captured(rule.!)).map { (range, raw) =>
      PythonLiteral[Parsed](range, kind, raw)
    }

  private def decimalInteger[$: P]: P[Unit] = P(nonzero_digit ~~ (P("_").? ~~ digit).rep | P("0").rep(1, sep = P("_").?))

  private def binaryInteger[$: P]: P[Unit] = P("0" ~~ CharIn("bB") ~~ (P("_").? ~~ bindigit).rep(1))

  private def octalInteger[$: P]: P[Unit] = P("0" ~~ CharIn("oO") ~~ (P("_").? ~~ octdigit).rep(1))

  private def hexInteger[$: P]: P[Unit] = P("0" ~~ CharIn("xX") ~~ (P("_").? ~~ hexdigit).rep(1))

  private def integer[$: P]: P[PythonExpression[Parsed]] = P(literalOf(PythonLiteralKind.HexInteger, hexInteger) |
    literalOf(PythonLiteralKind.OctalInteger, octalInteger) | literalOf(PythonLiteralKind.BinaryInteger, binaryInteger) |
    literalOf(PythonLiteralKind.Integer, decimalInteger))

  private def pointFloat[$: P]: P[Unit] = P(digitpart.? ~~ fraction | digitpart ~~ ".")

  private def exponentFloat[$: P]: P[Unit] = P((pointFloat | digitpart) ~~ exponent)

  private def number[$: P]: P[PythonExpression[Parsed]] = P(literalOf(PythonLiteralKind.Float, exponentFloat | pointFloat) | integer)

  private def literal[$: P]: P[PythonExpression[Parsed]] = P(complexNumber | number |
    literalOf(PythonLiteralKind.Boolean, P(("True" | "False") ~~ !ID_CONTINUE)) | literalOf(PythonLiteralKind.NoneValue, NONE) | formattedText | strings)

  private def complexNumber[$: P]: P[PythonExpression[Parsed]] =
    P(captured((number ~~ CharIn("jJ") ~~ !ID_CONTINUE).!)).map((range, raw) => PythonLiteral[Parsed](range, PythonLiteralKind.Imaginary, raw))

  /** A string, with a prefix (`f"…"`, `r"…"`, `b"…"`) as written; adjacent plain strings are one string, adjacent strings
    * with a prefix stay apart.
    */
  private def strings[$: P]: P[PythonExpression[Parsed]] =
    P(captured(stringPiece ~~ (SPACES.? ~~ stringPiece).rep)).map {
      case (range, (None, raw, _, Seq())) => PythonLiteral[Parsed](range, PythonLiteralKind.Text, raw)
      case (range, (None, raw, _, rest)) if rest.forall(_._1.isEmpty) =>
        PythonLiteral[Parsed](range, PythonLiteralKind.Text, StringLiteral.quote(
          (raw +: rest.map(_._2)).map(StringLiteral.content).mkString))
      case (range, (Some(_), _, whole, Seq())) => PythonLiteral[Parsed](range, PythonLiteralKind.PrefixedText, whole)
      case (range, (_, _, whole, rest)) => PythonAdjacentStrings[Parsed](range, (whole +: rest.map(_._3)).toVector)
    }

  /** An f-string standing alone whose replacement fields are plain expressions ([[PythonFormattedText]]); any other
    * f-string fails here and is read by [[strings]].
    */
  private def formattedText[$: P]: P[PythonExpression[Parsed]] =
    P(captured(CharIn("fF") ~~ !CharIn("rRbBuUfF") ~~
      (formattedBody("\"\"\"") | formattedBody("'''") | formattedBody("\"") | formattedBody("'"))) ~~ !(SPACES.? ~~ stringPiece))
      .map((range, parts) => PythonFormattedText(range, parts))

  private def formattedBody[$: P](quote: String): P[Vector[Either[String, PythonExpression[Parsed]]]] =
    P(quote ~~ (formattedPiece(quote).map(Left(_)) | formattedField.map(Right(_))).rep ~~ quote).map(_.toVector)

  /** Text between fields, its escapes and doubled braces read; a line break only in triple quotes. */
  private def formattedPiece[$: P](quote: String): P[String] = {
    def plain = P(!quote ~~ !CharPred(char => char == '{' || char == '}' || char == '\\') ~~ (if quote.length == 1 then !"\n" else Pass) ~~ AnyChar)

    def escaped = P(("\\" ~~ ("u" ~~ CharIn("0-9a-fA-F").rep(exactly = 4) | AnyChar)).!.map(escape => StringLiteral.content("\"" + escape + "\"")))

    P(("{{".!.map(_ => "{") | "}}".!.map(_ => "}") | escaped | plain.!).rep(1)).map(_.mkString)
  }

  private def formattedField[$: P]: P[PythonExpression[Parsed]] = P("{" ~~ SPACES.? ~~ expression ~~ SPACES.? ~~ "}")

  /** A string's prefix, its quoted text and the whole piece as written. */
  private def stringPiece[$: P]: P[(Option[String], String, String)] =
    P(CharIn("rRbBuUfF").rep(min = 1, max = 2).!.? ~~ STRING).map((prefix, raw) => (prefix, raw, prefix.getOrElse("") + raw))

  // ==========================================
  // 11. TYPE HINTS
  // ==========================================

  private def collectionType[$: P]: P[PythonTypeHint] =
    P("list" ~~ LSQB ~~ SPACES.? ~~ typedHintRule ~~ SPACES.? ~~ RSQB).map(ListOf(_))
      | P("ClassVar" ~~ LSQB ~~ SPACES.? ~~ typedHintRule ~~ SPACES.? ~~ RSQB).map(ClassVar(_))
      | P("array" ~~ LSQB ~~ SPACES.? ~~ typedHintRule ~~ SPACES.? ~~ RSQB).map(ArrayOf(_))
      | P("set" ~~ LSQB ~~ SPACES.? ~~ typedHintRule ~~ SPACES.? ~~ RSQB).map(SetOf(_))
      | P("dict" ~~ LSQB ~~ SPACES.? ~~ typedHintRule ~~ SPACES.? ~~ COMMA ~~ SPACES.? ~~ typedHintRule ~~ SPACES.? ~~ RSQB).map(DictOf(_, _))

  private def atomicType[$: P]: P[PythonTypeHint] =
    P(collectionType
      | P(NONE).map(_ => Builtin.NoneType)
      | P("bool" ~~ !ID_CONTINUE).map(_ => Builtin.Boolean)
      | P("Any" ~~ !ID_CONTINUE).map(_ => Builtin.AnyValue)
      | P("str" ~~ !ID_CONTINUE).map(_ => Builtin.Text)
      | P("int" ~~ !ID_CONTINUE).map(_ => Builtin.Integer)
      | P("float" ~~ !ID_CONTINUE).map(_ => Builtin.Float)
      | NAME.map(Named(_)))

  /** A hint as written: one the typed hints read, else [[PythonTypeHint.Other]]. */
  private def typeHint[$: P]: P[PythonTypeHint] = P(disjunction.!).map(text => typedHint(text.trim))

  private def typedHint(text: String): PythonTypeHint =
    fastparse.parse(text, typedHintOnly(using _)) match {
      case Parsed.Success(value, _) => value
      case _: Parsed.Failure => Other(text)
    }

  private def typedHintOnly[$: P]: P[PythonTypeHint] = P(typedHintRule ~~ End)

  /** A hint, or a quoted one: a forward reference (`-> "Shape"`) means the type it names. */
  private def typedHintRule[$: P]: P[PythonTypeHint] =
    P(("\"" ~~ SPACES.? ~~ unquotedHint ~~ SPACES.? ~~ "\"") | ("'" ~~ SPACES.? ~~ unquotedHint ~~ SPACES.? ~~ "'") | unquotedHint)

  private def unquotedHint[$: P]: P[PythonTypeHint] =
    P((atomicType ~~ SPACES.? ~~ VBAR ~~ SPACES.? ~~ typedHintRule).map(Union(_, _)) | atomicType)
}
