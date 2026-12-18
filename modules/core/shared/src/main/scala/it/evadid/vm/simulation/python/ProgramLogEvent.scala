package it.evadid.vm.simulation.python

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import java.time.Instant
import upickle.default.ReadWriter
import upickle.implicits.key

/** What a program run reported to its console log. */
enum ProgramLogKind derives ReadWriter {
  /** Text the program wrote to standard output. */
  @key("Output")
  case Output
  /** Text the program wrote to the error stream. */
  @key("Error")
  case Error
  /** A traced call, e.g. `Turtle -> forward(100)`. */
  @key("Call")
  case Call
  /** A note about the run itself, e.g. which of several `main` methods ran. */
  @key("Warning")
  case Warning
  /** A line a stepped run is about to execute, its message the [[ProgramStep]] as JSON; only stepped runs log steps,
    * and [[ProgramSteps.of]] reads them.
    */
  @key("Step")
  case Step
}

/** One entry of a run's console log, created when its text reached the worker's log. A run's log is ordered by
  * arrival; several entries can share a timestamp. Output and error entries hold the text exactly as written, so
  * they may end mid-line or span lines; a call entry is one line without its line break.
  */
final case class ProgramLogEvent(at: Instant, kind: ProgramLogKind, message: String) derives ReadWriter

object ProgramLogEvent {
  /** Everything a log holds of `kind`, concatenated: the program's standard output or error stream. */
  def text(log: Seq[ProgramLogEvent], kind: ProgramLogKind): String =
    log.iterator.filter(_.kind == kind).map(_.message).mkString

  /** A log of a run that printed `stdout` and then `stderr`, both at `at`, omitting empty text. */
  def printed(at: Instant, stdout: String, stderr: String): Seq[ProgramLogEvent] =
    Seq(ProgramLogKind.Output -> stdout, ProgramLogKind.Error -> stderr).collect {
      case (kind, message) if message.nonEmpty => ProgramLogEvent(at, kind, message)
    }

  /** The message of a call on `receiver`, e.g. `Turtle -> forward(100)`, or of `call` alone without a receiver. */
  def callMessage(receiver: String, call: String): String = if receiver.isEmpty then call else s"$receiver -> $call"
}
