package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.{CodeLexer, ParsedAstElement, ProgramDeclarations, StructurePath, UnparsableAstElement}
import it.evadid.vm.conversion.layer.SourceSpan

/** A Java, Python or Arduino C text as written, as editors read it ([[ProgrammingStateConverter.source]]): the Parsed layer of the
  * text as a program's only module (the frontend's parse step), its declarations (read when asked, by the reading's
  * cached step) and definitions and what the grammar cannot read; the lexer ([[CodeLexer]]) tells whether brackets,
  * strings and comments close. Views are kept per text ([[Pipelines.TextReading.sourceView]]); no syntax tree is
  * exposed.
  */
final class SourceView private[conversion](private[conversion] val parsed: ParsedProgram, declared: => ProgramDeclarations) {
  private val python = parsed.isInstanceOf[ParsedProgram.Python]
  private val (text, root) = (parsed match {
    case ParsedProgram.Java(read) => read.texts.values.head -> read.program.classDefinitions.head
    case ParsedProgram.Python(read) => read.texts.values.head -> read.program.globalCode.head
    case ParsedProgram.Arduino(read) => read.texts.values.head -> read.program.globalCode.head
  }): (String, ParsedAstElement)

  /** The classes, functions and attributes the text declares as written. */
  lazy val declarations: ProgramDeclarations = declared

  /** Every definition the text declares, with its path and span, as [[ProgrammingStateConverter.definitionPaths]] names
    * those of a program's module ([[StructurePath.definitions]]): how editors find a definition's text.
    */
  lazy val definitions: Vector[StructurePath.Defined] = StructurePath.definitions(declarations, parsed.language)

  /** [[definitions]] as a module holding module code names them (a `.jsh` module's; Python's always): those outside
    * classes within [[StructurePath.moduleCode]].
    */
  lazy val moduleCodeDefinitions: Vector[StructurePath.Defined] = StructurePath.definitions(declarations, parsed.language, holdsModuleCode = true)

  /** The text's top-level statements besides comments and imports (Java's package declaration among them), in source
    * order: Python's and Arduino C's module code, Java's classes and loose code.
    */
  lazy val statements: Vector[SourceSpan] = parsed match {
    case ParsedProgram.Java(read) => read.program.classDefinitions.head.statements.filterNot {
      case _: javacode.JavaComment[?] | _: javacode.JavaImport[?] | _: javacode.JavaPackage[?] => true
      case _ => false
    }.map(_.span)
    case ParsedProgram.Python(read) => read.program.globalCode.head.statements.filterNot {
      case _: pythoncode.PythonComment[?] | _: pythoncode.PythonImport[?] | _: pythoncode.PythonImportFrom[?] => true
      case _ => false
    }.map(_.span)
    case ParsedProgram.Arduino(read) => read.program.globalCode.head.statements.filterNot {
      case _: arduinocode.ArduinoComment[?] | _: arduinocode.ArduinoInclude[?] | _: arduinocode.ArduinoDirective[?] => true
      case _ => false
    }.map(_.span)
  }

  /** The statements of the block at `block` (a function's body, [[it.evadid.vm.conversion.layer.FunctionDeclaration.body]]),
    * comments included, in source order; empty for no block there.
    */
  def blockStatements(block: SourceSpan): Vector[SourceSpan] = root.subtree.collectFirst {
    case found: javacode.JavaBlock[?] if found.span == block => found.statements.map(_.span)
    case found: pythoncode.PythonBlock[?] if found.span == block => found.statements.map(_.span)
    case found: arduinocode.ArduinoBlock[?] if found.span == block => found.statements.map(_.span)
  }.getOrElse(Vector.empty)

  /** Where the grammar cannot read the text, in source order. */
  lazy val unreadable: Vector[SourceSpan] = root.subtree.collect { case node: UnparsableAstElement => node.span }.toVector

  /** Whether every bracket, string and comment is closed. */
  lazy val balanced: Boolean = CodeLexer.balanced(text, python)

  /** The text from `start` to `end` without its comments ([[CodeLexer.withoutComments]]). */
  def code(start: Int, end: Int): String = CodeLexer.withoutComments(text.substring(start, end), python)

  /** Whether `[start, end)` holds only whitespace and closed comments besides the disjoint `spans` within it. */
  def onlyTriviaAround(start: Int, end: Int, spans: Seq[SourceSpan]): Boolean =
    (start +: spans.sortBy(_.start).flatMap(span => Seq(span.start, span.end)) :+ end).grouped(2).forall {
      case Seq(from, to) => from >= to || CodeLexer.trivia(text.substring(from, to), python)
      case _ => true
    }
}
