package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaConversionController
import it.evadid.vm.conversion.ConversionChange
import it.evadid.vm.editing.commits.{SourceDiff, UncommittedChanges}
import it.evadid.vm.naming.BeEntityName

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** What the structure editors mark on their state ([[CodeComponentEditorState]]): its drafts (backgrounds), the
  * unreadable code among them (underlined), and what reading the program into the shared tree changes, from the latest
  * `conversion` analysis of what a forced commit writes (gutter notes and diagram entries), drafts included. The drafts'
  * changes are computed locally in a Future at most once per second while the state changes ([[intervalMillis]]), the
  * last one after the changes stop.
  *
  * Positions come in two layouts of the program text: `joined` (the owners joined in order, as fragment editors locate
  * fragments) and `printed` (the full source as shown; Python's puts its imports first). The analysis's spans refer to
  * the program text it analysed, whose lines are mapped to the shown ones (so are other analyses' lines, such as the main
  * methods' green flags: [[joinedLines]], [[printedLines]]); diagram entries are found by definition path
  * ([[UmlClassDiagram.entityOf]]).
  */
final class UncommittedMarks(answer: Signal[CodeComponentEditorState], current: () => CodeComponentEditorState,
    diagram: CodeComponentEditorState => UmlClassDiagram, conversion: Signal[Option[EvaConversionController.Analysed]],
    humanLanguage: Signal[HumanLanguage], unreadableText: Signal[String], transformationText: Signal[String])
    (using sources: FragmentSource[CodeComponentEditorState]) {
  import UncommittedMarks.*

  private val settled: Signal[Settled] = answer.changes.throttle(intervalMillis, leading = false)
    .flatMapSwitch(value => EventStream.fromFuture(Future(settledOf(value))))
    .startWith(settledOf(current()))

  private def settledOf(value: CodeComponentEditorState): Settled = {
    val (committed, shown) = (sources.sources(value.copy(uncommittedChanges = Map.empty)), sources.sources(value))
    val (printedCommitted, printedShown) = (value.fullProgram.text, sources.printed(value))
    Settled(UncommittedChanges.of(sources.language, committed, shown),
      UncommittedChanges.of(sources.language, Seq(printedProgram -> printedCommitted), Seq(printedProgram -> printedShown)),
      UncommittedChanges.text(shown), printedShown)
  }

  /** The uncommitted changes in the joined layout, for fragment editors. */
  val joinedChanges: Signal[UncommittedChanges] = settled.map(_.changes)

  /** The uncommitted changes as marks of the full source. */
  val printedChangeMarks: Signal[Seq[CodeMirrorEditor.ChangeMark]] = settled.map(_.printedChanges.spans.map(span =>
    CodeMirrorEditor.ChangeMark(span.shown.start.offset, span.shown.end.offset, span.kind)))

  /** Unreadable code among the uncommitted changes, underlined: in the joined layout and in the full source. */
  val joinedUnreadable: Signal[Seq[CodeMirrorEditor.Diagnostic]] = unreadable(_.changes)
  val printedUnreadable: Signal[Seq[CodeMirrorEditor.Diagnostic]] = unreadable(_.printedChanges)

  private def unreadable(changes: Settled => UncommittedChanges) = settled.combineWith(unreadableText).map((value, text) =>
    changes(value).unreadable.map(region => CodeMirrorEditor.Diagnostic(region.start.line, Some(region.end.line),
      Some(region.start.column - 1), Some(region.end.column - 1), text, "error")))

  /** What switching editors or languages changes, as gutter notes on the first shown line of each changed element: in
    * the joined layout and in the full source.
    */
  val joinedNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]] = notes(_.joinedShown)
  val printedNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]] = notes(_.printedShown)

  private def described(change: ConversionChange, human: HumanLanguage, text: String): String =
    text.replace("{description}", change.message.getInLanguage(human))

  /** The located reading changes, each on the shown line (in `layout`) of its first line in the analysed text. */
  private def notes(layout: Settled => String): Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    conversion.combineWith(settled, humanLanguage, transformationText).map { (found, value, human, text) =>
      found.flatMap(analysed => analysed.text.map(_ -> analysed.analysis.reading.filter(_.location.nonEmpty))).filter(_._2.nonEmpty)
        .toSeq.flatMap { (analysedText, changes) =>
          val line = shownLine(analysedText, layout(value))
          changes.flatMap(change => change.location.map(at => line(at.span.startLine) -> described(change, human, text))).distinct
            .map((at, message) => CodeMirrorEditor.Diagnostic(at, message = message))
        }
    }.distinct

  /** The shown line, in the joined layout and in the full source, of each line of a program text `analysed` (e.g. the
    * text an analysis read, which drafts typed since then may have shifted).
    */
  def joinedLines(analysed: Signal[String]): Signal[Int => Int] = analysed.combineWith(settled).map((text, value) => shownLine(text, value.joinedShown))
  def printedLines(analysed: Signal[String]): Signal[Int => Int] = analysed.combineWith(settled).map((text, value) => shownLine(text, value.printedShown))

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
}

object UncommittedMarks {
  /** How often, at most, the marks follow a changing answer. */
  val intervalMillis: Int = 1000

  /** The uncommitted changes in both layouts, and the shown text of each layout. */
  private final case class Settled(changes: UncommittedChanges, printedChanges: UncommittedChanges, joinedShown: String,
      printedShown: String)

  /** The shown line (in `shown`) of each line of `analysed`. */
  private def shownLine(analysed: String, shown: String): Int => Int =
    if analysed == shown then identity[Int] else SourceDiff.shownLine(analysed, shown)

  /** The key of the printed program as one source. */
  private val printedProgram = BeEntityName.fromCodeString("program")
}
