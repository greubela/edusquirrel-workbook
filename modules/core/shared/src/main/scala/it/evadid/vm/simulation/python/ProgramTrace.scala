package it.evadid.vm.simulation.python

import upickle.default.ReadWriter

/** The console log of a program run as an annotation: its latest [[ProgramTrace.maxEntries]] entries, after
  * `omitted` earlier ones, so a saved run stays bounded while positions in the whole log stay known.
  */
final case class ProgramTrace(entries: Vector[ProgramLogEvent], omitted: Int) derives ReadWriter {
  require(omitted >= 0 && entries.size <= ProgramTrace.maxEntries, "A trace keeps at most its latest entries")

  /** This trace followed by `more`, dropping the earliest entries beyond the limit. */
  def appended(more: Seq[ProgramLogEvent]): ProgramTrace = {
    val all = entries ++ more
    val dropped = (all.size - ProgramTrace.maxEntries).max(0)
    ProgramTrace(all.drop(dropped), omitted + dropped)
  }

  /** This trace followed by `part`; entries the part omitted followed all of this trace's entries. */
  def followedBy(part: ProgramTrace): ProgramTrace =
    if part.omitted == 0 then appended(part.entries) else ProgramTrace(part.entries, omitted + entries.size + part.omitted)
}

object ProgramTrace {
  val maxEntries = 2000
  val empty: ProgramTrace = ProgramTrace(Vector.empty, 0)

  /** The trace of a whole log. */
  def of(log: Seq[ProgramLogEvent]): ProgramTrace = empty.appended(log)
}
