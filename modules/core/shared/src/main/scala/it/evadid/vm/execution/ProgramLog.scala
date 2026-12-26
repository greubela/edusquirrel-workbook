package it.evadid.vm.execution

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.vm.execution.python.{ProgramStep, PythonConsoleProgram}
import it.evadid.vm.modules.{ModuleCommand, SystemCommand}
import upickle.default.*
import upickle.implicits.key

import java.time.Instant

/** How a console shows an entry of a run's log ([[ProgramLogEntry.kind]]). */
enum ProgramLogKind derives ReadWriter {
  /** Text the program wrote to standard output. */
  @key("Output")
  case Output
  /** Text the program wrote to the error stream. */
  @key("Error")
  case Error
  /** A call, e.g. `Turtle -> forward(100)` or `square(100)`. */
  @key("Call")
  case Call
  /** A note about the run itself, e.g. which of several `main` methods ran. */
  @key("Warning")
  case Warning
  /** A line a stepped run is about to execute. */
  @key("Step")
  case Step
}

/** What a run of a program reported, whatever engine ran it. */
enum ProgramLogEntry {
  /** A call of a predefined module ([[it.evadid.vm.modules.BeModule]]): what the program printed, wrote to its error
    * stream or drew.
    */
  case Module(command: ModuleCommand)
  /** A call of the program's own code as a console shows it, e.g. `square(100)`, `Box -> grow(3)`, `Box(2)`. */
  case Call(text: String)
  /** A note about the run itself, e.g. which of several main methods ran. */
  case Warning(text: String)
  /** A line a stepped run is about to execute; a stepped run's record reads these into its steps
    * ([[ProgramRunRecord.Stepped]]).
    */
  case Step(step: ProgramStep)

  def kind: ProgramLogKind = this match {
    case Module(ModuleCommand.System(SystemCommand.PrintToOut(_))) => ProgramLogKind.Output
    case Module(ModuleCommand.System(SystemCommand.PrintToErr(_))) => ProgramLogKind.Error
    case Module(ModuleCommand.Turtle(_)) | Call(_) => ProgramLogKind.Call
    case Warning(_) => ProgramLogKind.Warning
    case Step(_) => ProgramLogKind.Step
  }

  /** The entry as a console shows it: text as written, a call on one line, e.g. `Turtle -> forward(100)`. */
  def message: String = this match {
    case Module(ModuleCommand.System(command)) => command.text
    case Module(ModuleCommand.Turtle(command)) =>
      ProgramLogEntry.callMessage(PythonConsoleProgram.turtleReceiver, ProgramRun.call(command))
    case Call(text) => text
    case Warning(text) => text
    case Step(step) => JsonText.write(step)
  }
}

object ProgramLogEntry {
  /** The message of a call on `receiver`, e.g. `Turtle -> forward(100)`, or of `call` alone without a receiver. */
  def callMessage(receiver: String, call: String): String = if receiver.isEmpty then call else s"$receiver -> $call"

  /** The entry a console reported as `message` of `kind`: text of the streams, a note, a step's JSON, or a call; a call
    * on the turtle, e.g. `Turtle -> forward(100)`, is its turtle command ([[ProgramStep.turtleCommand]]).
    */
  def of(kind: ProgramLogKind, message: String): ProgramLogEntry = kind match {
    case ProgramLogKind.Output => Module(ModuleCommand.System(SystemCommand.PrintToOut(message)))
    case ProgramLogKind.Error => Module(ModuleCommand.System(SystemCommand.PrintToErr(message)))
    case ProgramLogKind.Warning => Warning(message)
    case ProgramLogKind.Step => Step(JsonText.read[ProgramStep](message))
    case ProgramLogKind.Call =>
      val turtle = callMessage(PythonConsoleProgram.turtleReceiver, "")
      Option.when(message.startsWith(turtle))(message.drop(turtle.length)).flatMap(ProgramStep.turtleCommand)
        .fold(Call(message))(command => Module(ModuleCommand.Turtle(command)))
  }

