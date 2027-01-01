package it.evadid.homepage.webElements.editor.code.component

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.vm.code.defining.SharedFunction
import it.evadid.vm.uml.UmlClassDiagram
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.core.datastructures.state.{Freshness, LatestResult, Loadable, LoadableSignals}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath

/** What the worker's analysis (`analyzer`) of a [[CodeComponentEditor]]'s shown program finds: located diagnostics, the
  * «unknown» classes and the main methods; and whether its sources can be read structurally ([[structureReady]]).
  */
final class CodeComponentAnalysis(state: Signal[CodeComponentEditorState], analyzer: ProgramAnalyzer,
    messages: Signal[MessageText => String])(using sources: OwnerSources) {
  /** All modules as shown: an analysis reads the whole program; what it locates is the focused module's. */
  private val program = state.map(_.whole).distinct
  private val analysis = analyzer.latestOf(program)(Right(_))

  /** Whether every source closes its brackets, strings and comments, so that its declarations can be read. */
  val structureReady: Signal[Boolean] = state.map(current => sources.sources(current).forall((_, code) => sources.balanced(code))).distinct

  /** The «unknown» boxes of what the program uses without defining it: the last result stays, marked pending, while
    * the next is analysed.
    */
  val unknownClasses: Signal[UmlStructureSelector.Unknown] = analysis.map { latest =>
    val unknown = latest.value.flatMap(_.unknownDependency)
    UmlStructureSelector.Unknown(unknown.fold(UmlClassDiagram(Nil))(ProgrammingStateConverter.unknownUmlDiagram),
      latest.freshness == Freshness.Pending)
  }

  private val focused = state.map(current => (current.focus, current.text)).distinct

  /** Located diagnostics (unknown names, unreadable statements, …), only while the analysis describes the current source. */
  val warnings: Signal[Seq[CodeMirrorEditor.Diagnostic]] = marked(analysis.combineWith(messages).map {
    case (LatestResult(Some(result), _, Freshness.Current), message) => result.diagnostics.map(found => found -> message(found.message))
    case _ => Nil
  })

  /** The diagnostics of `found` located in the focused module, each with its explanation, as the editor marks them. */
  def marked(found: Signal[Seq[(Diagnostic, String)]]): Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    found.combineWith(focused).map((diagnostics, focus, text) => diagnostics.collect {
      case (diagnostic, explanation) if diagnostic.location.forall(_.module == focus) => CodeMirrorEditor.mark(diagnostic, text, explanation)
    }.flatten)

  /** Whether the last analysis found statements it cannot read: it stays while the next is analysed. */
  val unreadable: Signal[Boolean] = analysis.map(_.value.exists(_.diagnostics.exists(_.kind == DiagnosticKind.Unreadable))).distinct

  /** The shown module's main methods ([[ProgrammingStateConverter.mainEntries]]) with the text they were found in:
    * the last ones stay while the next is analysed and while the source has unfinished brackets, strings or comments
    * (in which none are found).
    */
  val located: Signal[(Vector[MainEntry], String)] = LoadableSignals.latest(analysis.combineWith(focused, structureReady).map {
    case (latest, (focus, text), ready) => text -> readable(latest, ready)(_.mains.filter(_.module == focus))
  })
    .map(kept => kept.value.fold((Vector.empty[MainEntry], ""))(_ -> kept.from)).distinct

  /** The main methods of [[located]]. */
  val mains: Signal[Vector[MainEntry]] = located.map(_._1).distinct

  /** The main methods of every module, which the diagram flags: the last ones stay as [[located]]'s do. */
  val allMains: Signal[Set[StructurePath]] = LoadableSignals.latest(program.combineWith(analysis, structureReady).map(
    (current, latest, ready) => current -> readable(latest, ready)(_.mains.map(_.path).toSet)))
    .map(_.value.getOrElse(Set.empty[StructurePath])).distinct

  /** What the program calls ([[ProgramAnalysis.usedFunctions]]): the last ones stay as [[located]]'s do. */
  val usedFunctions: Signal[Set[SharedFunction]] = LoadableSignals.latest(program.combineWith(analysis, structureReady).map(
    (current, latest, ready) => current -> readable(latest, ready)(_.usedFunctions)))
    .map(_.value.getOrElse(Set.empty[SharedFunction])).distinct

  /** The status of `view` of the current program's analysis while its sources can be read: pending while they cannot,
    * since no declarations are found in them then, so that the last result stays.
    */
  private def readable[A](latest: LatestResult[ProgrammingState, ProgramAnalysis], ready: Boolean)(view: ProgramAnalysis => A)
    : Loadable[Either[MessageText, A]] = latest match {
    case LatestResult(Some(result), _, Freshness.Current) if ready => Loadable.Ready(Right(view(result)))
    case LatestResult(_, _, Freshness.Outdated(reason)) if ready => Loadable.Ready(Left(reason))
    case _ => Loadable.Pending
  }
}
