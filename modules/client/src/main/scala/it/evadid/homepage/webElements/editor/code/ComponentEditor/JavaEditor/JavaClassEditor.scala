package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentSource, OwnerCodeEditor, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.naming.BeEntityName

/** Edits the complete source of one Java class with the text before it, identified by its name in the answer. */
final class JavaClassEditor(
    logger: Logger,
    state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none
) extends OwnerCodeEditor[CodeComponentEditorState](logger, state, editorConfig, loadingLabel, overlays)(using FragmentSource.java) {
  /** The class with its imports. */
  override protected def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] = {
    val declarations = ProgrammingStateConverter.source(code, AppLanguage.Java).declarations
    declarations.topLevelClasses.filterNot(_.library).take(1).map(_.span) ++ declarations.preamble
  }
}
