package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.vm.conversion.dependencies.UnknownDependencies
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramRun, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased}
import upickle.default.ReadWriter


/** What can be known about a program without running it dynamically.
  *
  * Static facts come from the shared BeExpression: the turtle run (from the bounded interpreter, without
  * side effects), the dependencies it calls without anything defining them and the source
  * it could not represent, with the located `diagnostics` of a program of one text ([[ReadingDiagnostics]]). Dynamic execution (console output, network access) runs in Pyodide, so the analysis
  * also carries the Python source: Python as written, other languages converted. A `Left` explains why a fact is
  * unavailable. `mains` are the program's main methods ([[mainsOf]]), whose green flags in the editors run them.
  */
final case class ProgramAnalysis(
    python: Either[String, String],
    turtle: Either[String, ProgramAnalysis.TurtleRun],
    unknownDependency: Option[BeUnknownDependency],
    unsupportedSource: Seq[String],
    diagnostics: Seq[Diagnostic],
    mains: Vector[MainEntry]
) derives ReadWriter {
  /** The commands of a completed run, which graders compare. */
  def completedCommands: Either[String, Seq[TurtleCommand[Double]]] =
    turtle.flatMap(run => Either.cond(run.outcome == ExecutionOutcome.Completed, run.commands,
      s"Turtle execution did not complete: ${run.outcome}."))

  /** A preview may replay an early stop, but cannot represent unsupported or unfinished source. */
  def drawingRun: Either[String, ProgramAnalysis.TurtleRun] =
    if unsupportedSource.nonEmpty then Left(s"Unsupported source: ${unsupportedSource.mkString(", ")}") else turtle

  /** The program's completed drawing, refused with the unrepresentable source when there is any. */
  def drawing: Either[String, Seq[TurtleCommand[Double]]] = drawingRun.flatMap(_ => completedCommands)
}

object ProgramAnalysis {
  /** The turtle commands the interpreter executed, in order, and how the run ended (possibly early). */
  final case class TurtleRun(commands: Seq[TurtleCommand[Double]], outcome: ExecutionOutcome) derives ReadWriter

  /** The main methods of a Java or Python state ([[ProgrammingStateConverter.mainEntries]]); none for other states and
    * for text that does not parse.
    */
  def mainsOf(state: ProgrammingState): Vector[MainEntry] = ProgrammingState.readable(state) match {
    case value: ProgrammingStateTextBased => ProgrammingStateConverter.mainEntries(value).toOption.getOrElse(Vector.empty)
    case _ => Vector.empty
  }

  /** Whether runs of `state` start at main methods: Java and Python do ([[mainsOf]]); a run of such a program without one
    * executes only its code outside functions and classes.
    */
  def startsAtMain(state: ProgrammingState): Boolean = ProgrammingState.readable(state).isInstanceOf[ProgrammingStateTextBased]

  /** The main method a run of `state` starts at: its first ([[mainsOf]]); none for a program without main methods. */
  def startMain(state: ProgrammingState): Option[StructurePath] = mainsOf(state).headOption.map(_.path)

  /** The analysis of `state`, whose library calls bind to its own dependencies, run from its main method `main`
    * ([[ProgrammingStateConverter.withEntry]]), by default from its first one. A Python state runs as written: it has at
    * most one main method, its start, which the run calls after the module code when that does not
    * ([[MainEntry.calledAfter]]).
    */
  def of(answer: ProgrammingState, main: Option[StructurePath] = None): ProgramAnalysis = {
    // A pseudo answer is analysed as its conversion.
    val state = ProgrammingState.readable(answer)
    val runnable = RunnableProgram.of(state, ProgramEntry.Startup(main))
    val expression = runnable.expression
    val placeholders = expression.toOption.toSeq.flatMap(_.expression.subtree.collect { case value: BeSourcePlaceholder => value })
    val unsupported = placeholders.map(_.originalSource)
    val single = state match {
      case value: ProgrammingStateTextBased => value.singleModules match {
        case Vector(only) => Some(only)
        case _ => None
      }
      case _ => None
    }
    val unknownPaths = expression.toOption.toSeq.flatMap(value =>
      UnknownDependencies.calls(value.expression).map(_.path) ++ UnknownDependencies.attributes(value.expression).map(_.path)).toSet
    // Diagnostics are placed by line and column in a program's one text; several modules have none yet.
    val diagnostics = single.fold(Nil)(only => ReadingDiagnostics.of(only, unknownPaths))
    val python = runnable.python
    // The startup run Run and graders share ([[ProgramRun.of]]).
    val turtle = ProgramRun.of(state, ProgramRunRequest(ProgramEntry.Startup(main))) match {
      case run if run.outcome.isInstanceOf[ExecutionOutcome.Unrunnable] => Left(run.failure.getOrElse(""))
      case run => Right(TurtleRun(run.turtleCommands, run.outcome))
    }
    ProgramAnalysis(python, turtle, expression.toOption.flatMap(_.unknownDependency), unsupported, diagnostics, mainsOf(state))
  }
}
