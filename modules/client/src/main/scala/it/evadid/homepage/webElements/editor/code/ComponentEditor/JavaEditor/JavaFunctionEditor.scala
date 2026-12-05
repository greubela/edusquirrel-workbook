package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import it.evadid.vm.editing.text.JavaMethodEditing
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentRange, FragmentSource, MemberCodeEditor, ProgramOverlays}
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.naming.BeEntityName

/** Edits one method or constructor, identified by its class (or a `.jsh` module's module code) and signature. */
final class JavaFunctionEditor(
    logger: Logger,
    state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none
) extends MemberCodeEditor[CodeComponentEditorState, JavaFunctionEditor.Function](logger, state, editorConfig, loadingLabel, overlays)(using FragmentSource.java) {
  import JavaFunctionEditor.Function
  import JavaMethodEditing.*

  override protected def locate(source: CodeComponentEditorState, function: Function): Option[FragmentRange] =
    FragmentSource.java.source(source, function.className)
      .flatMap(text => findSelection(discover(text, function.className), function.method)
        .map(method => FragmentRange(function.className, SourceText.indentationStart(text, method.span.start), method.span.end)))
  override protected def identify(source: CodeComponentEditorState, range: FragmentRange, previous: Function) =
    FragmentSource.java.source(source, range.owner)
      .flatMap(text => findEditedMethod(text, discover(text, range.owner), previous.method, MethodRange(range.start, range.end)))
      .map(Function(range.owner, _))

  /** The complete outermost methods within the draft; code a declaration does not end yet (such as a word before a
    * method's modifiers) belongs to the method after it.
    */
  override protected def members(source: CodeComponentEditorState, range: FragmentRange): Seq[SourceSpan] = {
    val inside = FragmentSource.java.source(source, range.owner).toVector.flatMap(text =>
      ProgrammingStateConverter.source(text, AppLanguage.Java).declarations.allFunctions.filter(method => range.start <= method.span.start && method.span.end <= range.end))
    inside.filterNot(method => inside.exists(outer => outer != method && outer.span.contains(method.span))).map(_.span)
  }
}

object JavaFunctionEditor {
  /** A method of the class (or module code) stored under `className`; its offsets are relative to that owner's source. */
  final case class Function(className: BeEntityName, method: FunctionDeclaration)

  /** The method of the owner `className` whose declaration is `code`, ignoring surrounding whitespace. */
  def find(source: CodeComponentEditorState, className: BeEntityName, code: String): Option[Function] =
    FragmentSource.java.source(source, className).flatMap(text => JavaMethodEditing.discover(text, className).flatMap(_.functions)
      .find(method => method.code.trim == code.trim)).map(Function(className, _))
}
