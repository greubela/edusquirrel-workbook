package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.editing.commits.ProgramCommits.Sources
import it.evadid.vm.editing.commits.SourceDiff.Span
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.editing.text.ProgramOwners
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** What an editor shows uncommitted: the changes of its program text against the committed one, and as errors
  * ([[Diagnostic]]s) the parts of the changed code the grammar cannot read and the headers of classes named like another
  * class, which hold their draft back ([[ProgramCommits.sizes]]). Locations are in the shown program text of the
  * module.
  */
final case class UncommittedChanges(spans: Vector[Span], unreadable: Vector[Diagnostic], clashing: Vector[Diagnostic] = Vector.empty)

object UncommittedChanges {
  val none: UncommittedChanges = UncommittedChanges(Vector.empty, Vector.empty)

  /** The changes of `module`'s program text `written` (from the owners `shown`, [[ProgramOwners.written]]) against the
    * `committed` one; each owner's unreadable code is read in its own text and placed through its pieces.
    */
  def of(language: ProgrammingLanguage, module: ModuleId, committed: String, shown: Sources, written: ProgramOwners.Written): UncommittedChanges =
    if committed == written.text then none
    else {
      val spans = SourceDiff.spans(committed, written.text)
      val unreadable = shown.flatMap((owner, source) => ProgrammingStateConverter.source(source, language).unreadable.flatMap(span =>
          written.at(owner, span.start).zip(written.at(owner, span.end))))
        .filter((from, to) => spans.exists(span => span.shown.start.offset < to.max(from + 1) && from < span.shown.end.offset.max(span.shown.start.offset + 1)))
      def at(from: Int, to: Int) = Some(CodeLocation(module, SourceLines(written.text).span(from, to)))
      UncommittedChanges(spans, unreadable.map((from, to) =>
          Diagnostic.unreadableDraft(written.text.substring(from, to).trim.linesIterator.nextOption().getOrElse(""), at(from, to))).toVector,
        clashing(language, committed, written.text).map((from, to, name) => Diagnostic.classNameTaken(name, at(from, to))))
    }

  /** The first line of each class `shown` defines under a name another class has, except names `committed` already
    * defines twice: every class of such a name but the first, which the committed program holds; its offsets and name.
    */
  private def clashing(language: ProgrammingLanguage, committed: String, shown: String): Vector[(Int, Int, String)] = {
    def classes(text: String) = SingleModule.of(language, text, Set.empty).parsed.classes

    def key(name: String) = BeEntityName.fromCodeString(name).universalInterpretation()

    val before = classes(committed).groupBy((name, _) => key(name)).collect { case (name, found) if found.size > 1 => name }.toSet
    classes(shown).groupBy((name, _) => key(name)).toVector.filterNot((name, _) => before(name)).flatMap((_, found) => found.drop(1))
      .map { (name, span) =>
        val end = shown.indexOf('\n', span.start) match {
          case -1 => shown.length;
          case found => found
        }
        (span.start, end, name)
      }.sortBy(_._1)
  }
}
