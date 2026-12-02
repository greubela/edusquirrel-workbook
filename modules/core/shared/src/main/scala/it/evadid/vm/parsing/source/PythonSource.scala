package it.evadid.vm.parsing.source

import it.evadid.vm.pipeline.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.layer.Phase.Parsed
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.vm.pipeline.pythoncode.{PythonFunctionDef, PythonModule, PythonProgramParser, PythonUnparsable}

final class PythonSource private[source] (val source: String) extends ParsedSource {
  override def language: ProgrammingLanguage = AppLanguage.Python

  lazy val structured: PythonSourceStructured = ControllerPipelines.pythonStructure(source).toOption
    .getOrElse(throw IllegalStateException("Reading the Python structure failed."))

  /** Step 2: the syntax tree ([[PythonProgramParser]]) of the source with its library definitions blanked
    * ([[it.evadid.vm.pipeline.pythoncode.PythonLibraryCode]]). Every text is read; what the grammar cannot read stays as [[PythonUnparsable]] statements.
    * Spans refer to the source as written.
    */
  lazy val syntax: PythonModule[Parsed] = read.program.globalCode.head

  private lazy val read: ControllerPipelines.PythonRead[it.evadid.vm.pipeline.layer.Phase.Parsed] = ControllerPipelines.pythonSyntax(source).toOption
    .getOrElse(throw IllegalStateException("Reading Python failed."))

  /** The lines the grammar could not read, in source order. */
  lazy val unreadable: Vector[PythonUnparsable[Parsed]] = syntax.subtree.collect { case node: PythonUnparsable[Parsed] @unchecked => node }.toVector

  /** The classes, methods and functions the structure editors work with. */
  lazy val declarations: ProgramDeclarations = ControllerPipelines.pythonDeclarations(read).toOption.map(_.declarations)
    .getOrElse(throw IllegalStateException("Reading the Python declarations failed."))

  /** Whether every bracket, string and comment is closed. */
  lazy val balanced: Boolean = SyntaxTrivia.balanced(source, unreadable, python = true)

  /** Whether `[start, end)` holds only whitespace and comments besides the disjoint `spans` within it. */
  def onlyTriviaAround(start: Int, end: Int, spans: Seq[SourceSpan]): Boolean = SyntaxTrivia.onlyTriviaAround(syntax, start, end, spans)

  /** The language-neutral program ([[ControllerPipelines.pythonToNeutral]]); unreadable lines stay unparsable statements.
    * A program without a shared form throws its conversion error.
    */
  lazy val neutral: NeutralProgram = ControllerPipelines.outcome(reading).fold(error => throw error, identity)
  /** Reading up to the neutral layer, with its steps' diagnostics (the Python patterns it applied). */
  private lazy val reading = ControllerPipelines.pythonPatterned.andThen(ControllerPipelines.pythonAdjust).andThen(ControllerPipelines.pythonLowering)(read)

  /** The program in `environment`. */
  def parsed(environment: ProgrammingEnvironment = ProgrammingEnvironment.all): PythonProgramParsed = byEnvironment(environment)

  private val byEnvironment = PerReading[ProgrammingEnvironment, PythonProgramParsed] { environment =>
    val binding = ControllerPipelines.pythonFromNeutral(environment)(neutral)
    val (program, details) = ControllerPipelines.outcome(binding).fold(error => throw error, identity)
    PythonProgramParsed(syntax, neutral, program, details, syntax.subtree.collect { case function: PythonFunctionDef[Parsed] @unchecked =>
      PythonFunctionParsed(function, details.sourceFunctions.get(function.span)) }.toVector,
      it.evadid.vm.pipeline.patterns.AppliedPattern.from(reading.warnings ++ binding.warnings))
  }
}
