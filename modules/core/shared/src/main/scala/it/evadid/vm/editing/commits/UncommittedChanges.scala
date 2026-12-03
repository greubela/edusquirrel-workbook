package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.editing.commits.ProgramCommits.Sources
import it.evadid.vm.editing.commits.SourceDiff.{Region, Span}

/** What an editor shows uncommitted: the changes of its program text against the committed one, and the parts of the
  * changed code the grammar cannot read. Positions are in the program text, the owners' sources joined by a blank line
  * (as editors locate fragments).
  */
final case class UncommittedChanges(spans: Vector[Span], unreadable: Vector[Region])

object UncommittedChanges {
  val none: UncommittedChanges = UncommittedChanges(Vector.empty, Vector.empty)

  /** The program text of `sources`. */
  def text(sources: Sources): String = sources.map(_._2).mkString("\n\n")

  def of(language: ProgrammingLanguage, committed: Sources, shown: Sources): UncommittedChanges =
    if committed == shown then none
    else {
      val (before, after) = (text(committed), text(shown))
      val spans = SourceDiff.spans(before, after)
      val starts = shown.scanLeft(0)((offset, owner) => offset + owner._2.length + 2)
      val unreadable = shown.zip(starts).flatMap { case ((_, source), start) =>
        ProgrammingStateConverter.source(source, language).unreadable.map(span => (start + span.start, start + span.end))
      }.filter((from, to) => spans.exists(span => span.shown.start.offset < to.max(from + 1) && from < span.shown.end.offset.max(span.shown.start.offset + 1)))
      UncommittedChanges(spans, unreadable.map((from, to) => Region(position(after, from), position(after, to))).toVector)
    }

  private def position(text: String, offset: Int): SourceDiff.Position = {
    val before = text.substring(0, offset)
    SourceDiff.Position(offset, before.count(_ == '\n') + 1, offset - (before.lastIndexOf('\n') + 1) + 1)
  }
}
