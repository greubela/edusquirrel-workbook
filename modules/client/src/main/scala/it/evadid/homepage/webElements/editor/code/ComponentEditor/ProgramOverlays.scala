package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.vm.editing.commits.UncommittedChanges

/** What a [[CodeComponentEditor]] shows over its shown program text, in that text's positions
  * ([[CodeComponentEditorState.written]]): diagnostics, the drafts' changes, gutter notes, green flags and which names
  * lead to a definition. The full source shows them as they are, each [[FragmentCodeEditor]] those within its fragment
  * ([[FragmentRange]]).
  */
final case class ProgramOverlays(
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]],
    changes: Signal[UncommittedChanges],
    lineNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]],
    runFlags: Signal[Seq[CodeMirrorEditor.RunFlag]],
    definitions: Signal[String => Boolean]) {
  /** The drafts' changes as marks of the whole shown text. */
  def changeMarks: Signal[Seq[CodeMirrorEditor.ChangeMark]] = changes.map(_.spans.map(span =>
    CodeMirrorEditor.ChangeMark(span.shown.start.offset, span.shown.end.offset, span.kind)))
}

object ProgramOverlays {
  val none: ProgramOverlays = ProgramOverlays(Val(Nil), Val(UncommittedChanges.none), Val(Nil), Val(Nil), Val(_ => false))
}
