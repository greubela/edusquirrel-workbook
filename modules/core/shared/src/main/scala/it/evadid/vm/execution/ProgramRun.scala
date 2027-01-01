package it.evadid.vm.execution

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{Messages, SourceIdentity}
import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.modules.{ArduinoCommand, ModuleCommand, RobotCommand, SystemCommand}
import it.evadid.vm.state.ProgrammingState

import java.time.Instant
import scala.util.control.NonFatal

/** A static run of a program on the shared interpreter ([[BeProgramInterpreter]]). Its record holds the calls of
  * predefined modules in program order (what it printed and drew), every one of them, and what the interpreter observes
  * besides ([[RunObservations]]). A program that cannot be read or starts at a main method it does not have is
  * [[ExecutionOutcome.Unrunnable]]; the interpreter records no steps. Unsupported and unfinished source stop a run where
  * it reaches them ([running past errors](../../../../../../../../../docs/architecture/messages.md#running-past-errors-d7)).
  * A run is an annotation of the answer ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat]]):
  * Eva's static Run requests the startup run, graders the runs they judge, so all that ask for the same run share it.
  */
object ProgramRun {
  /** Runs `state` as `request` asks, recorded with its entry resolved ([[RunnableProgram.of]]); `isCancelled` stops
    * the interpreter.
    */
  def of(state: ProgrammingState, request: ProgramRunRequest = ProgramRunRequest(),
      isCancelled: () => Boolean = () => false): ProgramRunRecord.Console = {
    val runnable = RunnableProgram.of(state, request.entry)
    val run = runnable.request(request)

    def unrunnable(reason: MessageText) = ProgramRunRecord.Console(run, ExecutionOutcome.Unrunnable(reason))

    // Reading the program and its inputs still give their reasons in English.
    def unreadable(reason: String) = unrunnable(MessageText.Untranslated(reason))

    if run.recording != ProgramRecording.Log then unrunnable(stepsUnsupported)
    else runnable.expression match {
      case Left(reason) => unreadable(reason)
      case Right(program) => run.inputs.missing(program.expression).fold {
        try {
          val execution = BeProgramInterpreter.run(program.expression, run.entry, run.limits, isCancelled, run.inputs, runnable.countsFromEnd)
          ProgramRunRecord.Console(run, execution.status, ProgramLog(runnable.startNotes(Instant.EPOCH) ++
            log(execution, origin => runnable.sites.get(SourceIdentity(origin)))),
            RunObservations(execution.argumentLists, execution.listCommands, execution.returnValue, execution.executedCalls))
        } catch {
          case NonFatal(error) => unreadable(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
        }
      }(unreadable)
    }
  }

  /** The log of the module calls `execution` recorded, without empty text, each at the site `siteOf` gives its call. */
  private def log(execution: ProgramExecution, siteOf: BeExpression => Option[ProgramLine]): Vector[ProgramLogEvent] =
    execution.recorded.zipWithIndex.collect {
      case (command@ModuleCommand.System(text), at) if text.text.nonEmpty =>
        ProgramLogEvent(Instant.EPOCH, ProgramLogEntry.Module(command, execution.origins.lift(at).flatMap(siteOf)))
      case (command@(_: ModuleCommand.Turtle | _: ModuleCommand.Arduino | _: ModuleCommand.Robot), at) =>
        ProgramLogEvent(Instant.EPOCH, ProgramLogEntry.Module(command, execution.origins.lift(at).flatMap(siteOf)))
    }.toVector

  private val stepsUnsupported = Messages("RunStepsUnsupported")

  /** A turtle command as Python's console shows its call: `forward(100)`, `color('red')`. */
  private[vm] def call(command: TurtleCommand[Double]): String =
    s"${command.name.universalInterpretation()}(${(command.args.map(NumberText(_)) ++ command.stringArgs.map(text)).mkString(", ")})"

  /** An Arduino command as a console shows it: `pinMode(13, 1)`, a read with what it answered, `analogRead(14) = 300`. */
  private[vm] def call(command: ArduinoCommand): String =
    s"${command.operation}(${command.arguments.map(NumberText(_)).mkString(", ")})" + command.answered.fold("")(value => s" = ${NumberText(value)}")

  private def text(value: String): String = "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
}
