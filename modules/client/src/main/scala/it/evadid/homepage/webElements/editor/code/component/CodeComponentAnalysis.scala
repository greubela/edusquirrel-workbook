package it.evadid.homepage.webElements.editor.code.component

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.vm.uml.UmlClassDiagram
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath

/** What the worker's analysis (`analyzer`) of a [[CodeComponentEditor]]'s shown program finds: located diagnostics, the
  * «unknown» classes and the main methods; and whether its sources can be read structurally ([[structureReady]]).
  */
final class CodeComponentAnalysis(state: Signal[CodeComponentEditorState], analyzer: ProgramAnalyzer,
    messages: Signal[MessageText => String])(using sources: OwnerSources) {
  /** All modules as shown: an analysis reads the whole program; what it locates is the focused module's. */
  private val program = state.map(_.whole).distinct
  private val analysis = analyzer.statusOf(program)

  /** Whether every source closes its brackets, strings and comments, so that its declarations can be read. */
  val structureReady: Signal[Boolean] = state.map(current => sources.sources(current).forall((_, code) => sources.balanced(code))).distinct

  /** The «unknown» boxes of what the program uses without defining it: the last result stays, marked pending, while
    * the next is analysed.
    */
  val unknownClasses: Signal[UmlStructureSelector.Unknown] =
    LoadableSignals.lastReady(analysis, Option.empty[BeUnknownDependency])(_.unknownDependency)
      .combineWith(analysis.map(_ == Loadable.Pending))
      .map((unknown, pending) => UmlStructureSelector.Unknown(unknown.fold(UmlClassDiagram(Nil))(ProgrammingStateConverter.unknownUmlDiagram), pending))

  private val focused = state.map(current => (current.focus, current.text)).distinct

  /** Located diagnostics (unknown names, unreadable statements, …), only while the analysis describes the current source. */
  val warnings: Signal[Seq[CodeMirrorEditor.Diagnostic]] = marked(analysis.combineWith(messages).map {
    case (Loadable.Ready(result), message) => result.diagnostics.map(found => found -> message(found.message))
    case _ => Nil
  })

  /** The diagnostics of `found` located in the focused module, each with its explanation, as the editor marks them. */
  def marked(found: Signal[Seq[(Diagnostic, String)]]): Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    found.combineWith(focused).map((diagnostics, focus, text) => diagnostics.collect {
      case (diagnostic, explanation) if diagnostic.location.forall(_.module == focus) => CodeMirrorEditor.mark(diagnostic, text, explanation)
    }.flatten)

  /** Whether the last analysis found statements it cannot read: it stays while the next is analysed. */
  val unreadable: Signal[Boolean] = LoadableSignals.lastReady(analysis, false)(_.diagnostics.exists(_.kind == DiagnosticKind.Unreadable)).distinct

  /** The shown module's main methods ([[ProgrammingStateConverter.mainEntries]]) with the text they were found in:
    * the last ones stay while the next is analysed and while the source has unfinished brackets, strings or comments
    * (in which none are found).
    */
  val located: Signal[(Vector[MainEntry], String)] = LoadableSignals.lastReady(
    analysis.combineWith(state.map(current => (current.focus, current.text)).distinct, structureReady).map {
      case (Loadable.Ready(result), (focus, text), true) => Loadable.Ready(result.mains.filter(_.module == focus) -> text)
      case (failed: Loadable.Failed, _, true) => failed
      case _ => Loadable.Pending
    }, (Vector.empty[MainEntry], ""))(identity).distinct

  /** The main methods of [[located]]. */
  val mains: Signal[Vector[MainEntry]] = located.map(_._1).distinct

  /** The main methods of every module, which the diagram flags: the last ones stay as [[located]]'s do. */
  val allMains: Signal[Set[StructurePath]] = LoadableSignals.lastReady(
    analysis.combineWith(structureReady).map {
      case (Loadable.Ready(result), true) => Loadable.Ready(result.mains.map(_.path).toSet)
      case (failed: Loadable.Failed, true) => failed
      case _ => Loadable.Pending
    }, Set.empty[StructurePath])(identity).distinct
}
