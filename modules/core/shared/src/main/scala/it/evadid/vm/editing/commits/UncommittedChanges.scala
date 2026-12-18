package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.editing.commits.ProgramCommits.Sources
import it.evadid.vm.editing.commits.SourceDiff.{Region, Span}
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.editing.text.ProgramOwners

/** What an editor shows uncommitted: the changes of its program text against the committed one, and the parts of the
  * changed code the grammar cannot read. Positions are in the shown program text.
  */
final case class UncommittedChanges(spans: Vector[Span], unreadable: Vector[Region])

object UncommittedChanges {
  val none: UncommittedChanges = UncommittedChanges(Vector.empty, Vector.empty)

  /** The changes of the program text `written` (from the owners `shown`, [[ProgramOwners.written]]) against the
    * `committed` one; each owner's unreadable code is read in its own text and placed through its pieces.
    */
  def of(language: ProgrammingLanguage, committed: String, shown: Sources, written: ProgramOwners.Written): UncommittedChanges =
    if committed == written.text then none
    else {
      val spans = SourceDiff.spans(committed, written.text)
      val unreadable = shown.flatMap((owner, source) => ProgrammingStateConverter.source(source, language).unreadable.flatMap(span =>
          written.at(owner, span.start).zip(written.at(owner, span.end))))
        .filter((from, to) => spans.exists(span => span.shown.start.offset < to.max(from + 1) && from < span.shown.end.offset.max(span.shown.start.offset + 1)))
      UncommittedChanges(spans, unreadable.map((from, to) => Region(position(written.text, from), position(written.text, to))).toVector)
    }

  private def position(text: String, offset: Int): SourceDiff.Position = {
    val lines = SourceLines(text)
    SourceDiff.Position(offset, lines.line(offset), lines.column(offset))
  }
}
