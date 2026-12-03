package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentRange, FragmentSource}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Edits the complete source of one class, identified by its name in the answer. Renaming the class in its
  * declaration renames its entry; code typed outside the class (such as a second class) needs the whole program.
  */
final class JavaClassEditor(
    logger: Logger,
    state: Var[ProgrammingStateInternalRepresentation],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil)
) extends FragmentCodeEditor[ProgrammingStateInternalRepresentation, BeEntityName](logger, state, editorConfig, loadingLabel, diagnostics)(using FragmentSource.java) {
  override protected def locate(source: ProgrammingStateInternalRepresentation, name: BeEntityName): Option[FragmentRange] =
    source.definedClasses.get(name).map(text => FragmentRange(name, 0, text.length))
  override protected def identify(source: ProgrammingStateInternalRepresentation, range: FragmentRange, previous: BeEntityName) =
    Some(range.owner)
  /** The class with its imports. */
  override protected def widening(source: ProgrammingStateInternalRepresentation, range: FragmentRange): Option[Scope] =
    ownerWidening(source, range, source.definedClasses.get(range.owner).toSeq.flatMap { text =>
      val declarations = ProgrammingStateConverter.source(text, AppLanguage.Java).declarations
      declarations.topLevelClasses.filterNot(_.library).take(1).map(_.span) ++ declarations.preamble
    })
  override protected def cssClass: String = "java-function-editor__class"
}
