package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.vm.editing.commits.{CodeComponentEditorState, UncommittedChanges}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.SourceLines

/** Characters `[start, end)` of the source stored under `owner` in a structured answer ([[FragmentSource]]). It lies in
  * the printed program where its owner is written ([[CodeComponentEditorState.written]]), which places its lines, diagnostics,
  * change marks and flags.
  */
final case class FragmentRange(owner: BeEntityName, start: Int, end: Int) {
  private def within(source: String): Boolean = start >= 0 && start <= end && end <= source.length

  def text(state: CodeComponentEditorState)(using sources: FragmentSource): Option[String] =
    sources.source(state, owner).filter(within).map(_.substring(start, end))

  /** `state` with this range replaced by `draft`, and the range the draft then occupies. */
  def replace(state: CodeComponentEditorState, draft: String)(using sources: FragmentSource): Option[(CodeComponentEditorState, FragmentRange)] =
    sources.source(state, owner).filter(within).map { source =>
      val (next, key) = sources.updated(state, owner, source.substring(0, start) + draft + source.substring(end))
      (next, FragmentRange(key, start, start + draft.length))
    }

  /** The printed-program offset of `offset` within this fragment; `None` while its owner is written nowhere (empty). */
  def printedOffset(state: CodeComponentEditorState, offset: Int): Option[Int] =
    state.written.at(owner, start + offset)

  /** The offset within this fragment of the printed-program offset `printed`, if it lies in the fragment. */
  def fragmentOffset(state: CodeComponentEditorState, printed: Int): Option[Int] =
    state.written.offsetIn(owner, printed).map(_ - start).filter(offset => offset >= 0 && offset <= end - start)

  /** The line of the printed program on which this fragment starts. */
  def firstLineNumber(state: CodeComponentEditorState): Int =
    printedOffset(state, 0).fold(1)(SourceLines(state.written.text).line(_))

  /** A diagnostic of the printed program in this fragment's own lines and columns, if it lies within the fragment.
    * A diagnostic without columns marks whole lines.
    */
  def localize(state: CodeComponentEditorState, diagnostic: CodeMirrorEditor.Diagnostic)(using sources: FragmentSource): Option[CodeMirrorEditor.Diagnostic] = {
    val printed = state.written.text
    val lines = SourceLines(printed)

    def lineStart(line: Int) = Option.when(line >= 1 && line <= lines.lineCount)(lines.offset(line, 1))

    def lineEnd(line: Int) = lineStart(line + 1).fold(printed.length)(_ - 1)

    val endLine = diagnostic.endLine.getOrElse(diagnostic.line)
    for {
      code <- sources.source(state, owner).filter(within)
      first <- printedOffset(state, 0)
      last <- printedOffset(state, end - start)
      // A whole-line mark keeps only the part of its line within the fragment.
      from <- lineStart(diagnostic.line).map(start => diagnostic.fromCh.fold(start.max(first))(start + _))
      to <- lineStart(endLine).map(start => diagnostic.toCh.fold(lineEnd(endLine).min(last))(start + _))
      // A whole-line mark of a line before or after the fragment keeps nothing of it.
      if first <= from && from <= to && to <= last
      localFrom <- fragmentOffset(state, from)
      // A whole line may end in whitespace its owner's text leaves out.
      localTo <- fragmentOffset(state, to).orElse(Option.when(diagnostic.toCh.isEmpty)(())
        .flatMap(_ => fragmentOffset(state, (from until to).findLast(printed(_) > ' ').fold(from)(_ + 1))))
    } yield {
      val own = SourceLines(code.substring(start, end))

      def local(offset: Int): (Int, Int) = (own.line(offset), own.column(offset) - 1)

      val ((line, fromCh), (lastLine, toCh)) = (local(localFrom), local(localTo))
      diagnostic.copy(line = line, endLine = Some(lastLine), fromCh = diagnostic.fromCh.map(_ => fromCh), toCh = diagnostic.toCh.map(_ => toCh))
    }
  }

  /** The marks of `changes` (of the printed program) within this fragment, in its own offsets. */
  def changeMarks(state: CodeComponentEditorState, changes: UncommittedChanges): Seq[CodeMirrorEditor.ChangeMark] =
    printedOffset(state, 0).zip(printedOffset(state, end - start)).toSeq.flatMap { (first, last) =>
      changes.spans.flatMap { span =>
        val (from, to) = (span.shown.start.offset.max(first), span.shown.end.offset.min(last))
        Option.when(from <= to && (from < to || span.shown.isEmpty))(()).flatMap(_ =>
          fragmentOffset(state, from).zip(fragmentOffset(state, to)).map((localFrom, localTo) => CodeMirrorEditor.ChangeMark(localFrom, localTo, span.kind)))
      }
    }
}
