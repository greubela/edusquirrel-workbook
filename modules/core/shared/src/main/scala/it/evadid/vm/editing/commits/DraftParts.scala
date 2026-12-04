package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceSpan, StructureDefinition, StructurePath}
import it.evadid.vm.editing.commits.ProgramCommits.{Drafts, outline, ownerPath, shown, showing, withMethods}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

import scala.util.chaining.scalaUtilChainingOps

/** The parts of the drafts an automatic commit holds back ([[ProgramCommits.automatic]]) that commit on their own. Commits
  * split only at whole definitions and whole statements (D3):
  *
  *   - an owner's draft into its outline (its text with each changed method as committed) and its changed methods: the
  *     outline with each method that commits with it, or the committed outline with each method that commits alone;
  *     methods added, removed or renamed, and a renamed class, belong to the outline, so they commit as a change of the
  *     whole owner;
  *   - a method's draft into the runs of its body's top-level statements that differ from the committed body
  *     ([[SourceDiff.hunks]] of the statements' texts), each run with the text up to the statements around it; the
  *     runs that commit alone commit together, or none does.
  *
  * A part is the committed text with the draft's text at the spans its reading names ([[it.evadid.vm.conversion.SourceView]]),
  * read back as drafts: it commits only where those are all `Easy` and need no rewrite ([[clean]]), the parts of all
  * drafts together as well.
  */
private[commits] object DraftParts {
  /** `program` with the parts of the held-back `drafts` committed, owners' first, then methods', and the drafts left,
    * keyed in the committed program, with which it shows what `program` showed with `drafts`.
    */
  def committed(program: ProgrammingStateInternalRepresentation, drafts: Drafts): (ProgrammingStateInternalRepresentation, Drafts) = {
    val (outlined, left) = commit(program, drafts, ownerPart)
    commit(outlined, left, methodPart)
  }

  /** `program` with the `part` of each draft committed, where they commit together. */
  private def commit(program: ProgrammingStateInternalRepresentation, drafts: Drafts,
      part: (ProgrammingStateInternalRepresentation, StructurePath, String) => Option[String]): (ProgrammingStateInternalRepresentation, Drafts) = {
    val parts = drafts.flatMap((path, draft) => part(program, path, draft).map(path -> _))
    if parts.isEmpty || !clean(program, parts) then (program, drafts)
    else {
      val next = showing(program, parts)
      (next, ProgramCommits.drafts(next, shown(program, drafts)))
    }
  }

  /** Whether `program` showing `parts` commits automatically: the drafts it shows them with are all `Easy` and need no
    * rewrite.
    */
  private def clean(program: ProgrammingStateInternalRepresentation, parts: Drafts): Boolean = {
    val found = ProgramCommits.drafts(program, shown(program, parts))
    found.nonEmpty && !found.contains(StructurePath.program) &&
      ProgramCommits.sizes(program, found).values.forall(_ == CommitSize.Easy) && {
        val candidate = showing(program, found)
        found.keys.forall(ProgramCommits.rewrites(program, candidate, _).isEmpty)
      }
  }

  /** The largest part of the draft of the owner at `path` that commits: the outline with the methods that commit with
    * it, else the outline alone, else the committed outline with the methods that commit alone.
    */
  private def ownerPart(program: ProgrammingStateInternalRepresentation, path: StructurePath, draft: String): Option[String] = {
    val language = program.associatedLanguage
    def distinct(found: ProgramCommits.Outline) = found.methods.map(_._1).distinct.size == found.methods.size
    program.owners.find((owner, _) => ownerPath(owner) == path).flatMap { (_, before) =>
      outline(language, path, before).filter(distinct).zip(outline(language, path, draft).filter(distinct)).flatMap { (old, now) =>
        val committedText = old.methods.map((definition, span) => definition -> span.text(before)).toMap
        val drafted = now.methods.map((definition, span) => definition -> span.text(draft)).toMap
        val changed = now.methods.map(_._1).filter(definition => committedText.get(definition).exists(_ != drafted(definition)))
        def commits(text: String) = text != before && clean(program, Map(path -> text))
        /** The draft with the changed methods besides `kept` as committed. */
        def outlined(kept: Set[StructureDefinition]) =
          withMethods(language, path, draft, committedText.filter((definition, _) => changed.contains(definition) && !kept(definition)))
        /** The committed owner with the `kept` methods as drafted. */
        def alone(kept: Set[StructureDefinition]) = withMethods(language, path, before, drafted.filter((definition, _) => kept(definition)))
        val part = if commits(outlined(Set.empty)) then outlined else alone
        val accepted = changed.filter(definition => commits(part(Set(definition)))).toSet
        Seq(part(accepted), part(Set.empty)).find(commits)
      }
    }
  }

  /** The runs of top-level statements of the draft of the method at `path` that commit, applied to its committed text:
    * all runs that commit alone, if they commit together.
    */
  private def methodPart(program: ProgrammingStateInternalRepresentation, path: StructurePath, draft: String): Option[String] = {
    val language = program.associatedLanguage
    program.owners.find((owner, _) => path.definitions.size == ownerPath(owner).definitions.size + 1 && path.startsWith(ownerPath(owner)))
      .flatMap { (owner, before) =>
        outline(language, ownerPath(owner), before).flatMap(_.methods.find(_._1 == path.definitions.last)).flatMap { (_, span) =>
          val edited = before.substring(0, span.start) + draft + before.substring(span.end)
          val end = span.start + draft.length
          statements(language, before, span.start, span.end).zip(statements(language, edited, span.start, end)).filter { (old, now) =>
            before.substring(span.start, old.head.start) == edited.substring(span.start, now.head.start) &&
              before.substring(old.last.end, span.end) == edited.substring(now.last.end, end)
          }.flatMap { (old, now) =>
            val hunks = SourceDiff.hunks(old.map(_.text(before)), now.map(_.text(edited)))
            /** `[start, end)` of the statements `[from, to)` of `spans` with the text up to the statements around them. */
            def region(spans: Vector[SourceSpan], from: Int, to: Int) =
              (if from > 0 then spans(from - 1).end else spans.head.start, if to < spans.size then spans(to).start else spans.last.end)
            /** The committed method with the `chosen` runs applied, from the last one, so earlier offsets stay. */
            def applied(chosen: Vector[((Int, Int), (Int, Int))]) = chosen.sortBy(-_._1._1).foldLeft(before) {
              case (done, ((from, to), (shownFrom, shownTo))) =>
                val (start, stop) = region(old, from, to)
                val (shownStart, shownStop) = region(now, shownFrom, shownTo)
                done.substring(0, start) + edited.substring(shownStart, shownStop) + done.substring(stop)
            }.pipe(text => text.substring(span.start, text.length - (before.length - span.end)))
            def commits(text: String) = clean(program, Map(path -> text))
            Option.when(hunks.size > 1)(hunks.filter(hunk => commits(applied(Vector(hunk))))).filter(_.nonEmpty).map(applied).filter(commits)
          }
        }
      }
  }

  /** The top-level statements of the body of the function `text` defines at `[start, end)`, if it has any. */
  private def statements(language: ProgrammingLanguage, text: String, start: Int, end: Int): Option[Vector[SourceSpan]] = {
    val view = ProgrammingStateConverter.source(text, language)
    view.declarations.allFunctions.find(found => found.span.start == start && found.span.end == end)
      .flatMap(_.body).map(view.blockStatements).filter(_.nonEmpty)
  }
}
