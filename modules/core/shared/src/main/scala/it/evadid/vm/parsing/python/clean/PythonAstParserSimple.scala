package it.evadid.vm.parsing.python.clean

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.vm.code.errors.{ProgrammingConversionException, ProgrammingConversionLocation}
import it.evadid.vm.parsing.generic.CodeLexer.*
import it.evadid.vm.parsing.python.clean.model.PyAST.*
import it.evadid.vm.parsing.python.clean.model.PythonType.*
import it.evadid.vm.parsing.python.clean.model.*

/** The Python grammar; only step 2 of [[it.evadid.vm.parsing.source.SourceParsing]] parses with it. */
object PythonAstParserSimple {
  def normalizeLineEndingsAndDetab(source: String): String =
    source.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")

  private[parsing] def parse(source: String): Either[Throwable, PythonSourceMap] = {
    val input = PythonSourceText(source)
    val grammar = PythonGrammar(source, input)
    fastparse.parse(input.text, context => grammar.py_program(using context)) match {
      case Parsed.Success(program, _) => Right(grammar.result(program))
      case failure: Parsed.Failure =>
        val lines = it.evadid.vm.parsing.source.SourceLines(source)
        val offset = input.originalOffset(failure.index)
        Left(ProgrammingConversionException.unparsable(s"Python Parsing Error: ${failure.trace().longAggregateMsg}",
          Some(lines.line(offset)), Some(lines.column(offset))))
    }
  }
}

private final class PythonGrammar(original: String, input: PythonSourceText) {
  import it.evadid.vm.parsing.python.clean.model.PyAST
  import it.evadid.vm.parsing.source.{SourceIdentity, SourceLines, SourceSpan}
  private val spans = scala.collection.mutable.Map.empty[SourceIdentity[PyAST], SourceSpan]
  private val lines = SourceLines(original)
  private def record[A <: PyAST](node: A, start: Int, end: Int): A = {
    val key = SourceIdentity[PyAST](node)
    if !spans.contains(key) then spans.update(key, lines.span(input.originalOffset(start), input.originalOffset(end)))
    node
  }
  private def located[A <: PyAST, ctx: P](rule: => P[A]): P[A] =
    P(Index ~~ rule ~~ Index).map((start, node, end) => record(node, start, end))

  def result(program: PyProgram): PythonSourceMap = {
    def nodes(node: PyAST): Seq[PyAST] = node +: node.getChildren().collect { case child: PyAST => child }.flatMap(nodes)
    val live = nodes(program).map(SourceIdentity(_)).toSet
    PythonSourceMap(original, program, spans.toMap.filter((key, _) => live(key)))
  }


  // ==========================================
  // 1. HELPER
  // ==========================================
  def programFrom(stmts: Seq[Seq[PyStatement]]): PyProgram = {
    val tups = stmts.zipWithIndex.flatMap((lineStmts: Seq[PyStatement], lineNr: Int) => lineStmts.map((lineNr, _)))
    PyProgram(tups.map((lineNr, stmt) => StatementWithLineNumber(stmt, lineNr)))
  }

  /** Exactly the block's indentation; deeper lines belong to nested blocks. */
  def checkIndent[ctx: P](state: IndentState): P[String] = P(" ".rep(exactly = state.currentLevel).! ~~ !" ")

  private def INLINE_WS[ctx: P]: P[Unit] = P(CharsWhileIn(" \t", 0))

  /** A block is indented like its first line that is neither blank nor only a comment. */
  def nextExecutionBlock[ctx: P](state: IndentState): P[PyExecutionBlock] = {
    val input = summon[P[Any]].input
    P(Index).flatMapX { start =>
      blockIndent(input.slice(start, input.length)) match {
        case Some(indent) if indent > state.currentLevel => executionBlock(indent)
        case _ => Fail
      }
    }
  }

  /** The block after a header's `:`: indented lines, or simple statements on the header's own line (`if x: y = 1`). */
  private def suite[ctx: P](state: IndentState): P[PyExecutionBlock] =
    P(SPACES.? ~~ NEWLINE ~~ nextExecutionBlock(state)) |
      P(INLINE_WS ~~ simple_stmt(state).rep(1, sep = P(SPACES ~~ SEMI ~~ SPACES)) ~~ (SPACES ~~ SEMI).? ~~ trailingComment ~~ NEWLINE)
        .map((statements, comment) => PyExecutionBlock(statements ++ comment))

  private def blockIndent(rest: String): Option[Int] =
    rest.split("\n", -1).iterator.map(line => line.takeWhile(_ == ' ').length -> line.trim)
      .find((_, content) => content.nonEmpty && !content.startsWith("#")).map(_._1)

  private def sourceBetween[ctx: P](start: Int, end: Int): String =
    summon[P[Any]].input.slice(start, end).replaceAll("\\s+$", "")

  // ==========================================
  // 2. PROGRAM
  // ==========================================

  def py_program[ctx: P]: P[PyProgram] = P(
    (NEWLINE.rep ~~ (indentedStatement(IndentState(0)) | unexpectedIndent).rep ~~ End).map(programFrom)
  )

  // ==========================================
  // 3. SEQUENCES OF STATEMENTS OR EXPRESSIONS
  // ==========================================

  def executionBlock[ctx: P](indentNeeded: Int): P[PyExecutionBlock] = {
    P(indentedStatement(IndentState(indentNeeded)) ~~ (indentedStatement(IndentState(indentNeeded)) | deeperLine(indentNeeded)).rep)
      .map((first, rest) => PyExecutionBlock((first +: rest).flatten))
  }

