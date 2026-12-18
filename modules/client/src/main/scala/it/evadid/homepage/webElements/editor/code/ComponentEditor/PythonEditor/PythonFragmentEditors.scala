package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentSource, OwnerCodeEditor, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName

/** Edits the complete source of the module or of one class, focused on one of its functions. */
final class PythonClassEditor(
    logger: Logger,
    state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none,
    focus: Signal[Option[UmlEntityKey]] = Val(None)
) extends OwnerCodeEditor(logger, state, editorConfig, loadingLabel, overlays, focus)(using FragmentSource.python) {
  /** A class; the module is the whole program's own source and never widens. */
  override protected def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] =
    if owner == PythonMethodEditing.module then Nil
    else ProgrammingStateConverter.source(code, AppLanguage.Python).declarations.topLevelClasses.headOption.map(_.span).toSeq

  /** The module's functions or the class's methods, each with the diagram entry of its name and occurrence. */
  override protected def functions(source: CodeComponentEditorState, owner: BeEntityName, code: String): Seq[(UmlEntityKey, FunctionDeclaration)] = {
    val entries = source.boxOf(owner).toSeq.flatMap(_.functions.map(_.key))
    val found = PythonMethodEditing.functions(code, owner == PythonMethodEditing.module)
    found.flatMap { function =>
      val occurrence = found.filter(_.name == function.name).indexOf(function)
      entries.find(_.member.exists(member => member.name == function.name && member.occurrence == occurrence)).map(_ -> function)
    }
  }
}
