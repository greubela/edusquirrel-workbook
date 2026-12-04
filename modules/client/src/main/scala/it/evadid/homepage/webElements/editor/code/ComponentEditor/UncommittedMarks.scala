package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaConversionController
import it.evadid.vm.conversion.ConversionChange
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
final class UncommittedMarks(answer: Signal[CodeComponentEditorState], current: () => CodeComponentEditorState,
    diagram: CodeComponentEditorState => UmlClassDiagram, conversion: Signal[Option[EvaConversionController.Analysed]],
    humanLanguage: Signal[HumanLanguage], unreadableText: Signal[String], transformationText: Signal[String],
    intrinsicsText: Signal[String])
    (using sources: FragmentSource[CodeComponentEditorState]) {
  import UncommittedMarks.*

  private val settled: Signal[Settled] = answer.changes.throttle(intervalMillis, leading = false)
    .flatMapSwitch(value => EventStream.fromFuture(Future(settledOf(value))))
    .startWith(settledOf(current()))

  private def settledOf(value: CodeComponentEditorState): Settled = {
    val written = sources.written(value)
    Settled(UncommittedChanges.of(sources.language, value.fullProgram.text, sources.sources(value), written), written.text)
  }

  /** The uncommitted changes. */
  val changes: Signal[UncommittedChanges] = settled.map(_.changes)

  /** The uncommitted changes as marks of the full source. */
  val changeMarks: Signal[Seq[CodeMirrorEditor.ChangeMark]] = changes.map(_.spans.map(span =>
    CodeMirrorEditor.ChangeMark(span.shown.start.offset, span.shown.end.offset, span.kind)))

  /** Unreadable code among the uncommitted changes, underlined. */
  val unreadable: Signal[Seq[CodeMirrorEditor.Diagnostic]] = changes.combineWith(unreadableText).map((found, text) =>
    found.unreadable.map(region => CodeMirrorEditor.Diagnostic(region.start.line, Some(region.end.line),
      Some(region.start.column - 1), Some(region.end.column - 1), text, "error")))

  private def described(change: ConversionChange, human: HumanLanguage, text: String): String =
    text.replace("{description}", change.message.getInLanguage(human))

  /** What switching editors or languages changes, as gutter notes on the first shown line of each changed element: the
    * located reading changes, each on the shown line of its first line in the analysed text. With them, as information
    * (severity [[CodeMirrorEditor.Diagnostic.info]]), the shared built-ins each analysed line means, on its shown line.
    */
  val notes: Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    conversion.combineWith(settled, humanLanguage, transformationText, intrinsicsText).map { (found, value, human, text, information) =>
      found.flatMap(analysed => analysed.text.map(_ -> analysed.analysis)).toSeq.flatMap { (analysedText, analysis) =>
        val line = shownLine(analysedText, value.shown)
        val changes = analysis.reading.flatMap(change => change.location.map(at => line(at.span.startLine) -> described(change, human, text))).distinct
          .map((at, message) => CodeMirrorEditor.Diagnostic(at, message = message))
        changes ++ analysis.intrinsics.map(found => CodeMirrorEditor.Diagnostic(line(found.location.span.startLine),
          message = information.replace("{meanings}", found.uses.map(_.meaning.getInLanguage(human)).distinct.mkString(", ")),
          severity = CodeMirrorEditor.Diagnostic.info))
      }
    }.distinct

  /** The shown line of each line of a program text `analysed` (e.g. the text an analysis read, which drafts typed since
    * then may have shifted).
    */
  def shownLines(analysed: Signal[String]): Signal[Int => Int] = analysed.combineWith(settled).map((text, value) => shownLine(text, value.shown))

  /** The reading changes on the shown class diagram's entries, found by the definition holding each. */
  val diagramNotes: Signal[Map[UmlEntityKey, Seq[String]]] =
    conversion.combineWith(answer, humanLanguage, transformationText).map { (found, value, human, text) =>
      val changes = found.toSeq.flatMap(_.analysis.reading).filter(_.path.nonEmpty)
      if changes.isEmpty then Map.empty
      else {
        val shown = diagram(value)
        changes.flatMap(change => change.path.flatMap(shown.entityOf).map(_ -> described(change, human, text)))
          .groupMap(_._1)(_._2).view.mapValues(_.distinct).toMap
      }
    }.distinct

  /** The shared built-ins the code of the shown class diagram's entries means, found by the definition holding each line:
    * the accessible counterpart of the gutter's information.
    */
  val diagramInformation: Signal[Map[UmlEntityKey, Seq[String]]] =
    conversion.combineWith(answer, humanLanguage, intrinsicsText).map { (found, value, human, text) =>
      val lines = found.toSeq.flatMap(_.analysis.intrinsics).filter(_.path.nonEmpty)
      if lines.isEmpty then Map.empty
      else {
        val shown = diagram(value)
        lines.flatMap(line => line.path.flatMap(shown.entityOf).map(_ -> line.uses.map(_.meaning.getInLanguage(human))))
          .groupMap(_._1)(_._2).view.mapValues(meanings => Seq(text.replace("{meanings}", meanings.flatten.distinct.mkString(", ")))).toMap
      }
    }.distinct
}

object UncommittedMarks {
  /** How often, at most, the marks follow a changing answer. */
  val intervalMillis: Int = 1000

  /** The uncommitted changes and the shown text they are in. */
  private final case class Settled(changes: UncommittedChanges, shown: String)

  /** The shown line (in `shown`) of each line of `analysed`. */
  private def shownLine(analysed: String, shown: String): Int => Int =
    if analysed == shown then identity[Int] else SourceDiff.shownLine(analysed, shown)
}
