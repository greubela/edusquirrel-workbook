package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaConversionController
import it.evadid.vm.conversion.{ConversionAnalysis, ConversionChange}
import it.evadid.vm.conversion.layer.{PipelineLocation, StructurePath}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.editing.commits.{SourceDiff, UncommittedChanges}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** What the structure editors mark on their state ([[CodeComponentEditorState]]): its drafts (backgrounds), the
  * unreadable code among them (underlined), and what reading the program into the shared tree changes, from the latest
  * `conversion` analysis of what a forced commit writes (gutter notes and diagram entries), drafts included, and, as
  * information, the shared built-ins its lines mean (from the same analysis). The drafts'
  * changes are computed locally in a Future at most once per second while the state changes ([[intervalMillis]]), the
  * last one after the changes stop.
  *
  * Positions are in the printed program, the program text as shown ([[CodeComponentEditorState.written]]); the fragment
  * editors place them in their fragments ([[FragmentRange]]). The analysis's spans refer to the program text it
  * analysed, whose lines are mapped to the shown ones (so are other analyses' lines, such as the main methods' green
  * flags: [[shownLines]]); diagram entries are found by definition path ([[UmlClassDiagram.entityOf]]).
  */
final class UncommittedMarks(state: StrictSignal[CodeComponentEditorState], conversion: Signal[Option[EvaConversionController.Analysed]],
    humanLanguage: Signal[HumanLanguage], unreadableText: Signal[String], clashingText: Signal[String], transformationText: Signal[String],
    intrinsicsText: Signal[String])
  (using sources: FragmentSource) {

  import UncommittedMarks.*

  private val settled: Signal[Settled] = state.changes.throttle(intervalMillis, leading = false)
    .flatMapSwitch(value => EventStream.fromFuture(Future(settledOf(value))))
    .startWith(settledOf(state.now()))

  private def settledOf(value: CodeComponentEditorState): Settled = {
    val written = value.written
    Settled(UncommittedChanges.of(sources.language, value.focused.text, sources.sources(value), written), written.text, value.focus)
  }

  /** The uncommitted changes. */
  val changes: Signal[UncommittedChanges] = settled.map(_.changes)

  /** Unreadable code among the uncommitted changes, underlined. */
  val unreadable: Signal[Seq[CodeMirrorEditor.Diagnostic]] = changes.combineWith(unreadableText).map((found, text) =>
    found.unreadable.map(region => CodeMirrorEditor.Diagnostic(region.start.line, Some(region.end.line),
      Some(region.start.column - 1), Some(region.end.column - 1), text, "error")))

  /** The headers of classes named like another class, whose draft stays uncommitted until renamed, as errors. */
  val clashing: Signal[Seq[CodeMirrorEditor.Diagnostic]] = changes.combineWith(clashingText).map((found, text) =>
    found.clashing.map((region, name) => CodeMirrorEditor.Diagnostic(region.start.line, Some(region.end.line),
      Some(region.start.column - 1), Some(region.end.column - 1), text.replace("{name}", name), "error")))

  /** What switching editors or languages and normalizing change, as gutter notes on the first shown line of each
    * changed element: the located reading changes and the located changes of normalizing (which the commit button
    * offers, [[CodeComponentCommits.Status.Normalize]]), each on the shown line of its first line in the analysed text. With them, as information
    * (severity [[CodeMirrorEditor.Diagnostic.info]]), the shared built-ins each analysed line means, on its shown line.
    */
  val notes: Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    conversion.combineWith(settled, humanLanguage, transformationText, intrinsicsText).map { (found, value, human, text, information) =>
      found.flatMap(analysed => analysed.analysedModule(value.focus).map(_ -> analysed.analysis)).toSeq.flatMap { (module, analysis) =>
        val line = shownLine(module.text, value.shown)

        // Only locations in the shown (focused) module.
        def shown(at: PipelineLocation) = at.module.forall(_ == module.id)

        val changes = (analysis.reading ++ analysis.normalization.toVector.flatMap(_.changes))
          .flatMap(change => change.location.filter(shown).map(at => line(at.span.startLine) -> described(change, human, text))).distinct
          .map((at, message) => CodeMirrorEditor.Diagnostic(at, message = message))
        changes ++ analysis.intrinsics.filter(found => shown(found.location)).map(found => CodeMirrorEditor.Diagnostic(line(found.location.span.startLine),
          message = meaningsText(information, found.uses.map(_.meaning.getInLanguage(human))),
          severity = CodeMirrorEditor.Diagnostic.info))
      }
    }.distinct

  /** The shown line of each line of a program text `analysed` (e.g. the text an analysis read, which drafts typed since
    * then may have shifted).
    */
  def shownLines(analysed: Signal[String]): Signal[Int => Int] = analysed.combineWith(settled).map((text, value) => shownLine(text, value.shown))

  /** The texts of `found` on the shown class diagram's entries, found by the definition holding each; `text` joins an
    * entry's texts in the page's language.
    */
  private def onEntries[A](found: ConversionAnalysis => Seq[A], path: A => Option[StructurePath], text: Signal[String])(
      entry: (Seq[A], HumanLanguage, String) => Seq[String]): Signal[Map[UmlEntityKey, Seq[String]]] =
    conversion.combineWith(state, humanLanguage, text).map { (analysed, value, human, template) =>
      val located = analysed.toSeq.flatMap(current => found(current.analysis)).filter(path(_).nonEmpty)
      if located.isEmpty then Map.empty
      else located.flatMap(item => path(item).flatMap(value.diagram.entityOf).map(_ -> item)).groupMap(_._1)(_._2)
        .view.mapValues(entry(_, human, template)).toMap
    }.distinct

  /** The reading changes on the shown class diagram's entries, found by the definition holding each. */
  val diagramNotes: Signal[Map[UmlEntityKey, Seq[String]]] = onEntries(_.reading, _.path, transformationText)(
    (changes, human, text) => changes.map(described(_, human, text)).distinct)

  /** The shared built-ins the code of the shown class diagram's entries means, found by the definition holding each line:
    * the accessible counterpart of the gutter's information.
    */
  val diagramInformation: Signal[Map[UmlEntityKey, Seq[String]]] = onEntries(_.intrinsics, _.path, intrinsicsText)(
    (lines, human, text) => Seq(meaningsText(text, lines.flatMap(_.uses.map(_.meaning.getInLanguage(human))))))
}

object UncommittedMarks {
  /** How often, at most, the marks follow a changing answer. */
  val intervalMillis: Int = 1000

  /** The uncommitted changes and the shown text they are in. */
  private final case class Settled(changes: UncommittedChanges, shown: String, focus: ModuleId)

  private def described(change: ConversionChange, human: HumanLanguage, text: String): String =
    text.replace("{description}", change.message.getInLanguage(human))

  /** `text` naming the distinct `meanings` of shared built-ins, the first capitalized: `Intrinsic: New list with 3 elements`. */
  private def meaningsText(text: String, meanings: Seq[String]): String =
    text.replace("{meanings}", meanings.distinct.mkString(", ").capitalize)

  /** The shown line (in `shown`) of each line of `analysed`. */
  private def shownLine(analysed: String, shown: String): Int => Int =
    if analysed == shown then identity[Int] else SourceDiff.shownLine(analysed, shown)
}
