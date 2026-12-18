package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.DeferredRendering
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGraphic}
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import scala.util.{Failure, Try}

/** Compares the bound answer with the target as the exercise's grader does.
  *
  * The board is redrawn only after the answer has rested (see [[DeferredRendering]]). The program's turtle
  * commands come from the shared analysis worker, so parsing and interpreting never block the page; only the
  * comparison with the target runs here. All views of one preview share its prepared assessment, while each
  * mounted view owns and reuses one JSXGraph board.
  */
final case class CompareShapePreview(fullInfo: FullInfo, source: Signal[ProgrammingState], expected: TurtleGraphic, policy: TurtleDrawingPolicy,
    delay: FiniteDuration = DeferredRendering.defaultDelay, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared) extends HtmlAppElement {

  private given ExecutionContext = ExecutionContext.global

  private[turtleStitch] def assessment(analysis: ProgramAnalysis): Try[TurtleDrawingGrading.Assessment] =
    analysis.completedCommands.fold(reason => Failure(IllegalArgumentException(reason)),
      commands => Try(TurtleDrawingGrading.assess(commands, expected, policy)))

  private lazy val rendering = new DeferredRendering[ProgrammingState, TurtleDrawingGrading.Assessment](source,
    state => analyzer.analyse(state).flatMap(analysis => Future.fromTry(assessment(analysis))), delay)

  /** The last successful assessment stays drawn, each new one on a fresh board. While the current state cannot be
    * drawn, that drawing stays visible, faded as no longer current, with the failure's message laid over it; before
    * the first success the message stands alone.
    */
  private def view(assessments: Signal[Try[TurtleDrawingGrading.Assessment]]): Element = {
    val scenes = assessments.scanLeft(_.toOption.map(_.scene))((last, next) => next.toOption.map(_.scene).orElse(last))
    val failure = assessments.map(_.failed.toOption.map(_.getMessage)).distinct
    val drawn = scenes.map(_.isDefined).distinct
    div(cls := "turtle-preview",
      cls("turtle-preview--stale") <-- drawn.combineWith(failure).map((shown, message) => shown && message.isDefined),
      div(cls := "turtle-preview__drawing", display <-- drawn.map(shown => if shown then "" else "none"),
        child.maybe <-- scenes.distinct.map(_.map(scene => TurtleJsxGraphRenderer.render(scene, "Turtle drawing"))),
        TurtleLegend(scenes.map(_.fold(Nil)(TurtleLegend.comparison)), id => fullInfo.signals.textSignal(id), single = false)),
      child.maybe <-- failure.map(_.map(message =>
        div(cls := "turtle-preview__error", role := "alert", s"Error while trying to draw turtle: $message"))))
  }

  override def getDomElement(): L.Element =
    rendering.element(id => fullInfo.signals.textSignal(id))(view)
}
