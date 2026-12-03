package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentRange, FragmentSource}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceText
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Edits one function of the module or a method of a class, shown without its class indentation. Any code typed
  * before or after the function needs its module or class, which then shows the whole draft.
  */
final class PythonFunctionEditor(
    logger: Logger,
    state: Var[ProgrammingStateInternalRepresentation],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil)
) extends FragmentCodeEditor[ProgrammingStateInternalRepresentation, PythonFunctionEditor.Function](logger, state, editorConfig, loadingLabel, diagnostics)(using FragmentSource.python) {
  import PythonFunctionEditor.Function

  private def functions(source: ProgrammingStateInternalRepresentation, owner: BeEntityName) =
    PythonMethodEditing.source(source, owner).toVector.flatMap(PythonMethodEditing.functions(_, owner == PythonMethodEditing.module))

  override protected def locate(source: ProgrammingStateInternalRepresentation, function: Function): Option[FragmentRange] =
    functions(source, function.owner).filter(_.name == function.name).lift(function.occurrence)
      .map(found => FragmentRange(function.owner, found.span.start, found.span.end))

  /** The functions starting in `range`. */
  private def drafted(source: ProgrammingStateInternalRepresentation, range: FragmentRange): Vector[FunctionDeclaration] =
    functions(source, range.owner).filter(found => found.span.start >= range.start && found.span.start < range.end.max(range.start + 1))

  /** The function the draft now holds, if it holds only that one. */
  override protected def identify(source: ProgrammingStateInternalRepresentation, range: FragmentRange, previous: Function): Option[Function] =
    drafted(source, range) match {
      case Vector(found) if onlyTriviaAround(source, range, Seq(found.span)) =>
        Some(Function(range.owner, found.name, functions(source, range.owner).filter(_.name == found.name).indexOf(found)))
      case _ => None
    }

  override protected def widening(source: ProgrammingStateInternalRepresentation, range: FragmentRange): Option[Scope] =
    memberWidening(source, range, drafted(source, range).map(_.span))

  override protected def present(stored: String): String = SourceText.dedent(stored)
  override protected def store(draft: String, stored: String): String = SourceText.indentedLike(draft, stored)
  override protected def cssClass: String = "java-function-editor__method"
}

object PythonFunctionEditor {
  /** The `occurrence`-th function named `name` of the module or class stored under `owner`. */
  final case class Function(owner: BeEntityName, name: String, occurrence: Int)
}

/** Edits the complete source of the module or of one class; renaming a class in its declaration renames its entry.
  * Code typed outside the class, such as a second class, needs the whole program.
  */
final class PythonClassEditor(
    logger: Logger,
    state: Var[ProgrammingStateInternalRepresentation],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil)
) extends FragmentCodeEditor[ProgrammingStateInternalRepresentation, BeEntityName](logger, state, editorConfig, loadingLabel, diagnostics)(using FragmentSource.python) {
  override protected def locate(source: ProgrammingStateInternalRepresentation, owner: BeEntityName): Option[FragmentRange] =
    PythonMethodEditing.source(source, owner).map(text => FragmentRange(owner, 0, text.length))
  override protected def identify(source: ProgrammingStateInternalRepresentation, range: FragmentRange, previous: BeEntityName) = Some(range.owner)
  /** A class; the module is the whole program's own source. */
  override protected def widening(source: ProgrammingStateInternalRepresentation, range: FragmentRange): Option[Scope] =
    ownerWidening(source, range, PythonMethodEditing.source(source, range.owner).filter(_ => range.owner != PythonMethodEditing.module).toSeq
      .flatMap(code => ProgrammingStateConverter.source(code, AppLanguage.Python).declarations.topLevelClasses.headOption.map(_.span)))
  override protected def cssClass: String = "java-function-editor__class"
}
