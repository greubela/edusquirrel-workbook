package it.evadid.vm.simulation.python

import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.workbook.interactions.programming.state.GdpDeployedData
import scala.util.Try
import upickle.default.*

/** The console log of a program run as an annotation: its latest [[ProgramTrace.maxEntries]] entries, after
  * `omitted` earlier ones, so a saved run stays bounded while positions in the whole log stay known. `main` is the main
  * method the run started at ([[it.evadid.vm.conversion.MainEntry]]), recorded from the run's start for a plain Run and
  * a chosen main method alike ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat]]); none
  * for a program without one (Python module code, Snap, block programs), which runs from its start. A run the version
  * deployed for the GdP course recorded holds none; its history names it
  * ([[it.evadid.workbook.interactions.programming.state.GdpDeployedData.annotation]]).
  */
final case class ProgramTrace(entries: Vector[ProgramLogEvent], omitted: Int, main: Option[StructurePath]) {
  require(omitted >= 0 && entries.size <= ProgramTrace.maxEntries, "A trace keeps at most its latest entries")

  /** This trace followed by `more`, dropping the earliest entries beyond the limit. */
  def appended(more: Seq[ProgramLogEvent]): ProgramTrace = {
    val all = entries ++ more
    val dropped = (all.size - ProgramTrace.maxEntries).max(0)
    ProgramTrace(all.drop(dropped), omitted + dropped, main)
  }

  /** This trace followed by `part`, a later part of the same run; entries the part omitted followed all of this trace's
    * entries. The part names the run's main method when this trace (the empty start) does not.
    */
  def followedBy(part: ProgramTrace): ProgramTrace = {
    val joined = if part.omitted == 0 then appended(part.entries) else ProgramTrace(part.entries, omitted + entries.size + part.omitted, main)
    joined.copy(main = part.main.orElse(main))
  }
}

object ProgramTrace {
  val maxEntries = 2000
  val empty: ProgramTrace = ProgramTrace(Vector.empty, 0, None)

  /** The trace of a whole log of a run started at `main`. */
  def of(log: Seq[ProgramLogEvent], main: Option[StructurePath] = None): ProgramTrace = empty.copy(main = main).appended(log)

  /** Writes and reads the current schema, or else a run written by the version deployed for the GdP course
    * ([[it.evadid.workbook.interactions.programming.state.GdpDeployedData.programTrace]]).
    */
  given ReadWriter[ProgramTrace] = {
    val current: ReadWriter[ProgramTrace] = macroRW
    readwriter[ujson.Value].bimap(writeJs(_)(using current), json => Try(JsonText.read[ProgramTrace](json)(using current)).fold(failure =>
      GdpDeployedData.programTrace(json).getOrElse(throw failure), identity))
  }
}
