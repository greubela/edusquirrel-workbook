package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentSource, OwnerCodeEditor, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.conversion.layer.{FunctionDeclaration, SourceSpan}
import it.evadid.vm.editing.text.JavaMethodEditing
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.vm.naming.BeEntityName

/** Edits the complete source of one Java class with the text before it, identified by its name in the answer, focused
  * on one of its methods.
  */
final class JavaClassEditor(
    logger: Logger,
    state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none,
    focus: Signal[Option[UmlEntityKey]] = Val(None)
) extends OwnerCodeEditor(logger, state, editorConfig, loadingLabel, overlays, focus)(using FragmentSource.java) {
  /** The class with its imports. */
  override protected def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] = {
    val declarations = ProgrammingStateConverter.source(code, AppLanguage.Java).declarations
    declarations.topLevelClasses.filterNot(_.library).take(1).map(_.span) ++ declarations.preamble
  }

  /** The methods and constructors with a body, each with the diagram entry showing the same code. */
  override protected def functions(source: CodeComponentEditorState, owner: BeEntityName, code: String): Seq[(UmlEntityKey, FunctionDeclaration)] = {
    val entries = source.boxOf(owner).toSeq.flatMap(_.functions)
    JavaMethodEditing.discover(code, owner).flatMap(_.functions)
      .flatMap(method => entries.find(_.code.trim == method.code.trim).map(_.key -> method))
  }
}