  /** A module call is saved as its command's compact form ([[ModuleCommand]]'s codec, e.g. `["Forward", 100]`), as a
    * static run records up to thousands of them; the others as an object naming their kind.
    */
  given ReadWriter[ProgramLogEntry] = readwriter[ujson.Value].bimap({
    case Module(command) => writeJs(command)
    case Call(text) => ujson.Obj("call" -> text)
    case Warning(text) => ujson.Obj("warning" -> text)
    case Step(step) => ujson.Obj("step" -> writeJs(step))
  }, json => json match {
    case _: ujson.Arr => Module(JsonText.read[ModuleCommand](json))
    case fields: ujson.Obj if fields.value.contains("call") => Call(fields("call").str)
    case fields: ujson.Obj if fields.value.contains("warning") => Warning(fields("warning").str)
    case fields: ujson.Obj if fields.value.contains("step") => Step(JsonText.read[ProgramStep](fields("step")))
    case other => throw IllegalArgumentException(s"Unknown log entry: $other")
  })
}

/** One entry of a run's log, logged `at` the time its report reached the log; a run's log is ordered by arrival, and
  * several entries can share a timestamp. A static run records no times: its entries carry the start of the epoch.
  * Text entries hold the text exactly as written, so they may end mid-line or span lines.
  */
final case class ProgramLogEvent(at: Instant, entry: ProgramLogEntry) {
  def kind: ProgramLogKind = entry.kind

  def message: String = entry.message
}

object ProgramLogEvent {
  /** The entry `message` of `kind` ([[ProgramLogEntry.of]]) logged `at`. */
  def apply(at: Instant, kind: ProgramLogKind, message: String): ProgramLogEvent = ProgramLogEvent(at, ProgramLogEntry.of(kind, message))

  /** Everything a log holds of `kind`, concatenated: the program's standard output or error stream. */
  def text(log: Seq[ProgramLogEvent], kind: ProgramLogKind): String =
    log.iterator.filter(_.kind == kind).map(_.message).mkString

  /** A log of a run that printed `stdout` and then `stderr`, both at `at`, omitting empty text. */
  def printed(at: Instant, stdout: String, stderr: String): Seq[ProgramLogEvent] =
    Seq(ProgramLogKind.Output -> stdout, ProgramLogKind.Error -> stderr).collect {
      case (kind, message) if message.nonEmpty => ProgramLogEvent(at, kind, message)
    }

  /** An entry without a time is saved as the entry alone; an entry with one as `{"at": …, "entry": …}`. */
  given ReadWriter[ProgramLogEvent] = readwriter[ujson.Value].bimap(event =>
    if event.at == Instant.EPOCH then writeJs(event.entry) else ujson.Obj("at" -> writeJs(event.at), "entry" -> writeJs(event.entry)),
    json => json match {
      case fields: ujson.Obj if fields.value.contains("entry") =>
        ProgramLogEvent(JsonText.read[Instant](fields("at")), JsonText.read[ProgramLogEntry](fields("entry")))
      case entry => ProgramLogEvent(Instant.EPOCH, JsonText.read[ProgramLogEntry](entry))
    })
}

/** A run's log: its entries after `omitted` earlier ones. A log streamed from a worker keeps its latest
  * [[ProgramLog.maxEntries]] entries ([[appended]]), so a saved run stays bounded while positions in the whole log stay
  * known; a static run keeps every entry, as graders read all of its commands.
  */
final case class ProgramLog(entries: Vector[ProgramLogEvent] = Vector.empty, omitted: Int = 0) derives ReadWriter {
  require(omitted >= 0, "A log omits no negative number of entries")

  /** Whether the log holds every entry the run logged. */
  def complete: Boolean = omitted == 0

  /** This log followed by `more`, dropping the earliest entries beyond [[ProgramLog.maxEntries]]. */
  def appended(more: Seq[ProgramLogEvent]): ProgramLog = {
    val all = entries ++ more
    val dropped = (all.size - ProgramLog.maxEntries).max(0)
    ProgramLog(all.drop(dropped), omitted + dropped)
  }

  /** This log followed by `part`, a later part of the same run; entries the part omitted followed all of this log's. */
  def followedBy(part: ProgramLog): ProgramLog =
    if part.omitted == 0 then appended(part.entries) else ProgramLog(part.entries, omitted + entries.size + part.omitted)

  /** The module commands the log holds, in order. */
  def moduleCommands: Vector[ModuleCommand] = entries.collect { case ProgramLogEvent(_, ProgramLogEntry.Module(command)) => command }
}

object ProgramLog {
  val maxEntries = 2000
  val empty: ProgramLog = ProgramLog()
}
