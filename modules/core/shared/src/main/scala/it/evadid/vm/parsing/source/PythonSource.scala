package it.evadid.vm.parsing.source

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.vm.pipeline.pythoncode.{PythonFunctionDef, PythonModule, PythonProgramParser, PythonUnparsable}

final class PythonSource private[source] (val source: String) extends ParsedSource {
  override def language: ProgrammingLanguage = AppLanguage.Python

  lazy val structured: PythonSourceStructured = ControllerPipelines.pythonStructure(source).toOption
    .getOrElse(throw IllegalStateException("Reading the Python structure failed."))

  /** Step 2: the syntax tree ([[PythonProgramParser]]) of the source with its library definitions blanked
    * (`structured.masked`). Every text is read; what the grammar cannot read stays as [[PythonUnparsable]] statements.
    * Spans refer to the source as written.
    */
  lazy val syntax: PythonModule = read.program.globalCode.head

  private lazy val read: ControllerPipelines.PythonRead = ControllerPipelines.pythonSyntax(source).toOption
    .getOrElse(throw IllegalStateException("Reading Python failed."))

  /** The lines the grammar could not read, in source order. */
  lazy val unreadable: Vector[PythonUnparsable] = syntax.subtree.collect { case node: PythonUnparsable => node }.toVector

  /** The language-neutral program ([[ControllerPipelines.pythonToNeutral]]); unreadable lines stay unparsable statements.
    * A program without a shared form throws its conversion error.
    */
  lazy val neutral: NeutralProgram = ControllerPipelines.outcome(reading).fold(error => throw error, identity)
  /** Reading up to the neutral layer, with its steps' diagnostics (the Python patterns it applied). */
  private lazy val reading = ControllerPipelines.pythonPatterns.andThen(ControllerPipelines.pythonLowering)(read)

  /** The program in `environment`. */
  def parsed(environment: ProgrammingEnvironment = ProgrammingEnvironment.all): PythonProgramParsed = byEnvironment(environment)

  /** Each structured function's syntax node: the function of that name starting within it. */
  private lazy val functionNodes: Map[SourceSpan, PythonFunctionDef] = {
    val nodes = syntax.subtree.collect { case function: PythonFunctionDef => function }.toVector
    structured.functions.flatMap(function => nodes.find(node => node.name == function.name && function.span.contains(node.span.start))
      .map(function.span -> _)).toMap
  }

  private val byEnvironment = PerReading[ProgrammingEnvironment, PythonProgramParsed] { environment =>
    val binding = ControllerPipelines.pythonFromNeutral(environment)(neutral)
    val (program, details) = ControllerPipelines.outcome(binding).fold(error => throw error, identity)
    PythonProgramParsed(structured, syntax, neutral, program, details, structured.functions.map(function =>
      PythonFunctionParsed(function, functionNodes.get(function.span).flatMap(node => details.sourceFunctions.get(node.span)))),
      ControllerPipelines.appliedPatterns(reading.warnings ++ binding.warnings))
  }
}
