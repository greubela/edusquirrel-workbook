package it.evadid.vm.editing.commits

import it.evadid.vm.editing.text.OwnerSources
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceSpan

/** Committing an editor's view of a program: the changes between the committed sources and the edited ones, at whole
  * methods, owners (classes, Python's module) or the whole program, each with its [[CommitSize]]. Sources are the
  * owners' texts in program order, keyed by owner (Java classes; Python classes and module).
  */
object ProgramCommits {
  type Sources = Seq[(BeEntityName, String)]

  /** `committed` with the changes towards `edited` of size up to `upTo` applied. */
  def committed(language: ProgrammingLanguage, committed: Sources, edited: Sources, upTo: CommitSize): Sources =
    if committed.map(_._1) != edited.map(_._1) then
      if programSize(language, edited) <= upTo then edited else committed
    else committed.zip(edited).map { case ((owner, before), (_, after)) =>
      owner -> (if before == after then before else ownerCommitted(language, before, after, upTo))
    }

  /** The largest size among the changes from `committed` to `edited`; `None` when they are equal. */
  def largest(language: ProgrammingLanguage, committed: Sources, edited: Sources): Option[CommitSize] =
    CommitSize.values.find(size => this.committed(language, committed, edited, size) == edited)
      .orElse(Option.when(committed != edited)(CommitSize.Impossible))

  private def programSize(language: ProgrammingLanguage, edited: Sources): CommitSize =
    if edited.exists((_, text) => !readable(language, text)) then CommitSize.Unreadable else CommitSize.Easy

  extension (size: CommitSize) private def <=(other: CommitSize): Boolean = size.ordinal <= other.ordinal

  /** An owner's text with its methods cut out (`skeleton`), and its methods' identities and spans in order. */
  private final case class Outline(skeleton: String, methods: Vector[(String, SourceSpan)])

  private def ownerCommitted(language: ProgrammingLanguage, before: String, after: String, upTo: CommitSize): String =
    (outline(language, before), outline(language, after)) match {
      case (Some(old), Some(now)) if old.skeleton == now.skeleton && old.methods.map(_._1) == now.methods.map(_._1) =>
        // Replacing from the last method keeps the earlier methods' offsets.
        old.methods.indices.reverse.foldLeft(before) { (text, index) =>
          val (span, edited) = (old.methods(index)._2, now.methods(index)._2.text(after))
          if span.text(before) == edited || !(methodSize(language, before, old, span, edited) <= upTo) then text
          else text.substring(0, span.start) + edited + text.substring(span.end)
        }
      case (Some(old), _) if changedWithin(before, after, old).nonEmpty =>
        // Text changed only inside one method, which may now read differently (e.g. swallowing the next method).
        val span = changedWithin(before, after, old).get
        val edited = after.substring(span.start, span.end + after.length - before.length)
        if methodSize(language, before, old, span, edited) <= upTo then after else before
      case _ => if (if readable(language, after) then CommitSize.Easy else CommitSize.Unreadable) <= upTo then after else before
    }

  /** The method of `old` (the outline of `before`) that holds all of the text changed in `after`, if one does; text
    * added right after a method (at the end of a Python class) is the owner's.
    */
  private def changedWithin(before: String, after: String, old: Outline): Option[SourceSpan] = {
    val prefix = before.iterator.zip(after.iterator).takeWhile(_ == _).size
    val suffix = before.reverseIterator.zip(after.reverseIterator).takeWhile(_ == _).size.min(before.length - prefix).min(after.length - prefix)
    old.methods.map(_._2).find(span => span.start <= prefix && prefix < span.end && before.length - suffix <= span.end)
  }

  private def methodSize(language: ProgrammingLanguage, before: String, old: Outline, span: SourceSpan, edited: String): CommitSize = {
    val candidate = before.substring(0, span.start) + edited + before.substring(span.end)
    outline(language, candidate) match {
      case Some(read) if read.skeleton == old.skeleton && read.methods.map(_._1) == old.methods.map(_._1) =>
        if readable(language, edited, within = read.methods.find(_._2.start == span.start).map(_._2), whole = candidate)
        then CommitSize.Easy else CommitSize.Unreadable
      case _ => CommitSize.Impossible
    }
  }

  /** Whether `text`, or the part of `whole` at `within`, holds nothing the grammar cannot read. */
  private def readable(language: ProgrammingLanguage, text: String, within: Option[SourceSpan] = None, whole: String = ""): Boolean =
    within.fold(OwnerSources.unreadableSpans(language, text).isEmpty)(span => !OwnerSources.unreadableSpans(language, whole).exists(span.contains))

  private def outline(language: ProgrammingLanguage, text: String): Option[Outline] =
    OwnerSources.methods(language, text).map { found =>
      val skeleton = found.foldRight(text)((method, rest) => rest.substring(0, method._2.start) + "\u0000" + rest.substring(method._2.end))
      Outline(skeleton, found)
    }
}
