package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{DeferredRendering, LatestResultStatus}
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.core.datastructures.language.MessageText
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeComparison
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramEntry

import scala.concurrent.duration.FiniteDuration

/** Compares the bound answer with the target as the exercise's grader does: what the answer draws from `entry` (the
  * program's start or the grader's call).
  *
  * The board shows the latest drawing ([[ProgramAnalyzer.latestOf]]): analysis starts once the answer has rested for
  * `delay`, and while the current answer cannot be drawn, the last drawing stays, dimmed, with the reason in the status
  * line above it ([[LatestResultStatus]]); before the first drawing there is none. The program's turtle commands come
  * from the shared analysis worker, so parsing and interpreting never block the page; only the comparison with the
  * target runs here. All views of one preview share its latest assessment, each new one drawn on a fresh board.
  */
final case class CompareShapePreview(fullInfo: FullInfo, source: Signal[ProgrammingState], expected: TurtleGraphic, comparison: ShapeComparison,
    delay: FiniteDuration = DeferredRendering.defaultDelay, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    entry: ProgramEntry = ProgramEntry.start) extends HtmlAppElement {

  /** The comparison of the analysed drawing with the target, or why there is none: core's problem with the drawing
    * or the analysis' reason why it has no commands.
    */
  private[turtleStitch] def assessment(analysis: ProgramAnalysis): Either[MessageText, TurtleDrawingScenes.Assessment] =
    analysis.completedCommands.left.map(MessageText.Untranslated(_)).flatMap(commands =>
      TurtleDrawingScenes.assess(commands, expected, comparison).left.map(_.text))

  private lazy val latest = analyzer.latestOf(source, entry, delay.toMillis.toInt)(assessment)

  override def getDomElement(): L.Element = {
    val freshness = latest.map(_.map(_.freshness))
    val scenes = latest.map(_.map(_.value.scene)).distinct
    div(cls := "turtle-preview",
      LatestResultStatus.line(freshness, LatestResultStatus.Labels.fromContent(id => fullInfo.signals.textSignal(id), fullInfo.signals.messages)),
      div(cls := "turtle-preview__drawing", LatestResultStatus.dimmed(freshness),
        child.maybe <-- scenes.map(_.map(scene => TurtleJsxGraphRenderer.render(scene, "Turtle drawing",
          fullInfo.signals.textSignal(TurtleJsxGraphRenderer.ResetViewLabel)))),
        TurtleLegend(scenes.map(_.fold(Nil)(TurtleLegend.comparison)), id => fullInfo.signals.textSignal(id), single = false)))
  }
}
