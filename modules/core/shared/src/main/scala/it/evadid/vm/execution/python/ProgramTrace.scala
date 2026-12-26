package it.evadid.vm.execution.python

import it.evadid.vm.state.GdpDeployedProgram

import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramExecutionRecord}
import scala.util.Try
import upickle.default.*

/** The console log of a program run as an annotation: its latest [[ProgramTrace.maxEntries]] entries, after
  * `omitted` earlier ones, so a saved run stays bounded while positions in the whole log stay known. `entry` is where
  * the run started: its main method ([[it.evadid.vm.conversion.MainEntry]]), recorded from the run's start for a plain
  * Run and a chosen main method alike ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat]]),
  * none for a program without one (Python module code, Snap, block programs), which runs from its start. A run the
  * version deployed for the GdP course recorded holds none; its history names it
  * ([[it.evadid.workbook.interactions.programming.GdpDeployedData.annotation]]). `outcome` is how the run ended; parts
  * of a running one are [[ExecutionOutcome.Cancelled]] until it ends.
  */
final case class ProgramTrace(entries: Vector[ProgramLogEvent], omitted: Int, entry: ProgramEntry,
    outcome: ExecutionOutcome = ExecutionOutcome.Cancelled) extends ProgramExecutionRecord {
  def log: Vector[ProgramLogEvent] = entries

  /** The main method the run started at, none for a program without one. */
  def main: Option[StructurePath] = entry match {
    case ProgramEntry.Startup(main) => main
    case _: ProgramEntry.Call => None
  }

  require(omitted >= 0 && entries.size <= ProgramTrace.maxEntries, "A trace keeps at most its latest entries")

  /** This trace followed by `more`, dropping the earliest entries beyond the limit. */
  def appended(more: Seq[ProgramLogEvent]): ProgramTrace = {
    val all = entries ++ more
    val dropped = (all.size - ProgramTrace.maxEntries).max(0)
    ProgramTrace(all.drop(dropped), omitted + dropped, entry, outcome)
  }

  /** This trace followed by `part`, a later part of the same run; entries the part omitted followed all of this trace's
    * entries. The part says where the run started and how it ended so far.
    */
  def followedBy(part: ProgramTrace): ProgramTrace = {
    val joined = if part.omitted == 0 then appended(part.entries) else ProgramTrace(part.entries, omitted + entries.size + part.omitted, entry)
    joined.copy(entry = part.entry, outcome = part.outcome)
  }
}

object ProgramTrace {
  val maxEntries = 2000
  val empty: ProgramTrace = ProgramTrace(Vector.empty, 0, ProgramEntry.start)

  /** The trace of a whole log of a run that started at `entry` and ended with `outcome`. */
  def of(log: Seq[ProgramLogEvent], entry: ProgramEntry = ProgramEntry.start,
      outcome: ExecutionOutcome = ExecutionOutcome.Completed): ProgramTrace =
    empty.copy(entry = entry, outcome = outcome).appended(log)

  /** Writes and reads the current schema, or else a run written by the version deployed for the GdP course
    * ([[it.evadid.vm.state.GdpDeployedProgram.programTrace]]).
    */
  given ReadWriter[ProgramTrace] = {
    val current: ReadWriter[ProgramTrace] = macroRW
    readwriter[ujson.Value].bimap(writeJs(_)(using current), json => Try(JsonText.read[ProgramTrace](json)(using current)).fold(failure =>
      GdpDeployedProgram.programTrace(json).getOrElse(throw failure), identity))
  }
}
