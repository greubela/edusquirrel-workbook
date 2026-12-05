package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentRange, FragmentSource, MemberCodeEditor, OwnerCodeEditor, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName

/** Edits one function of the module or a method of a class. Any code typed before or after the function needs its
  * module or class, which then shows the whole draft.
  */
final class PythonFunctionEditor(
    logger: Logger,
    state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none
) extends MemberCodeEditor[CodeComponentEditorState, PythonFunctionEditor.Function](logger, state, editorConfig, loadingLabel, overlays)(using FragmentSource.python) {
  import PythonFunctionEditor.Function

  private def functions(source: CodeComponentEditorState, owner: BeEntityName) =
    FragmentSource.python.source(source, owner).toVector.flatMap(PythonMethodEditing.functions(_, owner == PythonMethodEditing.module))

  override protected def locate(source: CodeComponentEditorState, function: Function): Option[FragmentRange] =
    functions(source, function.owner).filter(_.name == function.name).lift(function.occurrence)
      .map(found => FragmentRange(function.owner, found.span.start, found.span.end))

  /** The functions starting in `range`. */
  private def drafted(source: CodeComponentEditorState, range: FragmentRange): Vector[FunctionDeclaration] =
    functions(source, range.owner).filter(found => found.span.start >= range.start && found.span.start < range.end.max(range.start + 1))

  /** The function the draft now holds, if it holds only that one. */
  override protected def identify(source: CodeComponentEditorState, range: FragmentRange, previous: Function): Option[Function] =
    drafted(source, range) match {
      case Vector(found) if onlyTriviaAround(source, range, Seq(found.span)) =>
        Some(Function(range.owner, found.name, functions(source, range.owner).filter(_.name == found.name).indexOf(found)))
      case _ => None
    }

  override protected def members(source: CodeComponentEditorState, range: FragmentRange): Seq[SourceSpan] =
    drafted(source, range).map(_.span)
}

object PythonFunctionEditor {
  /** The `occurrence`-th function named `name` of the module or class stored under `owner`. */
  final case class Function(owner: BeEntityName, name: String, occurrence: Int)
}

/** Edits the complete source of the module or of one class. */
final class PythonClassEditor(
    logger: Logger,
    state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none
) extends OwnerCodeEditor[CodeComponentEditorState](logger, state, editorConfig, loadingLabel, overlays)(using FragmentSource.python) {
  /** A class; the module is the whole program's own source and never widens. */
  override protected def declaration(owner: BeEntityName, code: String): Seq[SourceSpan] =
    if owner == PythonMethodEditing.module then Nil
    else ProgrammingStateConverter.source(code, AppLanguage.Python).declarations.topLevelClasses.headOption.map(_.span).toSeq
}
