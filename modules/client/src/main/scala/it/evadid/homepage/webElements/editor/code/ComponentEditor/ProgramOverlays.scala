package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.editing.commits.{CodeComponentEditorState, UncommittedChanges}

/** What a [[CodeComponentEditor]] shows over its shown program text, in that text's positions
  * ([[CodeComponentEditorState.written]]): diagnostics, the drafts' changes, gutter notes, green flags, which names
  * lead to a definition and the definitions the exercise locks ([[it.evadid.workbook.interactions.programming.AllowedChanges]]). Each [[FragmentCodeEditor]] shows those within its fragment ([[FragmentRange]]).
  */
final case class ProgramOverlays(
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]],
    changes: Signal[UncommittedChanges],
    lineNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]],
    runFlags: Signal[Seq[CodeMirrorEditor.RunFlag]],
    definitions: Signal[String => Boolean],
    locked: Signal[Seq[SourceSpan]] = Val(Nil))

object ProgramOverlays {
  val none: ProgramOverlays = ProgramOverlays(Val(Nil), Val(UncommittedChanges.none), Val(Nil), Val(Nil), Val(_ => false))
}
