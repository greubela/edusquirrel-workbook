package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.vm.editing.commits.{CodeComponentEditorState, UncommittedChanges}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}

/** The source stored under `owner` in a structured answer ([[OwnerSources]]), as an [[OwnerCodeEditor]] shows it. It
  * lies in the printed program where its owner is written ([[CodeComponentEditorState.written]]), which places its
  * lines, diagnostics, change marks and flags.
  */
final case class OwnerText(owner: BeEntityName) {
  def text(state: CodeComponentEditorState)(using sources: OwnerSources): Option[String] = sources.source(state, owner)

  /** `state` with the owner's source replaced by `draft`, and the owner the draft is then stored under. */
  def replace(state: CodeComponentEditorState, draft: String)(using sources: OwnerSources): Option[(CodeComponentEditorState, OwnerText)] =
    text(state).map { _ =>
      val (next, key) = sources.updated(state, owner, draft)
      (next, OwnerText(key))
    }

  /** The printed-program offset of `offset` within the owner's source; `None` while it is written nowhere (empty). */
  def printedOffset(state: CodeComponentEditorState, offset: Int): Option[Int] = state.written.at(owner, offset)

  /** The offset within the owner's source of the printed-program offset `printed`, if it lies in the source. */
  def ownOffset(state: CodeComponentEditorState, printed: Int)(using sources: OwnerSources): Option[Int] =
    state.written.offsetIn(owner, printed).filter(offset => offset >= 0 && text(state).exists(offset <= _.length))

  /** The line of the printed program on which the owner's source starts. */
  def firstLineNumber(state: CodeComponentEditorState): Int =
    printedOffset(state, 0).fold(1)(SourceLines(state.written.text).line(_))

  /** The printed-program offsets of the owner's source's start and end. */
  private def printedBounds(state: CodeComponentEditorState)(using sources: OwnerSources): Option[(Int, Int)] =
    text(state).flatMap(code => printedOffset(state, 0).zip(printedOffset(state, code.length)))

  /** A diagnostic of the printed program in the owner's own lines and columns, if it lies within its source. A
    * diagnostic without columns marks whole lines.
    */
  def localize(state: CodeComponentEditorState, diagnostic: CodeMirrorEditor.Diagnostic)(using sources: OwnerSources): Option[CodeMirrorEditor.Diagnostic] = {
    val printed = state.written.text
    val lines = SourceLines(printed)

    def lineStart(line: Int) = Option.when(line >= 1 && line <= lines.lineCount)(lines.offset(line, 1))

    def lineEnd(line: Int) = lineStart(line + 1).fold(printed.length)(_ - 1)

    val endLine = diagnostic.endLine.getOrElse(diagnostic.line)
    for {
      code <- text(state)
      (first, last) <- printedBounds(state)
      // A whole-line mark keeps only the part of its line within the source.
      from <- lineStart(diagnostic.line).map(start => diagnostic.fromCh.fold(start.max(first))(start + _))
      to <- lineStart(endLine).map(start => diagnostic.toCh.fold(lineEnd(endLine).min(last))(start + _))
      // A whole-line mark of a line before or after the source keeps nothing of it.
      if first <= from && from <= to && to <= last
      localFrom <- ownOffset(state, from)
      // A whole line may end in whitespace its owner's text leaves out.
      localTo <- ownOffset(state, to).orElse(Option.when(diagnostic.toCh.isEmpty)(())
        .flatMap(_ => ownOffset(state, (from until to).findLast(printed(_) > ' ').fold(from)(_ + 1))))
    } yield {
      val own = SourceLines(code)

      def local(offset: Int): (Int, Int) = (own.line(offset), own.column(offset) - 1)

      val ((line, fromCh), (lastLine, toCh)) = (local(localFrom), local(localTo))
      diagnostic.copy(line = line, endLine = Some(lastLine), fromCh = diagnostic.fromCh.map(_ => fromCh), toCh = diagnostic.toCh.map(_ => toCh))
    }
  }

  /** The marks of `changes` (of the printed program) within the owner's source, in its own offsets. */
  def changeMarks(state: CodeComponentEditorState, changes: UncommittedChanges)(using sources: OwnerSources): Seq[CodeMirrorEditor.ChangeMark] =
    printedBounds(state).toSeq.flatMap { (first, last) =>
      changes.spans.flatMap { span =>
        val (from, to) = (span.shown.start.offset.max(first), span.shown.end.offset.min(last))
        Option.when(from <= to && (from < to || span.shown.isEmpty))(()).flatMap(_ =>
          ownOffset(state, from).zip(ownOffset(state, to)).map((localFrom, localTo) => CodeMirrorEditor.ChangeMark(localFrom, localTo, span.kind)))
      }
    }

  /** The parts of `locked` (spans of the printed program) within the owner's source, in its own offsets. */
  def lockedRanges(state: CodeComponentEditorState, locked: Seq[SourceSpan])(using sources: OwnerSources): Seq[(Int, Int)] =
    printedBounds(state).toSeq.flatMap { (first, last) =>
      locked.flatMap { span =>
        val (from, to) = (span.start.max(first), span.end.min(last))
        Option.when(from < to)(()).flatMap(_ => ownOffset(state, from).zip(ownOffset(state, to)))
      }
    }
}
