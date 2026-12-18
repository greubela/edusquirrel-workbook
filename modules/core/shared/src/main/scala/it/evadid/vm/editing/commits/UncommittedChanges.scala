package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.editing.commits.ProgramCommits.Sources
import it.evadid.vm.editing.commits.SourceDiff.{Region, Span}
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.editing.text.ProgramOwners
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** What an editor shows uncommitted: the changes of its program text against the committed one, the parts of the
  * changed code the grammar cannot read and the headers of classes named like another class, which hold their draft
  * back ([[ProgramCommits.sizes]]), each with that name. Positions are in the shown program text.
  */
final case class UncommittedChanges(spans: Vector[Span], unreadable: Vector[Region], clashing: Vector[(Region, String)] = Vector.empty)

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
      UncommittedChanges(spans, unreadable.map((from, to) => Region(position(written.text, from), position(written.text, to))).toVector,
        clashing(language, committed, written.text))
    }

  /** The first line of each class `shown` defines under a name another class has, except names `committed` already
    * defines twice: every class of such a name but the first, which the committed program holds.
    */
  private def clashing(language: ProgrammingLanguage, committed: String, shown: String): Vector[(Region, String)] = {
    def classes(text: String) = SingleModule.of(language, text, Set.empty).parsed.classes

    def key(name: String) = BeEntityName.fromCodeString(name).universalInterpretation()

    val before = classes(committed).groupBy((name, _) => key(name)).collect { case (name, found) if found.size > 1 => name }.toSet
    classes(shown).groupBy((name, _) => key(name)).toVector.filterNot((name, _) => before(name)).flatMap((_, found) => found.drop(1))
      .map { (name, span) =>
        val end = shown.indexOf('\n', span.start) match {
          case -1 => shown.length;
          case found => found
        }
        Region(position(shown, span.start), position(shown, end)) -> name
      }.sortBy(_._1.start.offset)
  }

  private def position(text: String, offset: Int): SourceDiff.Position = {
    val lines = SourceLines(text)
    SourceDiff.Position(offset, lines.line(offset), lines.column(offset))
  }
}
