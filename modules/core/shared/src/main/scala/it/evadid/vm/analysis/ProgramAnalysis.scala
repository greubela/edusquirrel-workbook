package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.vm.conversion.dependencies.UnknownDependencies
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{Messages, StructurePath}
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramFile, ProgramRun, ProgramRunRecord, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased}
import upickle.default.ReadWriter


/** What can be known about a program without running it dynamically.
  *
  * Static facts come from the shared BeExpression: the startup run (`run`, from the bounded interpreter, without
  * side effects; the one static run of the program from its start, [[ProgramRun.of]]), the dependencies it calls without anything defining them and the source
  * it could not represent, with the located `diagnostics` of a program of one text ([[ReadingDiagnostics]]). Dynamic execution (console output, network access) runs in Pyodide, so the analysis
  * also carries the Python files that run ([[RunnableProgram.python]]): Python as written, other languages converted. A `Left` explains why a fact is
  * unavailable. `mains` are the program's main methods ([[mainsOf]]), whose green flags in the editors run them.
  */
final case class ProgramAnalysis(
    python: Either[String, Vector[ProgramFile]],
    run: ProgramRunRecord,
    unknownDependency: Option[BeUnknownDependency],
    unsupportedSource: Seq[String],
    diagnostics: Seq[Diagnostic],
    mains: Vector[MainEntry]
) derives ReadWriter {
  /** The commands of a completed run, which graders compare, else why it did not complete ([[it.evadid.vm.execution.ProgramExecutionRecord.failure]]). */
  def completedCommands: Either[MessageText, Seq[TurtleCommand[Double]]] = run.failure.toLeft(run.turtleCommands)

  /** The startup run as a preview replays it, also an early stop; none for a program that cannot run or whose
    * unsupported or unfinished source it cannot represent.
    */
  def drawingRun: Either[MessageText, ProgramRunRecord] = run.outcome match {
    case _ if unsupportedSource.nonEmpty => Left(Messages("RunUnsupportedSource", Messages.code(unsupportedSource.mkString(", "))))
    case ExecutionOutcome.Unrunnable(reason) => Left(reason)
    case _ => Right(run)
  }

  /** The program's completed drawing, refused with the unrepresentable source when there is any. */
  def drawing: Either[MessageText, Seq[TurtleCommand[Double]]] = drawingRun.flatMap(_ => completedCommands)
}

object ProgramAnalysis {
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

  /** The analysis of `state`, whose library calls bind to its own dependencies, run from `entry`: by default from its
    * first main method, else from the main method it names ([[ProgrammingStateConverter.withEntry]]) or as the call it
    * names, which has no Python to run in Pyodide. A Python state runs as written: it has at most one main method, its
    * start, which the run calls after the module code when that does not ([[MainEntry.calledAfter]]).
    */
  def of(answer: ProgrammingState, entry: ProgramEntry = ProgramEntry.start): ProgramAnalysis = {
    // A pseudo answer is analysed as its conversion.
    val state = ProgrammingState.readable(answer)
    val runnable = RunnableProgram.of(state, entry)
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
    // The run from the entry that Run and graders share ([[ProgramRun.of]]).
    val run = ProgramRun.of(state, ProgramRunRequest(entry))
    ProgramAnalysis(python, run, expression.toOption.flatMap(_.unknownDependency), unsupported, diagnostics, mainsOf(state))
  }
}
