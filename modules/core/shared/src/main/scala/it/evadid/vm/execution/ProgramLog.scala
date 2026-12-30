package it.evadid.vm.execution

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.vm.execution.python.ProgramStep
import it.evadid.vm.modules.{ArduinoFunctionality, ModuleCommand, RobotFunctionality, SystemCommand}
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
    * stream or drew. `site` is the place in the learner's code of the call that issued it, where the engine knows it:
    * the line it starts on in a module's text, the block's number in a marked Snap project
    * ([[it.evadid.vm.state.snap.SnapBlockMarks]], [[ProgramLine.snapProject]]).
    */
  case Module(command: ModuleCommand, site: Option[ProgramLine] = None)
  /** A call of the program's own code as a console shows it, e.g. `square(100)`, `Box -> grow(3)`, `Box(2)`. */
  case Call(text: String)
  /** A note about the run itself, e.g. which of several main methods ran. */
  case Warning(text: String)
  /** A line a stepped run is about to execute; a stepped run's record reads these into its steps
    * ([[ProgramRunRecord.Stepped]]).
    */
  case Step(step: ProgramStep)

  def kind: ProgramLogKind = this match {
    case Module(ModuleCommand.System(SystemCommand.PrintToOut(_)), _) => ProgramLogKind.Output
    case Module(ModuleCommand.System(SystemCommand.PrintToErr(_)), _) => ProgramLogKind.Error
    case Module(ModuleCommand.Turtle(_) | ModuleCommand.Arduino(_) | ModuleCommand.Robot(_), _) | Call(_) => ProgramLogKind.Call
    case Warning(_) => ProgramLogKind.Warning
    case Step(_) => ProgramLogKind.Step
  }

  /** The entry as a console shows it: text as written, a call on one line, e.g. `Turtle -> forward(100)`, `Arduino -> analogRead(14) = 300`. */
  def message: String = this match {
    case Module(ModuleCommand.System(command), _) => command.text
    case Module(ModuleCommand.Turtle(command), _) => ProgramLogEntry.callMessage("Turtle", ProgramRun.call(command))
    case Module(ModuleCommand.Arduino(command), _) => ProgramLogEntry.callMessage(ArduinoFunctionality.moduleName, ProgramRun.call(command))
    case Module(ModuleCommand.Robot(command), _) => ProgramLogEntry.callMessage(RobotFunctionality.moduleName, ProgramRun.call(command))
    case Call(text) => text
    case Warning(text) => text
    case Step(step) => JsonText.write(step)
  }
}

object ProgramLogEntry {
  /** The message of a call on `receiver`, e.g. `Turtle -> forward(100)`, or of `call` alone without a receiver. */
  def callMessage(receiver: String, call: String): String = if receiver.isEmpty then call else s"$receiver -> $call"

  /** The entry a console reported as `message` of `kind`: text of the streams, a note, a step's JSON, or a call of the
    * program's own code.
    */
  def of(kind: ProgramLogKind, message: String): ProgramLogEntry = kind match {
    case ProgramLogKind.Output => Module(ModuleCommand.System(SystemCommand.PrintToOut(message)))
    case ProgramLogKind.Error => Module(ModuleCommand.System(SystemCommand.PrintToErr(message)))
    case ProgramLogKind.Warning => Warning(message)
    case ProgramLogKind.Step => Step(JsonText.read[ProgramStep](message))
    case ProgramLogKind.Call => Call(message)
  }

  /** A module call is saved as its command's compact form ([[ModuleCommand]]'s codec, e.g. `["Forward", 100]`), as a
    * static run records up to thousands of them, followed by its site where it has one
    * (`["Forward", 100, {"file": "main.py", "line": 3}]`);
    * the others as an object naming their kind.
    */
  given ReadWriter[ProgramLogEntry] = readwriter[ujson.Value].bimap({
    case Module(command, None) => writeJs(command)
    case Module(command, Some(site)) => ujson.Arr.from(writeJs(command).arr :+ writeJs(site))
    case Call(text) => ujson.Obj("call" -> text)
    case Warning(text) => ujson.Obj("warning" -> text)
    case Step(step) => ujson.Obj("step" -> writeJs(step))
  }, json => json match {
    case values: ujson.Arr => values.value.lastOption match {
      case Some(fields: ujson.Obj) if fields.value.contains("file") && fields.value.contains("line") =>
        Module(JsonText.read[ModuleCommand](ujson.Arr.from(values.value.dropRight(1))), Some(JsonText.read[ProgramLine](fields)))
      case _ => Module(JsonText.read[ModuleCommand](json))
    }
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

  /** Everything a log holds of `kind`, concatenated: the program's standard output or error stream. The unit-test
    * harness concatenates a run's output again in Python, for its tests (`printed` in [[it.evadid.vm.execution.unittest.ProgrammingTestRunner]]).
    */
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

/** A run's log: every entry the run logged, in order. A log is never shortened; the run's limits bound it
  * ([[ExecutionLimits]]: what it writes, the module commands it records, the calls it traces), as they stop the run.
  */
final case class ProgramLog(entries: Vector[ProgramLogEvent] = Vector.empty) derives ReadWriter {
  /** This log followed by `more`. */
  def appended(more: Seq[ProgramLogEvent]): ProgramLog = ProgramLog(entries ++ more)

  /** This log followed by `part`, a later part of the same run. */
  def followedBy(part: ProgramLog): ProgramLog = appended(part.entries)

  /** The module commands the log holds, in order. */
  def moduleCommands: Vector[ModuleCommand] = entries.collect { case ProgramLogEvent(_, ProgramLogEntry.Module(command, _)) => command }
}

object ProgramLog {
  val empty: ProgramLog = ProgramLog()
}
