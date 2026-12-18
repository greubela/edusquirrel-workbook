package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.analysis.SourceWarning
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath

/** What the worker's analysis (`analyzer`) of a [[CodeComponentEditor]]'s shown program finds: located warnings, the
  * «unknown» classes and the main methods; and whether its sources can be read structurally ([[structureReady]]).
  */
final class CodeComponentAnalysis(state: Signal[CodeComponentEditorState], analyzer: ProgramAnalyzer,
    warningTexts: Signal[Map[SourceWarning.Kind, String]])(using sources: FragmentSource) {
  /** All modules as shown: an analysis reads the whole program; what it locates is the focused module's. */
  private val program = state.map(_.whole).distinct
  private val analysis = analyzer.statusOf(program)

  /** Whether every source closes its brackets, strings and comments, so that its declarations can be read. */
  val structureReady: Signal[Boolean] = state.map(current => sources.sources(current).forall((_, code) => sources.balanced(code))).distinct

  /** The «unknown» boxes of what the program uses without defining it: the last result stays, marked pending, while
    * the next is analysed.
    */
  val unknownClasses: Signal[UmlStructureSelector.Unknown] =
    ProgramAnalyzer.latest(analysis, Option.empty[BeUnknownDependency])(_.unknownDependency)
      .combineWith(analysis.map(_ == Status.Pending))
      .map((unknown, pending) => UmlStructureSelector.Unknown(unknown.fold(UmlClassDiagram(Nil))(ProgrammingStateConverter.unknownUmlDiagram), pending))

  /** Located warnings (unknown dependencies, unreadable statements), only while the analysis describes the current source. */
  val warnings: Signal[Seq[CodeMirrorEditor.Diagnostic]] = analysis.combineWith(warningTexts).map {
    case (Status.Ready(result), texts) => result.warnings.map(warning =>
      CodeMirrorEditor.mark(warning, texts(warning.kind).replace("{name}", warning.subject)))
    case _ => Nil
  }

  /** Whether the last analysis found statements it cannot read: it stays while the next is analysed. */
  val unreadable: Signal[Boolean] = ProgramAnalyzer.latest(analysis, false)(_.warnings.exists(_.kind == SourceWarning.Kind.Unreadable)).distinct

  /** The shown module's main methods ([[ProgrammingStateConverter.mainEntries]]) with the text they were found in:
    * the last ones stay while the next is analysed and while the source has unfinished brackets, strings or comments
    * (in which none are found).
    */
  val located: Signal[(Vector[MainEntry], String)] = ProgramAnalyzer.latest(
    analysis.combineWith(state.map(current => (current.focus, current.text)).distinct, structureReady).map {
      case (Status.Ready(result), (focus, text), true) => Status.Ready(result.mains.filter(_.module == focus) -> text)
      case (Status.Failed(reason), _, true) => Status.Failed(reason)
      case _ => Status.Pending
    }, (Vector.empty[MainEntry], ""))(identity).distinct

  /** The main methods of [[located]]. */
  val mains: Signal[Vector[MainEntry]] = located.map(_._1).distinct

  /** The main methods of every module, which the diagram flags: the last ones stay as [[located]]'s do. */
  val allMains: Signal[Set[StructurePath]] = ProgramAnalyzer.latest(
    analysis.combineWith(structureReady).map {
      case (Status.Ready(result), true) => Status.Ready(result.mains.map(_.path).toSet)
      case (Status.Failed(reason), true) => Status.Failed(reason)
      case _ => Status.Pending
    }, Set.empty[StructurePath])(identity).distinct
}
