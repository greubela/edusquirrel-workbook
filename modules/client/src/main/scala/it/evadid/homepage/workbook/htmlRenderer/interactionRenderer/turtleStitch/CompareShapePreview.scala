package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.DeferredRendering
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.core.datastructures.language.MessageText
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleDrawingPolicy
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramEntry

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import scala.util.Try

/** Compares the bound answer with the target as the exercise's grader does: what the answer draws from `entry` (the
  * program's start or the grader's call).
  *
  * The board is redrawn only after the answer has rested (see [[DeferredRendering]]). The program's turtle
  * commands come from the shared analysis worker, so parsing and interpreting never block the page; only the
  * comparison with the target runs here. All views of one preview share its prepared assessment, while each
  * mounted view owns and reuses one JSXGraph board.
  */
final case class CompareShapePreview(fullInfo: FullInfo, source: Signal[ProgrammingState], expected: TurtleGraphic, policy: TurtleDrawingPolicy,
    delay: FiniteDuration = DeferredRendering.defaultDelay, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    entry: ProgramEntry = ProgramEntry.start) extends HtmlAppElement {

  private given ExecutionContext = ExecutionContext.global

  /** The comparison of the analysed drawing with the target, or why there is none: core's problem with the drawing
    * or the analysis' reason why it has no commands.
    */
  private[turtleStitch] def assessment(analysis: ProgramAnalysis): Either[MessageText, TurtleDrawingScenes.Assessment] =
    analysis.completedCommands.left.map(MessageText.Untranslated(_)).flatMap(commands =>
      TurtleDrawingScenes.assess(commands, expected, policy).left.map(_.text))

  private lazy val rendering = new DeferredRendering[ProgrammingState, Either[MessageText, TurtleDrawingScenes.Assessment]](
    source, state => analyzer.analyse(state, entry).map(assessment), delay)

  /** The last successful assessment stays drawn, each new one on a fresh board. While the current state cannot be
    * drawn, that drawing stays visible, faded as no longer current, with the failure's message laid over it; before
    * the first success the message stands alone.
    */
  private def view(prepared: Signal[Try[Either[MessageText, TurtleDrawingScenes.Assessment]]]): Element = {
    val assessments = prepared.map(_.fold(error => Left(MessageText.Untranslated(error.getMessage)), identity))
    val scenes = assessments.scanLeft(_.toOption.map(_.scene))((last, next) => next.toOption.map(_.scene).orElse(last))
    val failure = assessments.combineWith(fullInfo.signals.messages).map((assessment, message) =>
      assessment.left.toOption.map(message)).distinct
    val drawn = scenes.map(_.isDefined).distinct
    div(cls := "turtle-preview",
      cls("turtle-preview--stale") <-- drawn.combineWith(failure).map((shown, message) => shown && message.isDefined),
      div(cls := "turtle-preview__drawing", display <-- drawn.map(shown => if shown then "" else "none"),
        child.maybe <-- scenes.distinct.map(_.map(scene => TurtleJsxGraphRenderer.render(scene, "Turtle drawing",
          fullInfo.signals.textSignal(TurtleJsxGraphRenderer.ResetViewLabel)))),
        TurtleLegend(scenes.map(_.fold(Nil)(TurtleLegend.comparison)), id => fullInfo.signals.textSignal(id), single = false)),
      child.maybe <-- failure.map(_.map(message =>
        div(cls := "turtle-preview__error", role := "alert",
          text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TurtleStitch("DrawingFailed")).map(failed => s"$failed $message")))))
  }

  override def getDomElement(): L.Element =
    rendering.element(id => fullInfo.signals.textSignal(id))(view)
}
