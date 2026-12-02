package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.vm.editing.commits.{SourceDiff, UncommittedChanges}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.ProgramTransformations

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** What the structure editors mark on a structured answer `S`: its uncommitted changes (backgrounds), the unreadable code
  * among them (underlined), and its recorded [[ProgramTransformations]] (gutter notes and diagram entries). The changes
  * are computed locally in a Future at most once per second while the answer changes ([[intervalMillis]]), the last one
  * after the changes stop.
  *
  * Positions come in two layouts of the program text: `joined` (the owners joined in order, as fragment editors locate
  * fragments) and `printed` (the full source as shown; Python's puts its imports first). Recorded transformations refer
  * to the committed printed program.
  */
final class UncommittedMarks[S](answer: Signal[S], current: () => S, diagram: S => UmlClassDiagram,
    transformations: Signal[Option[ProgramTransformations]], humanLanguage: Signal[HumanLanguage],
    unreadableText: Signal[String], transformationText: Signal[String])(using sources: FragmentSource[S]) {
  import UncommittedMarks.*

  private val settled: Signal[Settled] = answer.changes.throttle(intervalMillis, leading = false)
    .flatMapSwitch(value => EventStream.fromFuture(Future(settledOf(value))))
    .startWith(settledOf(current()))

  private def settledOf(value: S): Settled = {
    val (committed, shown) = (sources.sources(value), sources.sources(sources.edited(value)))
    val (printedCommitted, printedShown) = (sources.printed(value), sources.printed(sources.edited(value)))
    Settled(UncommittedChanges.of(sources.language, committed, shown),
      UncommittedChanges.of(sources.language, Seq(printedProgram -> printedCommitted), Seq(printedProgram -> printedShown)),
      SourceDiff.shownLine(printedCommitted, UncommittedChanges.text(shown)),
      if printedCommitted == printedShown then identity else SourceDiff.shownLine(printedCommitted, printedShown))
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

  /** What switching editors or languages changes, as gutter notes on the first shown line of each replaced element: in
    * the joined layout and in the full source.
    */
  val joinedNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]] = notes(_.joinedLine)
  val printedNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]] = notes(_.printedLine)

  private def described(transformation: it.evadid.workbook.interactions.programming.ProgramTransformation, human: HumanLanguage,
      text: String): String = text.replace("{description}", transformation.description.getInLanguage(human))

  private def notes(line: Settled => Int => Int): Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    transformations.combineWith(settled, humanLanguage, transformationText).map((found, value, human, text) =>
      found.toSeq.flatMap(_.transformations).map(transformation =>
        CodeMirrorEditor.Diagnostic(line(value)(transformation.line), message = described(transformation, human, text))))

  /** The transformations on the class diagram's entries, located in the committed program they were recorded for. */
  val diagramNotes: Signal[Map[UmlEntityKey, Seq[String]]] =
    transformations.combineWith(answer, humanLanguage, transformationText).map((found, value, human, text) =>
      if found.forall(_.transformations.isEmpty) then Map.empty
      else {
        val (program, committed) = (sources.printed(value), diagram(value))
        found.toSeq.flatMap(_.transformations).flatMap(transformation => committed.entityAt(program, transformation.line)
          .map(_ -> described(transformation, human, text))).groupMap(_._1)(_._2).view.mapValues(_.distinct).toMap
      }).distinct
}

object UncommittedMarks {
  /** How often, at most, the marks follow a changing answer. */
  val intervalMillis: Int = 1000

  /** The uncommitted changes in both layouts, and where each committed printed line is shown in them. */
  private final case class Settled(changes: UncommittedChanges, printedChanges: UncommittedChanges, joinedLine: Int => Int,
      printedLine: Int => Int)

  /** The key of the printed program as one source. */
  private val printedProgram = BeEntityName.fromCodeString("program")
}
