package it.evadid.vm.parsing.source

import it.evadid.vm.conversion.{Pipelines, SourceSteps}

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.BeProgram
import it.evadid.core.datastructures.storage.{AsyncDataCache, SyncCacheFunction}
import it.evadid.util.logging.derived.ConsoleLogger
import it.evadid.vm.code.defining.BeDependency
import scala.concurrent.ExecutionContext
import it.evadid.vm.conversion.{Pipelines, ProgrammingStateConverter}
import it.evadid.vm.conversion.project.RawProgram
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.vm.conversion.pythoncode.{PythonFrontend, PythonFunctionDef, PythonModule, PythonProgramParser, PythonUnparsable}

final class PythonSource private[source] (val source: String) extends ParsedSource {
  override def language: ProgrammingLanguage = AppLanguage.Python

  lazy val structured: PythonSourceStructured = SourceSteps.pythonStructure(source).toOption
    .getOrElse(throw IllegalStateException("Reading the Python structure failed."))

  /** Step 2: the syntax tree ([[PythonProgramParser]]) of the source with its library definitions blanked
    * ([[it.evadid.vm.conversion.pythoncode.PythonLibraryCode]]). Every text is read; what the grammar cannot read stays as [[PythonUnparsable]] statements.
    * Spans refer to the source as written.
    */
  lazy val syntax: PythonModule[Parsed] = read.program.globalCode.head

  private lazy val read: SourceProgram[PythonModule[Parsed]] = PythonFrontend.parse(PythonFrontend.single(source)).toOption
    .getOrElse(throw IllegalStateException("Reading Python failed."))

  /** The lines the grammar could not read, in source order. */
  lazy val unreadable: Vector[PythonUnparsable[Parsed]] = syntax.subtree.collect { case node: PythonUnparsable[Parsed] @unchecked => node }.toVector

  /** The classes, methods and functions the structure editors work with. */
  lazy val declarations: ProgramDeclarations = SourceSteps.pythonDeclarations(read).toOption.map(_.declarations)
    .getOrElse(throw IllegalStateException("Reading the Python declarations failed."))

  /** Whether every bracket, string and comment is closed. */
  lazy val balanced: Boolean = SyntaxTrivia.balanced(source, unreadable, python = true)

  /** Whether `[start, end)` holds only whitespace and comments besides the disjoint `spans` within it. */
  def onlyTriviaAround(start: Int, end: Int, spans: Seq[SourceSpan]): Boolean = SyntaxTrivia.onlyTriviaAround(syntax, start, end, spans)

  /** The language-neutral program ([[Pipelines.python]]); unreadable lines stay unparsable statements.
    * A program without a shared form throws its conversion error.
    */
  lazy val neutral: NeutralProgram = reading.orThrow
  /** Reading up to the neutral layer, with its steps' diagnostics (the Python patterns it applied). */
  private lazy val reading = Pipelines.python.fromParsed(read)

  /** The program of the text as the one module of a program depending on `dependencies` (none: library calls are
    * unknown), read through the conversion API ([[ProgrammingStateConverter.read]], kept per text and dependencies), each
    * function with the definition it became. A program without a shared form throws its conversion error.
    */
  def parsed(dependencies: Set[BeDependency] = Set.empty): PythonProgramParsed =
    byDependencies.tryLoadingSync(dependencies)(using ExecutionContext.global).get

  private val byDependencies = AsyncDataCache[Set[BeDependency], PythonProgramParsed](ConsoleLogger("PythonSource"), SyncCacheFunction { dependencies =>
    val read = ProgrammingStateConverter.read(RawProgram(PythonFrontend.single(source), dependencies)).orThrow
    PythonProgramParsed(syntax, BeProgram(read.program.expression), syntax.subtree.collect { case function: PythonFunctionDef[Parsed] @unchecked =>
      PythonFunctionParsed(function, read.sourceFunctions.get(function.span)) }.toVector, read.sourceOrigins, read.appliedPatterns)
  })
}
