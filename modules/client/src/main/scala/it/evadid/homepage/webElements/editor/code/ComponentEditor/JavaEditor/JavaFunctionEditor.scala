package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import it.evadid.vm.editing.text.JavaMethodEditing
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentRange, FragmentSource}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.vm.parsing.source.SourceText
import it.evadid.util.logging.Logger
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Edits one method or constructor, identified by its class and signature. */
final class JavaFunctionEditor(
    logger: Logger,
    state: Var[ProgrammingStateInternalRepresentation],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil)
) extends FragmentCodeEditor[ProgrammingStateInternalRepresentation, JavaFunctionEditor.Function](logger, state, editorConfig, loadingLabel, diagnostics)(using FragmentSource.java) {
  import JavaFunctionEditor.Function
  import JavaMethodEditing.*

  override protected def locate(source: ProgrammingStateInternalRepresentation, function: Function): Option[FragmentRange] =
    source.definedClasses.get(function.className)
      .flatMap(text => findSelection(discover(text), function.method)
        .map(method => FragmentRange(function.className, SourceText.indentationStart(text, method.span.start), method.span.end)))
  override protected def identify(source: ProgrammingStateInternalRepresentation, range: FragmentRange, previous: Function) =
    source.definedClasses.get(range.owner)
      .flatMap(text => findEditedMethod(text, discover(text), previous.method, MethodRange(range.start, range.end)))
      .map(Function(range.owner, _))

  /** The complete outermost methods within the draft; code a declaration does not end yet (such as a word before a
    * method's modifiers) belongs to the method after it.
    */
  override protected def widening(source: ProgrammingStateInternalRepresentation, range: FragmentRange): Option[Scope] = {
    val inside = source.definedClasses.get(range.owner).toVector.flatMap(text =>
      ProgrammingStateConverter.source(text, AppLanguage.Java).declarations.allFunctions.filter(method => range.start <= method.span.start && method.span.end <= range.end))
    memberWidening(source, range, inside.filterNot(method => inside.exists(outer => outer != method && outer.span.contains(method.span))).map(_.span))
  }
  /** The method is shown without its class indentation and stored with it, like a Python method. */
  override protected def present(stored: String): String = SourceText.dedent(stored)
  override protected def store(draft: String, stored: String): String = SourceText.indentedLike(draft, stored)
  override protected def cssClass: String = "java-function-editor__method"
}

object JavaFunctionEditor {
  /** A method of the class stored under `className`; its offsets are relative to that class's source. */
  final case class Function(className: BeEntityName, method: FunctionDeclaration)

  /** The method of class `className` whose declaration is `code`, ignoring surrounding whitespace. */
  def find(source: ProgrammingStateInternalRepresentation, className: BeEntityName, code: String): Option[Function] =
    source.definedClasses.get(className).flatMap(text => JavaMethodEditing.discover(text).flatMap(_.functions)
      .find(method => method.code.trim == code.trim)).map(Function(className, _))
}
