package it.evadid.vm.pipeline.pythoncode

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.parsing.generic.CodeLexer.*
import it.evadid.vm.parsing.source.{SourceLines, SourceSpan}
import it.evadid.vm.pipeline.pythoncode.PythonTypeHint.*

/** Module 2: the Python grammar. It reads the normalized text ([[PythonSourceText]]) and gives every node the span of
  * the `original` text. Any text is read: a line the grammar cannot read becomes a [[PythonUnparsable]] node, and valid
  * Python without a shared form becomes [[PythonUnsupportedStatement]]/[[PythonUnsupportedExpression]] nodes with the
  * reason. Those recognizer rules run after the supported forms and before the unparsable fallback, so broken lines stay
  * unparsable.
  */
private[pythoncode] final class PythonGrammar(original: String, input: PythonSourceText) {
  private val lines = SourceLines(original)

  /** The original span of the normalized characters `[start, end)`, without trailing whitespace. */
  private def span(start: Int, end: Int): SourceSpan = {
    val last = (end - 1 to start by -1).find(index => !input.text(index).isWhitespace)
    val from = input.originalOffset(start)
    last.fold(lines.span(from, from))(index => lines.span(from, input.originalOffset(index) + 1))
  }

  private def captured[A, $: P](rule: => P[A]): P[(SourceSpan, A)] =
    P(Index ~~ rule ~~ Index).map((start, value, end) => (span(start, end), value))

  private def blockOf(range: SourceSpan, statements: Seq[PythonStatement]): PythonBlock =
    PythonBlock(if statements.isEmpty then range else lines.span(statements.head.span.start, statements.last.span.end), statements.toVector)

  /** A dotted name such as `turtle.forward` of a target, without its subscript. */
  private def dottedName(target: PythonExpression): String = target match {
    case PythonName(_, name) => name
    case PythonAttribute(_, receiver, name) => s"${dottedName(receiver)}.$name"
    case PythonSubscript(_, receiver, _) => dottedName(receiver)
    case _ => ""
  }

  /** The last name of a target: `size` of `self.size`. */
  private def lastName(target: PythonExpression): String = target match {
    case PythonAttribute(_, _, name) => name
    case PythonSubscript(_, receiver, _) => lastName(receiver)
    case other => dottedName(other)
  }

  /** Why a line cannot be read, for common mistakes. */
  private def unreadable(text: String): String =
    Seq("if" -> "If statements must end with ':'", "while" -> "While statements must end with ':'", "for" -> "For statements must use range(...)",
        "else" -> "Else statements must end with ':'")
      .collectFirst { case (keyword, message) if text == keyword || text.startsWith(keyword + " ") || text.startsWith(keyword + "(") => message }
      .getOrElse(PythonProgramParser.unreadableLine)

  // ==========================================
  // 1. HELPER
  // ==========================================

  /** Exactly the block's indentation; deeper lines belong to nested blocks. */
  private def checkIndent[$: P](level: Int): P[Unit] = P(" ".rep(exactly = level) ~~ !" ")

  private def INLINE_WS[$: P]: P[Unit] = P(CharsWhileIn(" \t", 0))

  /** A block is indented like its first line that is neither blank nor only a comment. */
  private def nextExecutionBlock[$: P](level: Int): P[PythonBlock] = {
    val text = summon[P[Any]].input
    P(Index).flatMapX { start =>
      blockIndent(text.slice(start, text.length)) match {
        case Some(indent) if indent > level => executionBlock(indent)
        case _ => Fail
      }
    }
  }

  /** The block after a header's `:`: indented lines, or simple statements on the header's own line (`if x: y = 1`). */
  private def suite[$: P](level: Int): P[PythonBlock] =
    P(SPACES.? ~~ NEWLINE ~~ nextExecutionBlock(level)) |
      P(INLINE_WS ~~ captured(simpleLine(level)) ~~ NEWLINE).map(blockOf(_, _))

  private def blockIndent(rest: String): Option[Int] =
    rest.split("\n", -1).iterator.map(line => line.takeWhile(_ == ' ').length -> line.trim)
      .find((_, content) => content.nonEmpty && !content.startsWith("#")).map(_._1)

  // ==========================================
  // 2. PROGRAM
  // ==========================================

  def module[$: P]: P[Vector[PythonStatement]] = P(NEWLINE.rep ~~ statement(0).rep ~~ End).map(_.flatten.toVector)

  // ==========================================
  // 3. SEQUENCES OF STATEMENTS OR EXPRESSIONS
  // ==========================================

  private def executionBlock[$: P](indent: Int): P[PythonBlock] =
    P(captured(indentedStatement(indent).rep(1))).map((range, statements) => blockOf(range, statements.flatten))

  private def parameters[$: P]: P[Seq[PythonParameter]] = P(parameter.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)))

  private def parameter[$: P]: P[PythonParameter] =
    P(captured(target ~~ (SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression).?)).map { case (range, (Target(name, hint), value)) =>
      PythonParameter(range, lastName(name), hint, value)
    }

  /** A base class, or a keyword such as `metaclass=M`. */
  private def classBase[$: P]: P[PythonExpression] =
    P(captured(target ~~ (SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression).?)).map {
      case (_, (Target(base, _), None)) => base
      case (range, (Target(name, _), Some(value))) => PythonKeywordArgument(range, lastName(name), value)
    }

  private def importedNames[$: P]: P[Seq[String]] =
    P(target.map(target => dottedName(target.name)).rep(sep = P(SPACES.? ~ COMMA ~ SPACES.?)) | LPAR ~ importedNames ~ RPAR)

  private def argumentExpressions[$: P]: P[Seq[PythonExpression]] = P(argument.rep(sep = P(SPACES.? ~ COMMA ~ SPACES.?)))

  /** A positional argument or a keyword argument such as `file=sys.stderr` (not `a == b`). */
  private def argument[$: P]: P[PythonExpression] =
    P(captured(NAME ~~ SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ expression).map { case (range, (name, value)) => PythonKeywordArgument(range, name, value) }
      | captured(("**" | "*") ~~ SPACES.? ~~ expression).map((range, _) =>
        PythonUnsupportedExpression(range, "Unpacking arguments with * or ** is not supported."))
      | captured(expression ~~ comprehensionClauses.!.?).map {
        case (_, (value, None)) => value
        case (range, (_, Some(_))) => PythonUnsupportedExpression(range, comprehensionReason)
      })

  // ==========================================
  // 4. STATEMENTS TYPES
  // ==========================================

  private def emptyLine[$: P]: P[Unit] = P(INLINE_WS ~~ NEWLINE)

  private def indentedStatement[$: P](level: Int): P[Seq[PythonStatement]] =
    P(" ".rep(level) ~~ commentLine).map(Seq(_))
      | P(checkIndent(level) ~~ statement(level))
      | P(" ".rep(exactly = level) ~~ captured(" ".rep(1) ~~ ANYLINE) ~~ NEWLINE).map((range, _) =>
        Seq(PythonUnparsable(range, "Unexpected indentation.")))
      | emptyLine.map(_ => Nil)

  private def comment[$: P]: P[PythonComment] =
    P(captured("#" ~~ CharsWhile(_ != '\n', 0).!)).map((range, text) => PythonComment(range, text.trim))

  private def commentLine[$: P]: P[PythonComment] = P(INLINE_WS ~~ comment ~~ NEWLINE)

  private def trailingComment[$: P]: P[Option[PythonComment]] = P(INLINE_WS ~~ comment.? ~~ INLINE_WS)

  /** Simple statements separated by `;`, with a trailing comment. */
  private def simpleLine[$: P](level: Int): P[Seq[PythonStatement]] =
    P(simpleStatement(level).rep(1, sep = P(SPACES ~~ SEMI ~~ SPACES)) ~~ (SPACES ~~ SEMI).? ~~ trailingComment)
      .map((statements, comment) => statements.flatten ++ comment)

  private def statement[$: P](level: Int): P[Seq[PythonStatement]] = P(
    commentLine.map(Seq(_))
      | (simpleLine(level) ~~ NEWLINE)
      | compoundStatement(level).map(Seq(_))
      | emptyLine.map(_ => Nil)
      | unsupportedStatement(level).map(Seq(_))
      | P(captured(INLINE_WS ~~ ANYLINE) ~~ NEWLINE).map((range, text) => Seq(PythonUnparsable(range, unreadable(text.trim))))
  )

  private def compoundStatement[$: P](level: Int): P[PythonStatement] =
    P(ifStatement(level) | whileStatement(level) | forStatement(level) | tryStatement(level) | classDef(level) | functionDef(level))

  /** A simple statement; a blank rest of the line is none. */
  private def simpleStatement[$: P](level: Int): P[Option[PythonStatement]] = P(
    P(importStatement | assignment | declaration).map(Some(_)) | emptyLine.map(_ => None)
      | P(captured(PASS).map((range, _) => PythonPass(range))
        | captured(BREAK).map((range, _) => PythonBreak(range))
        | captured(CONTINUE).map((range, _) => PythonContinue(range))
        | captured(DEL ~~ SPACES ~~ primary.filter(_.isInstanceOf[PythonSubscript]) ~~ !(SPACES.? ~~ COMMA)).map(PythonDelete(_, _))
        | captured(RETURN ~~ (SPACES ~~ tupleOrExpression).?).map(PythonReturn(_, _))
        | captured(RAISE ~~ (SPACES ~~ expression).? ~~ (SPACES ~~ FROM ~~ SPACES ~~ expression).?).map { case (range, (value, cause)) =>
          PythonRaise(range, value, cause)
        }
        | captured(GLOBAL ~~ SPACES ~~ NAME.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map((range, names) => PythonGlobal(range, names.toVector))
        | captured(tupleOrExpression).map(PythonExpressionStatement(_, _))).map(Some(_))
  )

  private def importStatement[$: P]: P[PythonStatement] =
    P(captured(FROM ~~ SPACES ~~ moduleName ~~ SPACES ~~ IMPORT ~~ SPACES.? ~~ STAR).map((range, name) => PythonImportFrom(range, name, Vector.empty, true))
      | captured(FROM ~~ SPACES ~~ moduleName ~~ SPACES ~~ IMPORT ~~ SPACES ~~ importedNames).map { case (range, (name, names)) =>
        PythonImportFrom(range, name, names.toVector, false)
      }
      | captured(IMPORT ~~ SPACES ~~ moduleName).map(PythonImport(_, _)))

  /** A module path such as `turtle` or `os.path`. */
  private def moduleName[$: P]: P[String] = P(NAME ~~ (SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME).rep).!.map(_.replaceAll("\\s", ""))

  // ==========================================
  // 5. INDIVIDUAL STATEMENTS
  // ==========================================

  /** `if … elif … else …`; an `elif` is an else block holding the nested `if`. */
  private def ifStatement[$: P](level: Int): P[PythonStatement] =
    P(captured(IF ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ P(elifBranch(level) | elseBranch(level)).?)).map {
      case (range, (condition, body, otherwise)) => PythonIf(range, condition, body, otherwise)
    }

  private def elifBranch[$: P](level: Int): P[PythonBlock] =
    P(checkIndent(level) ~~ captured(ELIF ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ P(elifBranch(level) | elseBranch(level)).?))
      .map { case (range, (condition, body, otherwise)) => PythonBlock(range, Vector(PythonIf(range, condition, body, otherwise))) }

  private def elseBranch[$: P](level: Int): P[PythonBlock] = P(checkIndent(level) ~~ ELSE ~~ SPACES.? ~~ COLON ~~ suite(level))

  private def whileStatement[$: P](level: Int): P[PythonStatement] =
    P(captured(WHILE ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ elseBranch(level).?)).map {
      case (range, (condition, body, otherwise)) => PythonWhile(range, condition, body, otherwise)
    }

  private def forStatement[$: P](level: Int): P[PythonStatement] =
    P(captured((ASYNC ~~ SPACES.?).? ~~ FOR ~~ SPACES ~~ loopTargets ~~ SPACES ~~ IN ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(level) ~~
      elseBranch(level).?)).map { case (range, (async, element, iterable, body, otherwise)) =>
      PythonFor(range, element, iterable, body, otherwise, async.nonEmpty)
    }

  /** A loop variable; a full expression would read `x in range(3)` as a membership test. */
  private def loopTarget[$: P]: P[PythonExpression] = P(captured(("_" ~~ !ID_CONTINUE).!).map(PythonName(_, _)) | targetAtom)

  /** One loop variable, or several (`for i, x in …`), which have no shared form. */
  private def loopTargets[$: P]: P[PythonExpression] =
    P(captured(loopTarget ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ loopTarget).rep ~~ (SPACES.? ~~ COMMA).!.?)).map {
      case (_, (single, Seq(), None)) => single
      case (range, _) => PythonUnsupportedExpression(range, "Loops over several variables are not supported.")
    }

  private def tryStatement[$: P](level: Int): P[PythonStatement] =
    P(captured(TRY ~~ SPACES.? ~~ COLON ~~ suite(level) ~~ exceptHandler(level).rep ~~ NEWLINE.? ~~ elseBranch(level).? ~~ finallyBlock(level).?)).map {
      case (range, (body, handlers, otherwise, finalBody)) => PythonTry(range, body, handlers.toVector, otherwise, finalBody)
    }

  private def finallyBlock[$: P](level: Int): P[PythonBlock] = P(checkIndent(level) ~~ FINALLY ~~ SPACES ~~ COLON ~~ suite(level))

  private def exceptHandler[$: P](level: Int): P[PythonExceptHandler] =
    P(checkIndent(level) ~~ captured(EXCEPT ~~ SPACES ~~ STAR ~~ SPACES ~~ expression ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ SPACES.? ~~ COLON ~~
      suite(level))).map { case (range, (exception, name, body)) => PythonExceptHandler(range, Some(exception), name, true, body) }
      | P(checkIndent(level) ~~ captured(EXCEPT ~~ SPACES ~~ expression.? ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ SPACES.? ~~ COLON ~~
        suite(level))).map { case (range, (exception, name, body)) => PythonExceptHandler(range, exception, name, false, body) }

  // Assignments

  private def assignment[$: P]: P[PythonStatement] = P(simpleAssignment | augmentedAssignment)

  private def augmentedAssignment[$: P]: P[PythonStatement] =
    P(captured(target ~~ SPACES.? ~~ AUGASSIGN ~~ SPACES.? ~~ expression)).map { case (range, (Target(name, _), operator, value)) =>
      PythonAugmentedAssignment(range, name, PythonBinaryOperator.bySymbol(operator.dropRight(1)), value)
    }

  /** An annotated name without a value, e.g. `x: float`. */
  private def declaration[$: P]: P[PythonStatement] =
    P(captured(identifier ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ typeHint ~~ !(SPACES.? ~~ ASSIGN))).map { case (range, (name, hint)) =>
      PythonAssignment(range, name, Some(hint), None)
    }

  private def simpleAssignment[$: P]: P[PythonStatement] =
    P(captured(target ~~ SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ tupleOrExpression)).map { case (range, (Target(name, hint), value)) =>
      PythonAssignment(range, name, hint, Some(value))
    }

  // Definitions

  private def decorator[$: P](level: Int): P[String] = P("@" ~~ NAME ~~ INLINE_WS ~~ NEWLINE ~~ checkIndent(level))

  private def functionDef[$: P](level: Int): P[PythonStatement] = P(captured(decorator(level).rep ~~ (ASYNC ~~ SPACES).? ~~ DEF ~~ SPACES ~~ NAME ~~
    SPACES.? ~~ LPAR ~~ SPACES.? ~~ parameters ~~ SPACES.? ~~ (COMMA ~~ SPACES.?).? ~~ RPAR ~~ (SPACES.? ~~ RARROW ~~ SPACES.? ~~ typeHint).? ~~
    SPACES.? ~~ COLON ~~ suite(level))).map { case (range, (decorators, async, name, parameterSeq, returnType, body)) =>
    PythonFunctionDef(range, name, parameterSeq.toVector, returnType, body, async.nonEmpty, decorators.toVector)
  }

  private def classDef[$: P](level: Int): P[PythonStatement] = P(captured((ASYNC ~~ SPACES).? ~~ CLASS ~~ SPACES ~~ NAME ~~
    (SPACES.? ~~ LPAR ~~ SPACES.? ~~ classBase.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ SPACES.? ~~ RPAR).? ~~ SPACES.? ~~ COLON ~~
    suite(level))).map { case (range, (async, name, bases, body)) =>
    PythonClassDef(range, name, bases.toVector.flatten, body, async.nonEmpty)
  }

  // ==========================================
  // 6. VALID SYNTAX WITHOUT A SHARED FORM
  // ==========================================

  /** Valid Python that the shared tree cannot represent, kept with the reason. These rules run after every supported
    * form and before the unparsable fallback, so broken lines stay unparsable; a rule that finds no unsupported part
    * fails, which leaves the line to the supported grammar's errors.
    */
  private def unsupportedStatement[$: P](level: Int): P[PythonStatement] =
    P(withStatement(level) | matchStatement(level) | unsupportedDefinition(level) | unsupportedClass(level) | unsupportedLine)

  private def unsupported[$: P](rule: => P[String]): P[PythonStatement] =
    P(captured(rule)).map((range, reason) => PythonUnsupportedStatement(range, reason))

  /** The lines of a block indented deeper than `level`, skipped. */
  private def rawBlock[$: P](level: Int): P[Unit] = {
    def deeper = P(" ".rep(level + 1) ~~ CharsWhile(_ != '\n') ~~ NEWLINE)
    P(emptyLine.rep ~~ deeper ~~ (emptyLine | deeper).rep)
  }

  /** The block after a header's `:`, skipped, or simple statements on the header's line. */
  private def rawSuite[$: P](level: Int): P[Unit] =
    P(SPACES.? ~~ NEWLINE ~~ rawBlock(level)) | P(INLINE_WS ~~ simpleLine(level) ~~ NEWLINE).map(_ => ())

  private def withItem[$: P]: P[Unit] = P(expression ~~ (SPACES ~~ AS ~~ SPACES ~~ primary).?).map(_ => ())

  private def withItems[$: P]: P[Unit] = P(withItem.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  private def withStatement[$: P](level: Int): P[PythonStatement] = unsupported(P((ASYNC ~~ SPACES).? ~~ WITH ~~ SPACES.? ~~
    (P(LPAR ~~ SPACES.? ~~ withItems ~~ SPACES.? ~~ RPAR) | withItems) ~~ SPACES.? ~~ COLON ~~ rawSuite(level))
    .map(_ => "with statements are not supported."))

  private def matchStatement[$: P](level: Int): P[PythonStatement] = unsupported(P(NAME_OR_MATCH ~~ SPACES.? ~~ tupleOrExpression ~~
    SPACES.? ~~ COLON ~~ SPACES.? ~~ NEWLINE ~~ rawBlock(level)).map(_ => "match statements are not supported."))

  /** Decorators as written, e.g. `lru_cache(None)`. */
  private def decorators[$: P](level: Int): P[Seq[String]] =
    P("@" ~~ SPACES.? ~~ expression.! ~~ trailingComment ~~ NEWLINE ~~ checkIndent(level)).map((decorator, _) => decorator).rep

  private def annotationHint[$: P]: P[Unit] = P(SPACES.? ~~ COLON ~~ SPACES.? ~~ expression).map(_ => ())

  /** A parameter's kind: `/`, `*`, `**`, `annotated` or `plain`. */
  private def fullParameter[$: P]: P[String] = P(
    P("/").map(_ => "/") |
      P("**" ~~ SPACES.? ~~ NAME ~~ annotationHint.?).map(_ => "**") |
      P("*" ~~ (SPACES.? ~~ NAME ~~ annotationHint.?).?).map(_ => "*") |
      P(NAME ~~ annotationHint.!.? ~~ (SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ expression).?).map((_, hint, _) => if hint.nonEmpty then "annotated" else "plain"))

  /** A function with decorators that take arguments, `*args`, `**kwargs`, `/`, or type hints the supported grammar does
    * not read.
    */
  private def unsupportedDefinition[$: P](level: Int): P[PythonStatement] = P(captured(decorators(level) ~~
    (ASYNC ~~ SPACES).? ~~ DEF ~~ SPACES ~~ NAME ~~ SPACES.? ~~ LPAR ~~ SPACES.? ~~ captured(fullParameter).rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~
    (SPACES.? ~~ COMMA).? ~~ SPACES.? ~~ RPAR ~~ (SPACES.? ~~ RARROW ~~ SPACES.? ~~ expression.!).? ~~ SPACES.? ~~ COLON ~~ rawSuite(level))
    .map { case (range, (decorators, _, name, parameters, returnHint)) =>
      val kinds = parameters.map(_._2)
      Option.when(decorators.exists(decorator => !decorator.forall(char => char.isLetterOrDigit || char == '_')))(
        "Decorators with arguments or dotted names are not supported.")
        .orElse(Option.when(kinds.exists(Set("/", "*", "**")))("Parameters with *, ** or / are not supported."))
        .orElse(Option.when(kinds.contains("annotated") || returnHint.nonEmpty)("These type hints are not supported."))
        .map(reason => PythonUnsupportedStatement(range, reason, Some(PythonFunctionOutline(name, decorators.toVector,
          parameters.toVector.map((parameter, _) => outlineParameter(parameter.text(original))), returnHint.map(_.trim)))))
    }.filter(_.nonEmpty).map(_.get))

  /** A parameter as written, named without its `*` or `**`; `/` and a bare `*` have no name. */
  private def outlineParameter(text: String): PythonFunctionOutline.Parameter =
    PythonFunctionOutline.Parameter(text.dropWhile(char => char == '*' || char.isWhitespace).takeWhile(char => char.isLetterOrDigit || char == '_'), text)

  private def unsupportedClass[$: P](level: Int): P[PythonStatement] = unsupported(P(decorators(level) ~~ CLASS ~~ SPACES ~~ NAME ~~
    (SPACES.? ~~ LPAR ~~ SPACES.? ~~ argumentExpressions ~~ (SPACES.? ~~ COMMA).? ~~ SPACES.? ~~ RPAR).!.? ~~ SPACES.? ~~ COLON ~~
    rawSuite(level)).map { (decorators, _, bases) =>
      Option.when(decorators.nonEmpty)("Class decorators are not supported.").orElse(bases.map(_ => "Inheritance is not supported."))
    }.filter(_.nonEmpty).map(_.get))

  /** A simple statement without a shared form, alone on its line; a trailing comment is dropped. */
  private def unsupportedLine[$: P]: P[PythonStatement] =
    P(unsupported(unsupportedSimpleStatement) ~~ (SPACES.? ~~ SEMI).? ~~ trailingComment ~~ NEWLINE).map((statement, _) => statement)

  private def yieldExpression[$: P]: P[Unit] =
    P(YIELD ~~ (SPACES ~~ (P(FROM ~~ SPACES ~~ expression).map(_ => ()) | tupleOrExpression.map(_ => ()))).?)

  /** An assignment value; `true` for `yield`. */
  private def assignedValue[$: P]: P[Boolean] = P(yieldExpression.map(_ => true) | tupleOrExpression.map(_ => false))

  private val sliceReason = "Slices are not supported."

  /** A target a value can be assigned to; `*rest` unpacks. */
  private def assignTarget[$: P]: P[Boolean] = P(P("*" ~~ SPACES.? ~~ primary).map(_ => true) | primary.filter {
    case _: PythonName | _: PythonAttribute | _: PythonSubscript | _: PythonList | _: PythonTuple => true
    case PythonUnsupportedExpression(_, reason) => reason == sliceReason
    case _ => false
  }.map(_ => false))

  /** Targets with their count and whether one unpacks. */
  private def assignTargets[$: P]: P[(Int, Boolean)] =
    P(assignTarget.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).!.?)
      .map((targets, comma) => (targets.size + comma.size, targets.contains(true)))

  private def importAlias[$: P]: P[Unit] = P(moduleName ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).?).map(_ => ())

  private def importNames[$: P]: P[Unit] =
    P(P(NAME ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).?).rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?).map(_ => ())

  private def typeParameters[$: P]: P[Unit] = P(LSQB ~~ SPACES.? ~~ P("*".rep(max = 2) ~~ NAME ~~ annotationHint.?)
    .rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ SPACES.? ~~ RSQB).map(_ => ())

  private def unsupportedSimpleStatement[$: P]: P[String] = P(
    P(DEL ~~ SPACES ~~ tupleOrExpression).map(_ => "Only del of one entry (del d[k]) is supported.") |
      P(ASSERT ~~ SPACES ~~ expression ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ expression).?).map(_ => "assert statements are not supported.") |
      P(NONLOCAL ~~ SPACES ~~ NAME.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map(_ => "nonlocal is not supported.") |
      yieldExpression.map(_ => "yield is not supported.") |
      P(NAME_OR_TYPE ~~ SPACES ~~ NAME ~~ (SPACES.? ~~ typeParameters).? ~~ SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression)
        .map(_ => "Type aliases are not supported.") |
      P(IMPORT ~~ SPACES ~~ importAlias.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map(_ => "This form of import is not supported.") |
      P(FROM ~~ SPACES.? ~~ (P(".".rep(1) ~~ SPACES.? ~~ moduleName.?).map(_ => ()) | moduleName.map(_ => ())) ~~ SPACES ~~ IMPORT ~~ SPACES.? ~~
        ("*" | P(LPAR ~~ SPACES.? ~~ importNames ~~ SPACES.? ~~ RPAR) | importNames)).map(_ => "This form of import is not supported.") |
      P((assignTargets ~~ SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.?).rep(1) ~~ assignedValue).map { (targets, isYield) =>
        if isYield then "yield is not supported."
        else if targets.size > 1 then "Chained assignments (a = b = c) are not supported."
        else if targets.head._1 > 1 || targets.head._2 then "Unpacking assignments are not supported."
        else "This assignment target is not supported."
      } |
      P(assignTarget ~~ SPACES.? ~~ AUGASSIGN ~~ SPACES.? ~~ assignedValue).map { (_, _, isYield) =>
        if isYield then "yield is not supported." else "This assignment target is not supported."
      } |
      P(assignTarget ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ expression ~~ (SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ assignedValue).?)
        .map(_ => "This type annotation is not supported."))

  // ==========================================
  // 7. EXPRESSION TYPES
  // ==========================================

  private def expression[$: P]: P[PythonExpression] = P(lambdaExpression | namedExpression | conditionalExpression)

  /** `a if c else b`, which has no shared form. */
  private def conditionalExpression[$: P]: P[PythonExpression] =
    P(captured(disjunction ~~ (SPACES.? ~~ IF ~~ SPACES ~~ disjunction ~~ SPACES ~~ ELSE ~~ SPACES ~~ expression).!.?)).map {
      case (_, (value, None)) => value
      case (range, (_, Some(_))) => PythonUnsupportedExpression(range, "Conditional expressions (a if c else b) are not supported.")
    }

  /** An expression, or a tuple without parentheses such as `a, b` in `return a, b`. */
  private def tupleOrExpression[$: P]: P[PythonExpression] =
    P(captured(listItem ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ listItems).?)).map {
      case (_, (single, None)) => single
      case (range, (head, Some(rest))) => PythonTuple(range, (head +: rest).toVector)
    }

  /** An item of a display or tuple; `*rest` unpacks, which has no shared form. */
  private def listItem[$: P]: P[PythonExpression] =
    P(captured("*" ~~ !"*" ~~ SPACES.? ~~ bitwiseOr).map((range, _) => PythonUnsupportedExpression(range, "Unpacking with * is not supported."))
      | expression)

  /** Items after a first one, with an optional trailing comma. */
  private def listItems[$: P]: P[Seq[PythonExpression]] =
    P(listItem.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  /** The `for … in … if …` clauses of a comprehension. */
  private def comprehensionClauses[$: P]: P[Unit] =
    P((SPACES.? ~~ (ASYNC ~~ SPACES).? ~~ FOR ~~ SPACES ~~ primary.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).? ~~
      SPACES ~~ IN ~~ SPACES ~~ disjunction ~~ (SPACES.? ~~ IF ~~ SPACES ~~ disjunction).rep).rep(1)).map(_ => ())

  private val comprehensionReason = "Comprehensions and generator expressions are not supported."

  /** The shared tree has no anonymous functions. */
  private def lambdaExpression[$: P]: P[PythonExpression] =
    P(captured("lambda" ~~ !ID_CONTINUE ~~ CharsWhile(_ != ':', 0) ~~ ":" ~~ SPACES.? ~~ disjunction))
      .map((range, _) => PythonUnsupportedExpression(range, "Lambdas are not supported."))

  private def namedExpression[$: P]: P[PythonExpression] =
    P(captured(target ~~ SPACES.? ~~ COLONEQUAL ~~ SPACES.? ~~ expression)).map { case (range, (Target(name, _), value)) =>
      PythonNamedExpression(range, dottedName(name), value)
    }

  // ==========================================
  // 8. INDIVIDUAL EXPRESSIONS
  // ==========================================

  private def binaryLeft[$: P](next: => P[PythonExpression], operator: => P[PythonBinaryOperator]): P[PythonExpression] =
    P(Index ~~ next ~~ (SPACES.? ~ operator ~ SPACES.? ~ next ~~ Index).rep).map { (start, first, rest) =>
      rest.foldLeft(first) { case (left, (symbol, right, end)) => PythonBinary(span(start, end), left, symbol, right) }
    }

  private def operator[$: P](rule: => P[Unit], value: PythonBinaryOperator): P[PythonBinaryOperator] = P(rule).map(_ => value)

  private def disjunction[$: P]: P[PythonExpression] = binaryLeft(conjunction, operator(OR, PythonBinaryOperator.Or))

  private def conjunction[$: P]: P[PythonExpression] = binaryLeft(inversion, operator(AND, PythonBinaryOperator.And))

  private def inversion[$: P]: P[PythonExpression] = comparison |
    P(captured(NOT ~ SPACES.? ~ inversion)).map((range, operand) => PythonUnary(range, PythonUnaryOperator.Not, operand))

  /** Python chains comparisons: `a < b < c` means `a < b and b < c`. */
  private def comparison[$: P]: P[PythonExpression] =
    P(Index ~~ bitwiseOr ~~ (SPACES.? ~ COMPAREOP ~ SPACES.? ~ bitwiseOr ~~ Index).rep).map { (start, first, rest) =>
      rest match {
        case Seq() => first
        case Seq((symbol, right, end)) => PythonBinary(span(start, end), first, PythonBinaryOperator.bySymbol(symbol), right)
        case chain => PythonComparison(span(start, chain.last._3), first,
          chain.map((symbol, right, _) => PythonBinaryOperator.bySymbol(symbol) -> right).toVector)
      }
    }

  private def bitwiseOr[$: P]: P[PythonExpression] = binaryLeft(bitwiseXor, operator(VBAR, PythonBinaryOperator.BitOr))

  private def bitwiseXor[$: P]: P[PythonExpression] = binaryLeft(bitwiseAnd, operator(CIRCUMFLEX, PythonBinaryOperator.BitXor))

  private def bitwiseAnd[$: P]: P[PythonExpression] = binaryLeft(shift, operator(AMPER, PythonBinaryOperator.BitAnd))

  private def shift[$: P]: P[PythonExpression] = binaryLeft(sum, SHIFTOP.map(PythonBinaryOperator.bySymbol))

  private def sum[$: P]: P[PythonExpression] =
    binaryLeft(term, operator(PLUS, PythonBinaryOperator.Plus) | operator(MINUS, PythonBinaryOperator.Minus))

  private def term[$: P]: P[PythonExpression] = binaryLeft(factor, MULTLIKEOP.map(PythonBinaryOperator.bySymbol))

  private def factor[$: P]: P[PythonExpression] =
    P(captured(UNARYPREFIX ~ SPACES.? ~ factor)).map { case (range, (symbol, operand)) =>
      PythonUnary(range, PythonUnaryOperator.bySymbol(symbol), operand)
    } | power

  private def power[$: P]: P[PythonExpression] =
    P(Index ~~ (awaitExpression | primary) ~~ (SPACES.? ~ DOUBLESTAR ~ SPACES.? ~ factor ~~ Index).?).map {
      case (start, base, Some((exponent, end))) => PythonBinary(span(start, end), base, PythonBinaryOperator.Power, exponent)
      case (_, base, None) => base
    }

  private def awaitExpression[$: P]: P[PythonExpression] =
    P(captured(AWAIT ~~ SPACES ~~ primary)).map((range, _) => PythonUnsupportedExpression(range, "await is not supported."))

  /** `(a)`, a tuple `(a, b)` or `()`, or a generator expression `(x for x in xs)`, which has no shared form. */
  private def parenthesizedYield[$: P]: P[PythonExpression] =
    P(captured(LPAR ~~ SPACES.? ~~ yieldExpression ~~ SPACES.? ~~ RPAR)).map((range, _) =>
      PythonUnsupportedExpression(range, "yield is not supported."))

  private def parenthesizedOrTuple[$: P]: P[PythonExpression] =
    P(captured(LPAR ~~ SPACES.? ~~ (listItem ~~ SPACES.? ~~ (comprehensionClauses.map(_ => None) |
      (COMMA ~~ SPACES.? ~~ listItems).?.map(Some(_)))).? ~~ SPACES.? ~~ RPAR)).map {
        case (range, None) => PythonTuple(range, Vector.empty)
        case (range, Some((_, None))) => PythonUnsupportedExpression(range, comprehensionReason)
        case (_, Some((head, Some(None)))) => head
        case (range, Some((head, Some(Some(rest))))) => PythonTuple(range, (head +: rest).toVector)
      }

  // ==========================================
  // 9. ATOMIC SEQUENCES
  // ==========================================

  private def primary[$: P]: P[PythonExpression] = P(Index ~~ atom ~~ (trailer ~~ Index).rep).map { (start, base, trailers) =>
    trailers.foldLeft(base) { case (receiver, (make, end)) => make(receiver, span(start, end)) }
  }

  private def atom[$: P]: P[PythonExpression] = P(listDisplay | braceDisplay | parenthesizedYield | parenthesizedOrTuple | ellipsis | literal | targetAtom)

  private def ellipsis[$: P]: P[PythonExpression] =
    P(captured(ELLIPSIS)).map((range, _) => PythonUnsupportedExpression(range, "The ellipsis ... is not supported."))

  private type Trailer = (PythonExpression, SourceSpan) => PythonExpression

  private def trailer[$: P]: P[Trailer] = P(attributeTrailer | callTrailer | subscriptTrailer)

  private def attributeTrailer[$: P]: P[Trailer] =
    P(SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME).map(name => (receiver, range) => PythonAttribute(range, receiver, name))

  private def callTrailer[$: P]: P[Trailer] =
    P(SPACES.? ~~ LPAR ~~ SPACES.? ~~ argumentExpressions.? ~~ SPACES.? ~~ RPAR).map { arguments => (receiver, range) =>
      PythonCall(range, receiver, arguments.getOrElse(Nil).toVector)
    }

  /** `xs[i]`, or a slice `xs[a:b:c]`, which has no shared form. */
  private def subscriptTrailer[$: P]: P[Trailer] =
    P(SPACES.? ~~ LSQB ~~ SPACES.? ~~ subscriptItem.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).? ~~
      SPACES.? ~~ RSQB).map { items =>
        if items.exists(_.isEmpty) then (_, range) => PythonUnsupportedExpression(range, sliceReason)
        else (receiver, range) => PythonSubscript(range, receiver, items.flatten.toVector)
      }

  /** An index, or `None` for a slice. */
  private def subscriptItem[$: P]: P[Option[PythonExpression]] =
    P(expression.? ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression.? ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression.?).?).!.?)
      .filter((index, slice) => index.nonEmpty || slice.nonEmpty).map((index, slice) => if slice.nonEmpty then None else index)

  private def targetAtom[$: P]: P[PythonExpression] = P(captured(NAME)).map(PythonName(_, _))

  /** An assignment target with its type hint: a dotted name, or one subscript of it (`items[0]`). */
  private final case class Target(name: PythonExpression, hint: Option[PythonTypeHint])

  private def target[$: P]: P[Target] =
    P(identifierWithSubscript ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ typeHint).map((name, hint) => Target(name, Some(hint))) |
      identifierWithSubscript.map(Target(_, None))

  private def identifierWithSubscript[$: P]: P[PythonExpression] =
    P(captured(identifier ~~ SPACES.? ~~ LSQB ~~ SPACES.? ~~ expression ~~ SPACES.? ~~ RSQB)).map { case (range, (receiver, index)) =>
      PythonSubscript(range, receiver, Vector(index))
    } | identifier

  /** A dotted name such as `self.size`. */
  private def identifier[$: P]: P[PythonExpression] =
    P(Index ~~ NAME ~~ Index ~~ (SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME ~~ Index).rep).map { (start, first, firstEnd, rest) =>
      rest.foldLeft[PythonExpression](PythonName(span(start, firstEnd), first)) { case (receiver, (name, end)) =>
        PythonAttribute(span(start, end), receiver, name)
      }
    }

  // ==========================================
  // 10. VALUE LITERALS
  // ==========================================

  /** `[a, b]`, or a list comprehension, which has no shared form. */
  private def listDisplay[$: P]: P[PythonExpression] =
    P(captured(LSQB ~~ SPACES.? ~~ (listItem ~~ (comprehensionClauses.map(_ => None) |
      (SPACES.? ~~ COMMA ~~ SPACES.? ~~ listItems).?.map(rest => Some(rest.getOrElse(Nil))))).? ~~ SPACES.? ~~ RSQB)).map {
        case (range, None) => PythonList(range, Vector.empty)
        case (range, Some((_, None))) => PythonUnsupportedExpression(range, comprehensionReason)
        case (range, Some((head, Some(rest)))) => PythonList(range, (head +: rest).toVector)
      }

  /** A dict `{k: v}` or set `{a}`, or a comprehension or `**` unpacking, which have no shared form. Mixing entries and
    * items is no Python.
    */
  private def braceDisplay[$: P]: P[PythonExpression] =
    P(captured(LBRACE ~~ SPACES.? ~~ (braceItem ~~ (comprehensionClauses.map(_ => None) |
      (SPACES.? ~~ COMMA ~~ SPACES.? ~~ braceItem.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?).?
        .map(rest => Some(rest.getOrElse(Nil))))).? ~~ SPACES.? ~~ RBRACE))
      .map {
        case (range, None) => Some(PythonDict(range, Vector.empty))
        case (range, Some((_, None))) => Some(PythonUnsupportedExpression(range, comprehensionReason))
        case (range, Some((head, Some(rest)))) =>
          val items = head +: rest
          if items.contains(BraceItem.Unpacked) then Some(PythonUnsupportedExpression(range, "Unpacking with ** is not supported."))
          else {
            val entries = items.collect { case BraceItem.Entry(key, value) => (key, value) }.toVector
            val values = items.collect { case BraceItem.Value(value) => value }.toVector
            if entries.nonEmpty && values.nonEmpty then None
            else if entries.nonEmpty then Some(PythonDict(range, entries))
            else Some(PythonSet(range, values))
          }
      }.filter(_.nonEmpty).map(_.get)

  private enum BraceItem {
    case Entry(key: PythonExpression, value: PythonExpression)
    case Value(value: PythonExpression)
    case Unpacked
  }

  private def braceItem[$: P]: P[BraceItem] =
    P(P("**" ~~ SPACES.? ~~ bitwiseOr).map(_ => BraceItem.Unpacked) |
      P(expression ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression).?).map {
        case (key, Some(value)) => BraceItem.Entry(key, value)
        case (value, None) => BraceItem.Value(value)
      } | listItem.map(BraceItem.Value(_)))

  private def literalOf[$: P](kind: PythonLiteralKind, rule: => P[Unit]): P[PythonExpression] =
    P(captured(rule.!)).map { (range, raw) =>
      val normalized = kind match {
        case PythonLiteralKind.HexInteger => BigInt(raw.replace("_", "").drop(2), 16).toString
        case PythonLiteralKind.BinaryInteger => BigInt(raw.replace("_", "").drop(2), 2).toString
        case PythonLiteralKind.OctalInteger => BigInt(raw.replace("_", "").drop(2), 8).toString
        case PythonLiteralKind.Integer => raw.replace("_", "")
        case PythonLiteralKind.Float => raw.replace("_", "").toDouble.toString
        case _ => raw
      }
      PythonLiteral(range, kind, normalized)
    }

  private def decimalInteger[$: P]: P[Unit] = P(nonzero_digit ~~ (P("_").? ~~ digit).rep | P("0").rep(1, sep = P("_").?))

  private def binaryInteger[$: P]: P[Unit] = P("0" ~~ CharIn("bB") ~~ (P("_").? ~~ bindigit).rep(1))

  private def octalInteger[$: P]: P[Unit] = P("0" ~~ CharIn("oO") ~~ (P("_").? ~~ octdigit).rep(1))

  private def hexInteger[$: P]: P[Unit] = P("0" ~~ CharIn("xX") ~~ (P("_").? ~~ hexdigit).rep(1))

  private def integer[$: P]: P[PythonExpression] = P(literalOf(PythonLiteralKind.HexInteger, hexInteger) |
    literalOf(PythonLiteralKind.OctalInteger, octalInteger) | literalOf(PythonLiteralKind.BinaryInteger, binaryInteger) |
    literalOf(PythonLiteralKind.Integer, decimalInteger))

  private def pointFloat[$: P]: P[Unit] = P(digitpart.? ~~ fraction | digitpart ~~ ".")

  private def exponentFloat[$: P]: P[Unit] = P((pointFloat | digitpart) ~~ exponent)

  private def number[$: P]: P[PythonExpression] = P(literalOf(PythonLiteralKind.Float, exponentFloat | pointFloat) | integer)

  private def literal[$: P]: P[PythonExpression] = P(complexNumber | number |
    literalOf(PythonLiteralKind.Boolean, P(("True" | "False") ~~ !ID_CONTINUE)) | literalOf(PythonLiteralKind.NoneValue, NONE) | strings)

  private def complexNumber[$: P]: P[PythonExpression] =
    P(captured(number ~~ CharIn("jJ") ~~ !ID_CONTINUE)).map((range, _) => PythonUnsupportedExpression(range, "Complex numbers are not supported."))

  /** A string; prefixes (`f"…"`, `r"…"`, `b"…"`) and adjacent strings joined without `+` have no shared form. */
  private def strings[$: P]: P[PythonExpression] =
    P(captured(stringPiece ~~ (SPACES.? ~~ stringPiece).rep)).map {
      case (range, (None, raw, rest)) if rest.forall(_._1.isEmpty) =>
        PythonLiteral(range, PythonLiteralKind.Text, it.evadid.vm.types.StringLiteral.quote(
          (raw +: rest.map(_._2)).map(it.evadid.vm.types.StringLiteral.content).mkString))
      case (range, (Some(_), _, Seq())) => PythonUnsupportedExpression(range, "String prefixes such as f, r and b are not supported.")
      case (range, _) => PythonUnsupportedExpression(range, "Adjacent strings without + between them are not supported.")
    }

  private def stringPiece[$: P]: P[(Option[String], String)] = P(CharIn("rRbBuUfF").rep(min = 1, max = 2).!.? ~~ STRING)

  // ==========================================
  // 11. TYPE HINTS
  // ==========================================

  private def collectionType[$: P]: P[PythonTypeHint] =
    P("list" ~~ LSQB ~~ SPACES.? ~~ typeHint ~~ SPACES.? ~~ RSQB).map(ListOf(_))
      | P("ClassVar" ~~ LSQB ~~ SPACES.? ~~ typeHint ~~ SPACES.? ~~ RSQB).map(ClassVar(_))
      | P("array" ~~ LSQB ~~ SPACES.? ~~ typeHint ~~ SPACES.? ~~ RSQB).map(ArrayOf(_))
      | P("set" ~~ LSQB ~~ SPACES.? ~~ typeHint ~~ SPACES.? ~~ RSQB).map(SetOf(_))
      | P("dict" ~~ LSQB ~~ SPACES.? ~~ typeHint ~~ SPACES.? ~~ COMMA ~~ SPACES.? ~~ typeHint ~~ SPACES.? ~~ RSQB).map(DictOf(_, _))

  private def atomicType[$: P]: P[PythonTypeHint] =
    P(collectionType
      | P(NONE).map(_ => Builtin.NoneType)
      | P("bool" ~~ !ID_CONTINUE).map(_ => Builtin.Boolean)
      | P("Any" ~~ !ID_CONTINUE).map(_ => Builtin.AnyValue)
      | P("str" ~~ !ID_CONTINUE).map(_ => Builtin.Text)
      | P("int" ~~ !ID_CONTINUE).map(_ => Builtin.Integer)
      | P("float" ~~ !ID_CONTINUE).map(_ => Builtin.Float)
      | NAME.map(Named(_)))

  /** A hint, or a quoted one: a forward reference (`-> "Shape"`) means the type it names. */
  private def typeHint[$: P]: P[PythonTypeHint] =
    P(("\"" ~~ SPACES.? ~~ unquotedHint ~~ SPACES.? ~~ "\"") | ("'" ~~ SPACES.? ~~ unquotedHint ~~ SPACES.? ~~ "'") | unquotedHint)

  private def unquotedHint[$: P]: P[PythonTypeHint] =
    P((atomicType ~~ SPACES.? ~~ VBAR ~~ SPACES.? ~~ typeHint).map(Union(_, _)) | atomicType)
}