  def parameters[ctx: P]: P[Seq[PyAssignment]] = {
    P(parameter.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)))
  }

  private def parameter[ctx: P]: P[PyAssignment] =
    P(target() ~~ (SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression).?).map { (target, value) =>
      PySimpleAssignment(target, value)
    }

  def targetList[ctx: P]: P[Seq[PyTarget]] = P((target(List()).rep(sep = P(SPACES.? ~ COMMA ~ SPACES.?))) | LPAR ~ targetList ~ RPAR)

  def targets_or_star[ctx: P]: P[Either[Seq[PyTarget], Boolean]] = {
    P(STAR.map(_ => Right(true)) | targetList.map(Left(_)))
  }

  def argument_expressions[ctx: P]: P[Seq[PyExpression]] = P(argument.rep(sep = P(SPACES.? ~ COMMA ~ SPACES.?)))

  /** A positional argument or a keyword argument such as `file=sys.stderr` (not `a == b`). */
  private def argument[ctx: P]: P[PyExpression] =
    P((NAME ~~ SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ expression).map(PyKeywordArgument(_, _))
      | P(Index ~~ ("**" | "*") ~~ SPACES.? ~~ expression ~~ Index).map((start, _, end) =>
        PyUnsupportedExpression(sourceBetween(start, end), "Unpacking arguments with * or ** is not supported."))
      | P(Index ~~ expression ~~ comprehensionClauses.!.? ~~ Index).map {
        case (_, value, None, _) => value
        case (start, _, Some(_), end) => PyUnsupportedExpression(sourceBetween(start, end), comprehensionReason)
      })

  // ==========================================
  // 4. STATEMENTS TYPES
  // ==========================================

  def emptyLine[ctx: P]: P[PyStatement] = P(INLINE_WS ~~ NEWLINE).map(_ => PyEmptyStatement)

  /** A line indented where no block starts, which Python refuses (IndentationError). It keeps its indentation beyond
    * the block's, so it stays misplaced wherever a printer puts the block.
    */
  private def unexpectedIndent[ctx: P]: P[Seq[PyStatement]] = deeperLine(0)

  private def deeperLine[ctx: P](level: Int): P[Seq[PyStatement]] =
    P(" ".rep(exactly = level) ~~ Index ~~ CharsWhileIn(" \t", 1) ~~ !NEWLINE ~~ !"#" ~~ CharsWhile(_ != '\n', 0) ~~ Index ~~ NEWLINE).map((start, end) =>
      Seq(record(PyUnparsableStatement(sourceBetween(start, end)), start, end)))

  def indentedStatement[ctx: P](innerState: IndentState): P[Seq[PyStatement]] = {
    P(" ".rep(innerState.currentLevel) ~~ commentLine).map(Seq(_))
      | P(checkIndent(innerState) ~~ statement(innerState)).map { case (indent: String, stmt: Seq[PyStatement]) => stmt }
      | emptyLine.map(Seq(_))
  }

  def commentLine[ctx: P]: P[PyCommentStatement] =
    P(INLINE_WS ~~ "#" ~~ CharsWhile(_ != '\n', 0).! ~~ NEWLINE).map(text => PyCommentStatement(text.trim))

  private def trailingComment[ctx: P]: P[Option[PyCommentStatement]] =
    P(INLINE_WS ~~ ("#" ~~ CharsWhile(_ != '\n', 0).!).? ~~ INLINE_WS).map(_.map(text => PyCommentStatement(text.trim)))

  def statement[ctx: P](state: IndentState): P[Seq[PyStatement]] =
    P(Index ~~ statementValue(state) ~~ Index).map((start, statements, end) => statements.map(record(_, start, end)))

  private def statementValue[ctx: P](state: IndentState): P[Seq[PyStatement]] = P(
    commentLine.map(Seq(_))
      | (simple_stmt(state).rep(1, sep = P(SPACES ~~ SEMI ~~ SPACES)) ~~ (SPACES ~~ SEMI).? ~~ trailingComment ~~ NEWLINE)
        .map((stmts: Seq[PyStatement], comment: Option[PyCommentStatement]) => stmts ++ comment)
      | compound_stmt(state).map((stmt: PyStatement) => Seq(stmt))
      | emptyLine.map(stmt => Seq(stmt))
      | unsupportedStatement(state).map(Seq(_))
      | P(ANYLINE ~~ NEWLINE).map(str => List(PyUnparsableStatement(str)))
  )

  def compound_stmt[ctx: P](state: IndentState): P[PyStatement] = {
    ifStmt(state) | whileStmt(state) | forStmt(state) | tryStmt(state) | class_def(state) | function_def(state)
  }
  /*function_def(state, Seq.empty) |
    class_def(state, Seq.empty) |
    withStmt(state) |
    asyncWithStmt(state) |
    matchStmt(state) |
    type_alias.map(ExprStmt(_)) |
*/

  def simple_stmt[ctx: P](state: IndentState): P[PyStatement] = located(simpleStatement(state))

  private def simpleStatement[ctx: P](state: IndentState): P[PyStatement] = P(
    import_stmt | assignment | declaration | emptyLine
      | P(PASS).map(_ => PyPassStatement)
      | P(BREAK).map(_ => PyBreakStatement)
      | P(CONTINUE).map(_ => PyContinueStatement)
      | P(RETURN ~~ (SPACES ~~ tupleOrExpression).?).map { expr => PyReturnStatement(expr) }
      | P(RAISE ~~ (SPACES ~~ expression).? ~~ (SPACES ~~ FROM ~~ SPACES ~~ expression).?).map { case (e, f) => PyRaiseStatement(e, f) }
      | tupleOrExpression
    /*type_alias |  del_stmt |    assert_stmt |  break_stmt | continue_stmt | expression.map(ExprStmt(_))*/
  )

  def import_stmt[ctx: P]: P[PyStatement] = {
    P(FROM ~~ SPACES ~~ dottedName ~~ SPACES ~~ IMPORT ~~ SPACES.? ~~ STAR).map { case (name: String) => PyImportFromStatement(name, List(), true) }
      | P(FROM ~~ SPACES ~~ dottedName ~~ SPACES ~~ IMPORT ~~ SPACES ~~ targetList).map { case (name, list) => PyImportFromStatement(name, list.toList, false) }
      | P(IMPORT ~~ SPACES ~~ dottedName).map { case (moduleName) => PyPlainImportStatement(moduleName) }
  }

  /** A module path such as `turtle` or `os.path`. */
  private def dottedName[ctx: P]: P[String] = P(NAME ~~ (SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME).rep).!.map(_.replaceAll("\\s", ""))

  // ==========================================
  // 5. INDIVIDUAL STATEMENTS
  // ==========================================

  // IF / ELIF / ELSE
  def ifStmt[ctx: P](state: IndentState): P[PyIfStatement] = P(
    IF ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ P(elifBranches(state) | elseBranch(state)).?
  ).map { case (expr: PyExpression, body: PyExecutionBlock, orelse: Option[PyExecutionBlock]) => PyIfStatement(expr, body, orelse.getOrElse(passBlock)) }

  def elifBranches[ctx: P](state: IndentState): P[PyExecutionBlock] = P(
    checkIndent(state) ~~ ELIF ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ P(elifBranches(state) | elseBranch(state)).?)
    .map { case (indent: String, expr: PyExpression, body: PyExecutionBlock, orelse: Option[PyExecutionBlock]) => PyExecutionBlock(List(PyIfStatement(expr, body, orelse.getOrElse(passBlock)))) }

  def elseBranch[ctx: P](state: IndentState): P[PyExecutionBlock] = P(
    checkIndent(state) ~~ ELSE ~~ SPACES.? ~~ COLON ~~ suite(state))
    .map { case (indent: String, elseBlock: PyExecutionBlock) => elseBlock }

  // WHILE / FOR / ASYNC FOR
  def whileStmt[ctx: P](state: IndentState): P[PyWhileStatement] = P(
    WHILE ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ elseBranch(state).?
  ).map { case (expr: PyExpression, body: PyExecutionBlock, orelse: Option[PyExecutionBlock]) => PyWhileStatement(expr, body, orelse) }

  def forStmt[ctx: P](state: IndentState, isAsync: Boolean = false): P[PyForStatement] = P(
    (ASYNC ~~ SPACES.?).? ~~ FOR ~~ SPACES ~~ loopTargets ~~ SPACES ~~ IN ~~ SPACES ~~ expression ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ elseBranch(state).?
  ).map { case (async: Option[String], expr1: PyExpression, expr2: PyExpression, body: PyExecutionBlock, orelse: Option[PyExecutionBlock]) => PyForStatement(expr1, expr2, body, orelse, async.nonEmpty) }

  /** A loop variable; a full expression would read `x in range(3)` as a membership test. */
  private def loopTarget[ctx: P]: P[PyExpression] = P(("_" ~~ !ID_CONTINUE).!.map(PyTarget(_)) | targetAtom)

  /** One loop variable, or several (`for i, x in …`), which have no shared form. */
  private def loopTargets[ctx: P]: P[PyExpression] =
    P(Index ~~ loopTarget ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ loopTarget).rep ~~ (SPACES.? ~~ COMMA).!.? ~~ Index).map {
      case (_, single, Seq(), None, _) => single
      case (start, _, _, _, end) => PyUnsupportedExpression(sourceBetween(start, end), "Loops over several variables are not supported.")
    }

  // try / except

  def tryStmt[ctx: P](state: IndentState): P[PyTryStatement] = P(
    Index ~~ TRY ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ exceptHandler(state).rep ~~ NEWLINE.? ~~ elseBranch(state).? ~~ finallyBlock(state).? ~~ Index
  ).map { case (start, body: PyExecutionBlock, handlers: Seq[PyExceptClause], orelse: Option[PyExecutionBlock], finalBody: Option[PyExceptClauseFinally], end) =>
    PyTryStatement(body, (handlers ++ finalBody).toList, orelse, sourceBetween(start, end)) }

  def finallyBlock[ctx: P](state: IndentState): P[PyExceptClauseFinally] = P(
    checkIndent(state) ~~ FINALLY ~~ SPACES ~~ COLON ~~ suite(state)
  ).map { case (indent: String, block: PyExecutionBlock) => PyExceptClauseFinally(block) }

  def exceptHandler[ctx: P](state: IndentState): P[PyExceptClause] =
    P(checkIndent(state) ~~ EXCEPT ~~ SPACES ~~ STAR ~~ SPACES ~~ expression ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ SPACES.? ~~ COLON ~~ suite(state))
      .map { case (indent: String, expr: PyExpression, name: Option[String], body: PyExecutionBlock) => PyExceptClauseStar(expr, name, body) }
      |
      P(checkIndent(state) ~~ EXCEPT ~~ SPACES ~~ expression.? ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).? ~~ SPACES.? ~~ COLON ~~ suite(state))
        .map { case (indent, expression: Option[PyExpression], name: Option[String], body: PyExecutionBlock) => PyExceptClauseBasic(expression, name, body)
        }

  // Assignments

  def assignment[ctx: P]: P[PyAssignment] = simpleAssignment | augAssignment

  def augAssignment[ctx: P]: P[PyAssignment] = P(
    target() ~~ SPACES.? ~~ AUGASSIGN ~~ SPACES.? ~~ expression
  ).map { case (target: PyTarget, operator: String, expr: PyExpression) => PyAugAssignment(target, operator, expr) }

  /** An annotated name without a value, e.g. `x: float`. */
  def declaration[ctx: P]: P[PyAssignment] = P(
    identifier() ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ expression_type ~~ !(SPACES.? ~~ ASSIGN)
  ).map { case (target: PyTarget, typeHint: PythonType[?]) => PySimpleAssignment(target.copy(typeHint = Some(typeHint)), None) }

  def simpleAssignment[ctx: P]: P[PyAssignment] = P(
    target() ~~ SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ tupleOrExpression
  ).map { case (target: PyTarget, expr: PyExpression) => PySimpleAssignment(target, Some(expr)) }

  // Definitions

  private def decorator[ctx: P](state: IndentState): P[String] =
    P("@" ~~ NAME ~~ INLINE_WS ~~ NEWLINE ~~ checkIndent(state)).map(_._1)

  def function_def[ctx: P](state: IndentState): P[PyFunctionDef] = P(
    Index ~~ decorator(state).rep ~~ (ASYNC ~~ SPACES).? ~~ DEF ~~ SPACES ~~ NAME ~~ SPACES.? ~~ LPAR ~~ SPACES.? ~~ parameters ~~ SPACES.? ~~ (COMMA ~~ SPACES.?).? ~~ RPAR ~~ (SPACES.? ~~ RARROW ~~ SPACES.? ~~ expression_type).? ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ Index
  ).map { case (start, decorators, async: Option[String], name: String, paramSeq: Seq[PyAssignment], returnType: Option[PythonType[?]], body, end) =>
    PyFunctionDef(name, paramSeq.toList, body, async.nonEmpty, returnType, decorators.toList, sourceBetween(start, end)) }

  def class_def[ctx: P](state: IndentState): P[PyClassDef] = P(
    Index ~~ (ASYNC ~~ SPACES).? ~~ CLASS ~~ SPACES ~~ NAME ~~ (SPACES.? ~~ LPAR ~~ SPACES.? ~~ parameters ~~ SPACES.? ~~ RPAR).? ~~ SPACES.? ~~ COLON ~~ suite(state) ~~ Index
  ).map { case (start, async: Option[String], name: String, params: Option[Seq[PyAssignment]], body: PyExecutionBlock, end) =>
    PyClassDef(name, params.map(_.toList).getOrElse(List()), body, async.nonEmpty, sourceBetween(start, end)) }


  // ==========================================
  // 6. VALID SYNTAX WITHOUT A SHARED FORM
  // ==========================================

  /** Valid Python that the shared tree cannot represent, kept as source text with the reason. These rules run after
    * every supported form and before the unparsable fallback, so broken lines stay unparsable; a rule that finds no
    * unsupported part fails, which leaves the line to the supported grammar's errors.
    */
  private def unsupportedStatement[ctx: P](state: IndentState): P[PyStatement] =
    P(withStatement(state) | matchStatement(state) | unsupportedDefinition(state) | unsupportedClass(state) | unsupportedLine)

  private def unsupported[ctx: P](rule: => P[String]): P[PyStatement] =
    P(Index ~~ rule ~~ Index).map((start, reason, end) => PyUnsupportedStatement(sourceBetween(start, end), reason))

  /** The lines of a block indented deeper than `state`, kept as text. */
  private def rawBlock[ctx: P](state: IndentState): P[Unit] = {
    def deeper = P(" ".rep(state.currentLevel + 1) ~~ CharsWhile(_ != '\n') ~~ NEWLINE)
    P(emptyLine.rep ~~ deeper ~~ (emptyLine | deeper).rep).map(_ => ())
  }

  /** The block after a header's `:`, kept as text, or simple statements on the header's line. */
  private def rawSuite[ctx: P](state: IndentState): P[Unit] =
    P(SPACES.? ~~ NEWLINE ~~ rawBlock(state)) |
      P(INLINE_WS ~~ simple_stmt(state).rep(1, sep = P(SPACES ~~ SEMI ~~ SPACES)) ~~ (SPACES ~~ SEMI).? ~~ trailingComment ~~ NEWLINE).map(_ => ())

  private def withItem[ctx: P]: P[Unit] = P(expression ~~ (SPACES ~~ AS ~~ SPACES ~~ primary).?).map(_ => ())

  private def withItems[ctx: P]: P[Unit] = P(withItem.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  private def withStatement[ctx: P](state: IndentState): P[PyStatement] = unsupported(P((ASYNC ~~ SPACES).? ~~ WITH ~~ SPACES.? ~~
    (P(LPAR ~~ SPACES.? ~~ withItems ~~ SPACES.? ~~ RPAR) | withItems) ~~ SPACES.? ~~ COLON ~~ rawSuite(state))
    .map(_ => "with statements are not supported."))

  private def matchStatement[ctx: P](state: IndentState): P[PyStatement] = unsupported(P(NAME_OR_MATCH ~~ SPACES.? ~~ tupleOrExpression ~~
    SPACES.? ~~ COLON ~~ SPACES.? ~~ NEWLINE ~~ rawBlock(state)).map(_ => "match statements are not supported."))

  /** Decorators as written, e.g. `lru_cache(None)`. */
  private def decorators[ctx: P](state: IndentState): P[Seq[String]] =
    P("@" ~~ SPACES.? ~~ expression.! ~~ trailingComment ~~ NEWLINE ~~ checkIndent(state)).map((decorator, _, _) => decorator).rep

  private def annotationHint[ctx: P]: P[Unit] = P(SPACES.? ~~ COLON ~~ SPACES.? ~~ expression).map(_ => ())

  /** A parameter's kind: `/`, `*`, `**`, `annotated` or `plain`. */
  private def fullParameter[ctx: P]: P[String] = P(
    P("/").map(_ => "/") |
      P("**" ~~ SPACES.? ~~ NAME ~~ annotationHint.?).map(_ => "**") |
      P("*" ~~ (SPACES.? ~~ NAME ~~ annotationHint.?).?).map(_ => "*") |
      P(NAME ~~ annotationHint.!.? ~~ (SPACES.? ~~ "=" ~~ !"=" ~~ SPACES.? ~~ expression).?).map((_, hint, _) => if hint.nonEmpty then "annotated" else "plain"))

  /** A function with decorators that take arguments, `*args`, `**kwargs`, `/`, or type hints the supported grammar does
    * not read.
    */
  private def unsupportedDefinition[ctx: P](state: IndentState): P[PyStatement] = unsupported(P(decorators(state) ~~
    (ASYNC ~~ SPACES).? ~~ DEF ~~ SPACES ~~ NAME ~~ SPACES.? ~~ LPAR ~~ SPACES.? ~~ fullParameter.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~
    (SPACES.? ~~ COMMA).? ~~ SPACES.? ~~ RPAR ~~ (SPACES.? ~~ RARROW ~~ SPACES.? ~~ expression).!.? ~~ SPACES.? ~~ COLON ~~ rawSuite(state))
    .map { (decorators, _, _, kinds, returnHint) =>
      Option.when(decorators.exists(decorator => !decorator.forall(char => char.isLetterOrDigit || char == '_')))(
        "Decorators with arguments or dotted names are not supported.")
        .orElse(Option.when(kinds.exists(Set("/", "*", "**")))("Parameters with *, ** or / are not supported."))
        .orElse(Option.when(kinds.contains("annotated") || returnHint.nonEmpty)("These type hints are not supported."))
    }.filter(_.nonEmpty).map(_.get))

  private def unsupportedClass[ctx: P](state: IndentState): P[PyStatement] = unsupported(P(decorators(state) ~~ CLASS ~~ SPACES ~~ NAME ~~
    (SPACES.? ~~ LPAR ~~ SPACES.? ~~ argument_expressions ~~ (SPACES.? ~~ COMMA).? ~~ SPACES.? ~~ RPAR).!.? ~~ SPACES.? ~~ COLON ~~
    rawSuite(state)).map { (decorators, _, bases) =>
      Option.when(decorators.nonEmpty)("Class decorators are not supported.").orElse(bases.map(_ => "Inheritance is not supported."))
    }.filter(_.nonEmpty).map(_.get))

  /** A simple statement without a shared form, alone on its line. */
  private def unsupportedLine[ctx: P]: P[PyStatement] =
    P(unsupported(unsupportedSimpleStatement) ~~ (SPACES.? ~~ SEMI).? ~~ trailingComment ~~ NEWLINE).map((statement, _) => statement)

  private def yieldExpression[ctx: P]: P[Unit] =
    P(YIELD ~~ (SPACES ~~ (P(FROM ~~ SPACES ~~ expression).map(_ => ()) | tupleOrExpression.map(_ => ()))).?)

  /** An assignment value; `true` for `yield`. */
  private def assignedValue[ctx: P]: P[Boolean] = P(yieldExpression.map(_ => true) | tupleOrExpression.map(_ => false))

  private val sliceReason = "Slices are not supported."

  /** A target a value can be assigned to; `*rest` unpacks. */
  private def assignTarget[ctx: P]: P[Boolean] = P(P("*" ~~ SPACES.? ~~ primary).map(_ => true) | primary.filter {
    case _: PyTarget | _: PyAttributeAccess | _: PySubscript | _: PyListDisplay => true
    case PyUnsupportedExpression(_, reason) => reason == sliceReason
    case PythonLiteral(_, _: PYTHON_LIST[?]) => true
    case _ => false
  }.map(_ => false))

  /** Targets with their count and whether one unpacks. */
  private def assignTargets[ctx: P]: P[(Int, Boolean)] =
    P(assignTarget.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).!.?)
      .map((targets, comma) => (targets.size + comma.size, targets.contains(true)))

  private def importAlias[ctx: P]: P[Unit] = P(dottedName ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).?).map(_ => ())

  private def importNames[ctx: P]: P[Unit] =
    P(P(NAME ~~ (SPACES ~~ AS ~~ SPACES ~~ NAME).?).rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?).map(_ => ())

  private def typeParameters[ctx: P]: P[Unit] = P(LSQB ~~ SPACES.? ~~ P("*".rep(max = 2) ~~ NAME ~~ annotationHint.?)
    .rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ SPACES.? ~~ RSQB).map(_ => ())

  private def unsupportedSimpleStatement[ctx: P]: P[String] = P(
    P(DEL ~~ SPACES ~~ tupleOrExpression).map(_ => "del statements are not supported.") |
      P(ASSERT ~~ SPACES ~~ expression ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ expression).?).map(_ => "assert statements are not supported.") |
      P(NONLOCAL ~~ SPACES ~~ NAME.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map(_ => "nonlocal is not supported.") |
      yieldExpression.map(_ => "yield is not supported.") |
      P(NAME_OR_TYPE ~~ SPACES ~~ NAME ~~ (SPACES.? ~~ typeParameters).? ~~ SPACES.? ~~ ASSIGN ~~ SPACES.? ~~ expression)
        .map(_ => "Type aliases are not supported.") |
      P(IMPORT ~~ SPACES ~~ importAlias.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?))).map(_ => "This form of import is not supported.") |
      P(FROM ~~ SPACES.? ~~ (P(".".rep(1) ~~ SPACES.? ~~ dottedName.?).map(_ => ()) | dottedName.map(_ => ())) ~~ SPACES ~~ IMPORT ~~ SPACES.? ~~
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

  def expression[ctx: P]: P[PyExpression] = located(P(lambdaExpression | named_expression | conditionalExpression))

  /** `a if c else b`, which has no shared form. */
  private def conditionalExpression[ctx: P]: P[PyExpression] =
    P(Index ~~ disjunction ~~ (SPACES.? ~~ IF ~~ SPACES ~~ disjunction ~~ SPACES ~~ ELSE ~~ SPACES ~~ expression).!.? ~~ Index).map {
      case (_, value, None, _) => value
      case (start, _, Some(_), end) => PyUnsupportedExpression(sourceBetween(start, end), "Conditional expressions (a if c else b) are not supported.")
    }

  /** An expression, or a tuple without parentheses such as `a, b` in `return a, b`. */
  def tupleOrExpression[ctx: P]: P[PyExpression] =
    P(listItem ~~ (SPACES.? ~~ COMMA ~~ SPACES.? ~~ listItems).?).map {
      case (single, None) => single
      case (head, Some(rest)) => tuple((head +: rest).toList)
    }

  private def tuple(values: List[PyExpression]): PyExpression =
    PythonLiteral(collectionLiteralValue("(", values, ")"), PYTHON_LIST(commonExpressionType(values)))

  /** An item of a display or tuple; `*rest` unpacks, which has no shared form. */
  private def listItem[ctx: P]: P[PyExpression] =
    P(P(Index ~~ "*" ~~ !"*" ~~ SPACES.? ~~ bitwise_or ~~ Index).map((start, _, end) =>
      PyUnsupportedExpression(sourceBetween(start, end), "Unpacking with * is not supported.")) | expression)

  /** Items after a first one, with an optional trailing comma. */
  private def listItems[ctx: P]: P[Seq[PyExpression]] =
    P(listItem.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?)

  /** The `for … in … if …` clauses of a comprehension. */
  private def comprehensionClauses[ctx: P]: P[Unit] =
    P((SPACES.? ~~ (ASYNC ~~ SPACES).? ~~ FOR ~~ SPACES ~~ primary.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).? ~~
      SPACES ~~ IN ~~ SPACES ~~ disjunction ~~ (SPACES.? ~~ IF ~~ SPACES ~~ disjunction).rep).rep(1)).map(_ => ())

  private val comprehensionReason = "Comprehensions and generator expressions are not supported."

  /** Lambdas are kept as source text; the shared tree has no anonymous functions. */
  def lambdaExpression[ctx: P]: P[PyExpression] =
    P(("lambda" ~~ !ID_CONTINUE ~~ CharsWhile(_ != ':', 0) ~~ ":" ~~ SPACES.? ~~ disjunction).!).map(PyRawExpression(_))

  def named_expression[ctx: P]: P[PyExpression] = P(target() ~~ SPACES.? ~~ COLONEQUAL ~~ SPACES.? ~~ expression)
    .map { case (name: PyTarget, expr: PyExpression) => NamedExpression(name.name, expr) }

  // ==========================================
  // 8. INDIVIDUAL EXPRESSIONS
  // ==========================================

  private def binaryLeft[ctx: P](next: => P[PyExpression], op: => P[String]): P[PyExpression] =
    P(next ~ (SPACES.? ~ op ~ SPACES.? ~ next).rep).map { case (first, rest) =>
      rest.foldLeft(first) { case (left, (operator, right)) => PyOperationBinary(left, operator, right) }
    }

  def disjunction[ctx: P]: P[PyExpression] = binaryLeft(conjunction, OR.!)

  def conjunction[ctx: P]: P[PyExpression] = binaryLeft(inversion, AND.!)

  def inversion[ctx: P]: P[PyExpression] = comparison |
    P(NOT ~ SPACES.? ~ inversion).map(PyOperationUnary("not", _))

  /** Python chains comparisons: `a < b < c` means `a < b and b < c`. */
  def comparison[ctx: P]: P[PyExpression] =
    P(bitwise_or ~ (SPACES.? ~ COMPAREOP ~ SPACES.? ~ bitwise_or).rep).map { case (first, rest) =>
      val operands = first +: rest.map(_._2)
      rest.zipWithIndex.map { case ((operator, right), index) => PyOperationBinary(operands(index), operator, right) }
        .reduceLeftOption[PyExpression]((left, right) => PyOperationBinary(left, "and", right)).getOrElse(first)
    }

  def bitwise_or[ctx: P]: P[PyExpression] = binaryLeft(bitwise_xor, VBAR.!)

  def bitwise_xor[ctx: P]: P[PyExpression] = binaryLeft(bitwise_and, CIRCUMFLEX.!)

  def bitwise_and[ctx: P]: P[PyExpression] = binaryLeft(shift_expr, AMPER.!)

  def shift_expr[ctx: P]: P[PyExpression] = binaryLeft(sum, SHIFTOP)

  def sum[ctx: P]: P[PyExpression] = binaryLeft(term, PLUS.! | MINUS.!)

  def term[ctx: P]: P[PyExpression] = binaryLeft(factor, MULTLIKEOP)

  def factor[ctx: P]: P[PyExpression] =
    P(UNARYPREFIX ~ SPACES.? ~ factor).map(PyOperationUnary(_, _)) | power

  def power[ctx: P]: P[PyExpression] =
    P((awaitExpression | primary) ~ (SPACES.? ~ DOUBLESTAR.! ~ SPACES.? ~ factor).?).map {
      case (base, Some((operator, exponent))) => PyOperationBinary(base, operator, exponent)
      case (base, None) => base
    }

  private def awaitExpression[ctx: P]: P[PyExpression] =
    P(Index ~~ AWAIT ~~ SPACES ~~ primary ~~ Index).map((start, _, end) => PyUnsupportedExpression(sourceBetween(start, end), "await is not supported."))

  def parenthesizedExpression[ctx: P]: P[PyExpression] =
    P(LPAR ~~ SPACES.? ~~ expression ~~ SPACES.? ~~ RPAR)

  /** `(a)`, a tuple `(a, b)` or `()`, or a generator expression `(x for x in xs)`, which has no shared form. */
  private def parenthesizedOrTuple[ctx: P]: P[PyExpression] =
    P(Index ~~ LPAR ~~ SPACES.? ~~ yieldExpression ~~ SPACES.? ~~ RPAR ~~ Index).map((start, end) =>
      PyUnsupportedExpression(sourceBetween(start, end), "yield is not supported.")) |
    P(Index ~~ LPAR ~~ SPACES.? ~~ (listItem ~~ SPACES.? ~~ (comprehensionClauses.map(_ => None) |
      (COMMA ~~ SPACES.? ~~ listItems).?.map(Some(_)))).? ~~ SPACES.? ~~ RPAR ~~ Index).map {
        case (_, None, _) => tuple(Nil)
        case (start, Some((_, None)), end) => PyUnsupportedExpression(sourceBetween(start, end), comprehensionReason)
        case (_, Some((head, Some(None))), _) => head
        case (_, Some((head, Some(Some(rest)))), _) => tuple((head +: rest).toList)
      }

  // ==========================================
  // 8. ATOMAR SEQUENCES
  // ==========================================

  def primary[ctx: P]: P[PyExpression] = P(Index ~~ atom ~~ Index ~~ (trailer ~~ Index).rep).map {
    case (start, base, baseEnd, trailers) =>
      trailers.foldLeft(record(base, start, baseEnd)) { case (receiver, (make, finish)) => record(make(receiver), start, finish) }
  }

  def atom[ctx: P]: P[PyExpression] = P(listLiteral | braceDisplay | parenthesizedOrTuple | ellipsis | literal | targetAtom)

  private def ellipsis[ctx: P]: P[PyExpression] = P(ELLIPSIS).map(_ => PyUnsupportedExpression("...", "The ellipsis ... is not supported."))

  private def trailer[ctx: P]: P[PyExpression => PyExpression] = P(attributeTrailer | callTrailer | subscriptTrailer)

  private def attributeTrailer[ctx: P]: P[PyExpression => PyExpression] =
    P(SPACES.? ~~ DOT ~~ SPACES.? ~~ NAME).map(name => receiver => PyAttributeAccess(receiver, name))

  private def callTrailer[ctx: P]: P[PyExpression => PyExpression] =
    P(SPACES.? ~~ LPAR ~~ SPACES.? ~~ argument_expressions.? ~~ SPACES.? ~~ RPAR).map { args => receiver =>
      receiver match {
        case target: PyTarget => PyFunctionCall(target, args.getOrElse(List()).toList)
        case callee => PyCallExpression(callee, args.getOrElse(List()).toList)
      }
    }

  /** `xs[i]`, or a slice `xs[a:b:c]`, which has no shared form. */
  private def subscriptTrailer[ctx: P]: P[PyExpression => PyExpression] =
    P(SPACES.? ~~ Index ~~ LSQB ~~ SPACES.? ~~ subscriptItem.rep(1, sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).? ~~
      SPACES.? ~~ RSQB ~~ Index).map {
        case (start, items, end) if items.exists(_.isEmpty) =>
          val text = sourceBetween(start, end)
          (_: PyExpression) => PyUnsupportedExpression(text, sliceReason)
        case (_, items, _) => receiver => PySubscript(receiver, items.flatten.toList)
      }

  /** An index, or `None` for a slice. */
  private def subscriptItem[ctx: P]: P[Option[PyExpression]] =
    P(expression.? ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression.? ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression.?).?).!.?)
      .filter((index, slice) => index.nonEmpty || slice.nonEmpty).map((index, slice) => if slice.nonEmpty then None else index)

  private def targetAtom[ctx: P]: P[PyTarget] = NAME.map(PyTarget(_))

  def target[ctx: P](knownContext: List[String] = List()): P[PyTarget] = {
    located(identifierWithTypeHint)
  }

  def identifierWithTypeHint[ctx: P]: P[PyTarget] = {
    P(identifierWithSlice ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ expression_type).map { case (target, typeExpr) => target.copy(typeHint = Some(typeExpr)) }
      | identifierWithSlice
  }

  def identifierWithSlice[ctx: P]: P[PyTarget] = {
    P(identifier() ~~ SPACES.? ~~ LSQB ~~ SPACES.? ~~ expression ~~ SPACES.? ~~ RSQB).map { case (target, sliceExpr) => PyTarget(target.identifier, target.locationString, Some(sliceExpr), target.typeHint) }
      | identifier()
  }

  def identifier[ctx: P](knownContext: List[String] = List()): P[PyTarget] = {
    P(NAME ~~ SPACES.? ~~ DOT ~~ SPACES.? ~~ identifier(knownContext)).map { case (name: String, target: PyTarget) => PyTarget(target.identifier, List(name) ++ target.locationString, target.sliceExpr, target.typeHint) }
      | NAME.map(PyTarget(_))
  }


  // ==========================================
  // 9. Value Literals
  // ==========================================


  private def expressionLiteralValue(expr: PyExpression): String = expr match {
    case literal: PythonLiteral[?] => literal.literalValue
    case PyListDisplay(items) => collectionLiteralValue("[", items, "]")
    case target: PyTarget => target.name
    case other => other.toString
  }

  private def collectionLiteralValue(open: String, expressions: List[PyExpression], close: String): String =
    expressions.map(expressionLiteralValue).mkString(open, ", ", close)

  private def dictLiteralValue(entries: List[(PyExpression, PyExpression)]): String =
    entries.map { case (key, value) => s"${expressionLiteralValue(key)}: ${expressionLiteralValue(value)}" }.mkString("{", ", ", "}")

  /** `[a, b]`, or a list comprehension, which has no shared form. */
  def listLiteral[ctx: P]: P[PyExpression] =
    P(Index ~~ LSQB ~~ SPACES.? ~~ (listItem ~~ (comprehensionClauses.map(_ => None) |
      (SPACES.? ~~ COMMA ~~ SPACES.? ~~ listItems).?.map(rest => Some(rest.getOrElse(Nil))))).? ~~ SPACES.? ~~ RSQB ~~ Index).map {
        case (_, None, _) => PyListDisplay(Nil)
        case (start, Some((_, None)), end) => PyUnsupportedExpression(sourceBetween(start, end), comprehensionReason)
        case (_, Some((head, Some(rest))), _) => PyListDisplay((head +: rest).toList)
      }

  private def dictEntry[ctx: P]: P[(PyExpression, PyExpression)] =
    P(expression ~~ SPACES.? ~~ COLON ~~ SPACES.? ~~ expression)

  /** A dict `{k: v}` or set `{a}`, or a comprehension or `**` unpacking, which have no shared form. Mixing entries and
    * items is no Python.
    */
  def braceDisplay[ctx: P]: P[PyExpression] =
    P(Index ~~ LBRACE ~~ SPACES.? ~~ (braceItem ~~ (comprehensionClauses.map(_ => None) |
      (SPACES.? ~~ COMMA ~~ SPACES.? ~~ braceItem.rep(sep = P(SPACES.? ~~ COMMA ~~ SPACES.?)) ~~ (SPACES.? ~~ COMMA).?).?
        .map(rest => Some(rest.getOrElse(Nil))))).? ~~ SPACES.? ~~ RBRACE ~~ Index)
      .map {
        case (_, None, _) => Some(PythonLiteral(dictLiteralValue(Nil), PYTHON_DICT(commonExpressionType(Nil), commonExpressionType(Nil))))
        case (start, Some((_, None)), end) => Some(PyUnsupportedExpression(sourceBetween(start, end), comprehensionReason))
        case (start, Some((head, Some(rest))), end) =>
          val items = head +: rest
          if items.contains(BraceItem.Unpacked) then Some(PyUnsupportedExpression(sourceBetween(start, end), "Unpacking with ** is not supported."))
          else {
            val entries = items.collect { case BraceItem.Entry(key, value) => (key, value) }.toList
            val values = items.collect { case BraceItem.Value(value) => value }.toList
            if entries.nonEmpty && values.nonEmpty then None
            else if entries.nonEmpty then
              Some(PythonLiteral(dictLiteralValue(entries), PYTHON_DICT(commonExpressionType(entries.map(_._1)), commonExpressionType(entries.map(_._2)))))
            else Some(PythonLiteral(collectionLiteralValue("{", values, "}"), PYTHON_SET(commonExpressionType(values))))
          }
      }.filter(_.nonEmpty).map(_.get)

  private enum BraceItem {
    case Entry(key: PyExpression, value: PyExpression)
    case Value(value: PyExpression)
    case Unpacked
  }

  private def braceItem[ctx: P]: P[BraceItem] =
    P(P("**" ~~ SPACES.? ~~ bitwise_or).map(_ => BraceItem.Unpacked) |
      P(expression ~~ (SPACES.? ~~ COLON ~~ SPACES.? ~~ expression).?).map {
        case (key, Some(value)) => BraceItem.Entry(key, value)
        case (value, None) => BraceItem.Value(value)
      } | listItem.map(BraceItem.Value(_)))

  private def expressionType(expr: PyExpression): Option[PythonType[?]] = expr match {
    case literal: PythonLiteral[?] => Some(literal.literalType)
    case PyListDisplay(items) => Some(listType(items))
    case target: PyTarget => target.typeHint
    case _ => None
  }

  /** The type of a list display with these items, e.g. `list[int]`. */
  private def listType(items: List[PyExpression]): PythonType[?] = PYTHON_LIST(commonExpressionType(items))

  private def commonExpressionType(expressions: List[PyExpression]): PythonType[Any] = {
    val expressionTypes = expressions.flatMap(expressionType)
    expressionTypes.headOption
      .filter(first => expressionTypes.size == expressions.size && expressionTypes.forall(_.typenameInCode == first.typenameInCode))
      .getOrElse(PYTHON_ANY)
      .asInstanceOf[PythonType[Any]]
  }

  def decinteger[ctx: P]: P[PythonLiteral[BigInt]] = P((nonzero_digit ~~ (P("_").? ~~ digit).rep | P("0").rep(1, sep = P("_").?)).!).map(raw => PythonLiteral(raw, PYTHON_INTEGER))

  def bininteger[ctx: P]: P[PythonLiteral[BigInt]] = P("0" ~~ CharIn("bB") ~~ (P("_").? ~~ bindigit).rep(1)).!.map(raw => PythonLiteral(raw, PYTHON_INTEGER_BIN))

  def octinteger[ctx: P]: P[PythonLiteral[BigInt]] = P("0" ~~ CharIn("oO") ~~ (P("_").? ~~ octdigit).rep(1)).!.map(raw => PythonLiteral(raw, PYTHON_INTEGER_OCT))

  def hexinteger[ctx: P]: P[PythonLiteral[BigInt]] = P("0" ~~ CharIn("xX") ~~ (P("_").? ~~ hexdigit).rep(1)).!.map(raw => PythonLiteral(raw, PYTHON_INTEGER_HEX))

  def INTEGER[ctx: P]: P[PythonLiteral[BigInt]] = P(hexinteger | octinteger | bininteger | decinteger)

  def pointfloat[ctx: P]: P[String] = P(digitpart.? ~~ fraction | digitpart ~~ ".").!

  def expfloat[ctx: P]: P[String] = P((pointfloat | digitpart) ~~ exponent).!

  def FLOAT_NUMBER[ctx: P]: P[PythonLiteral[Double]] = P(expfloat | pointfloat).!.map(raw => PythonLiteral(raw, PYTHON_FLOAT))

  def NUMBER[ctx: P]: P[PythonLiteral[?]] = P(FLOAT_NUMBER | INTEGER)

  def FALSE[ctx: P]: P[PythonLiteral[Boolean]] = P("False" ~~ !ID_CONTINUE).!.map(raw => PythonLiteral(raw, PYTHON_BOOL))

  def TRUE[ctx: P]: P[PythonLiteral[Boolean]] = P("True" ~~ !ID_CONTINUE).!.map(raw => PythonLiteral(raw, PYTHON_BOOL))

  def NONE_LITERAL[ctx: P]: P[PythonLiteral[?]] = P(NONE.!).map(raw => PythonLiteral(raw, PYTHON_NONE))

  def literal[ctx: P]: P[PyExpression] = P(complexNumber | NUMBER | TRUE | FALSE | NONE_LITERAL | strings)

  private def complexNumber[ctx: P]: P[PyExpression] =
    P((NUMBER ~~ CharIn("jJ") ~~ !ID_CONTINUE).!).map(raw => PyUnsupportedExpression(raw, "Complex numbers are not supported."))

  /** A string; prefixes (`f"…"`, `r"…"`, `b"…"`) and adjacent strings joined without `+` have no shared form. */
  private def strings[ctx: P]: P[PyExpression] =
    P(Index ~~ stringPiece ~~ (SPACES.? ~~ stringPiece).rep ~~ Index).map {
      case (_, (None, raw), Seq(), _) => PythonLiteral(raw, PYTHON_STRING)
      case (_, (Some(prefix), raw), Seq(), _) =>
        PyUnsupportedExpression(prefix + raw, "String prefixes such as f, r and b are not supported.")
      // Adjacent strings are one text, as Python joins them while reading.
      case (start, first, rest, end) if (first +: rest).forall(_._1.isEmpty) =>
        (first +: rest).map((_, raw) => it.evadid.vm.conversion.parsed.SourceLiterals.python(raw)).foldLeft(Option(""))((joined, piece) =>
          joined.zip(piece).map(_ + _)).fold[PyExpression](PyUnsupportedExpression(sourceBetween(start, end), "This text literal is not supported."))(
          text => PythonLiteral(it.evadid.vm.conversion.parsed.SourceLiterals.quoted(text), PYTHON_STRING))
      case (start, _, _, end) =>
        PyUnsupportedExpression(sourceBetween(start, end), "String prefixes such as f, r and b are not supported.")
    }

  private def stringPiece[ctx: P]: P[(Option[String], String)] = P(CharIn("rRbBuUfF").rep(min = 1, max = 2).!.? ~~ STRING)


  // ==========================================
  // 10. Type Literals
  // ==========================================

  def collection_type[ctx: P]: P[PythonType[?]] = {
    P("list" ~~ LSQB ~~ SPACES.? ~~ expression_type ~~ SPACES.? ~~ RSQB).map(PYTHON_LIST(_))
      | P("ClassVar" ~~ LSQB ~~ SPACES.? ~~ expression_type ~~ SPACES.? ~~ RSQB).map(PYTHON_CLASS_VAR(_))
      | P("array" ~~ LSQB ~~ SPACES.? ~~ expression_type ~~ SPACES.? ~~ RSQB).map(PYTHON_ARRAY(_))
      | P("set" ~~ LSQB ~~ SPACES.? ~~ expression_type ~~ SPACES.? ~~ RSQB).map(PYTHON_SET(_))
      | P("dict" ~~ LSQB ~~ SPACES.? ~~ expression_type ~~ SPACES.? ~~ COMMA ~~ SPACES.? ~~ expression_type ~~ SPACES.? ~~ RSQB).map { case (keyType, valueType) => PYTHON_DICT(keyType, valueType) }
  }

  def atomic_type[ctx: P]: P[PythonType[?]] = {
    P(collection_type
      | P(NONE).map(_ => PYTHON_NONE)
      | P("bool" ~~ !ID_CONTINUE).map(_ => PYTHON_BOOL)
      | P("Any" ~~ !ID_CONTINUE).map(_ => PYTHON_ANY)
      | P("str" ~~ !ID_CONTINUE).map(_ => PYTHON_STRING)
      | P("int" ~~ !ID_CONTINUE).map(_ => PYTHON_INTEGER)
      | P("float" ~~ !ID_CONTINUE).map(_ => PYTHON_FLOAT)
      | NAME.map(str => PYTHON_UNPARSABLE_TYPE(str)))
  }

  def expression_type[ctx: P]: P[PythonType[?]] = {
    P(
      (atomic_type ~~ SPACES.? ~~ VBAR ~~ SPACES.? ~~ expression_type).map { case (t1, t2) => PYTHON_UNION_TYPE(t1, t2) }
        | atomic_type)
  }


}
