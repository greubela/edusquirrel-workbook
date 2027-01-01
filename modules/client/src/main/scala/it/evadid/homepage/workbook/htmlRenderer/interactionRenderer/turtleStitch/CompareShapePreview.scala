package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.core.datastructures.language.MessageText
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeComparison
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}

import scala.concurrent.duration.FiniteDuration

/** Compares the bound answer with the target as the exercise's grader does: what the answer draws from `entry` (the
  * program's start or the grader's call).
  *
  * The board shows the latest drawing ([[ProgramAnalyzer.latestOf]]): analysis starts once the answer has rested for
  * `delay`, and while the current answer cannot be drawn, the last drawing stays, dimmed, with the reason in the status
  * line above it ([[LatestResultStatus]]); before the first drawing there is none. The program's turtle commands come
  * from the shared analysis worker, so parsing and interpreting never block the page; only the comparison with the
  * target runs here. All views of one preview share its latest assessment, each new one drawn on a fresh board.
  *
  * Where the program set pen colors, a button below the drawing shows it in them while it is hovered or focused.
  */
final case class CompareShapePreview(fullInfo: FullInfo, source: Signal[ProgrammingState], expected: TurtleGraphic, comparison: ShapeComparison,
    delay: FiniteDuration = ProgramAnalyzer.restingDelay, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    entry: ProgramEntry = ProgramEntry.start) extends HtmlAppElement {

  /** The comparison of the analysed drawing with the target, or why there is none: core's problem with the drawing
    * or the analysis' reason why it has no commands.
    */
  private[turtleStitch] def assessment(analysis: ProgramAnalysis): Either[MessageText, TurtleDrawingScenes.Assessment] =
    analysis.completedCommands.flatMap(commands =>
      TurtleDrawingScenes.assess(commands, expected, comparison).left.map(_.text))

  private lazy val latest = analyzer.latestOf(source, ProgramRunRequest(entry), delay.toMillis.toInt)(assessment)

  override def getDomElement(): L.Element = {
    val shown = latest.map(Some(_))
    val assessments = latest.map(_.value).distinct
    val colorsHovered = Var(false)
    val colorsFocused = Var(false)
    val inOwnColors = colorsHovered.signal.combineWithFn(colorsFocused.signal)(_ || _)
    val scenes = assessments.combineWithFn(inOwnColors)((assessment, own) =>
      assessment.map(shown => shown.ownColors.filter(_ => own).getOrElse(shown.scene))).distinct
    div(cls := "turtle-preview",
      LatestResultStatus.line(shown, LatestResultStatus.Labels.fromContent(id => fullInfo.signals.textSignal(id), fullInfo.signals.messages)),
      div(cls := "turtle-preview__drawing", LatestResultStatus.dimmed(shown),
        child.maybe <-- scenes.map(_.map(scene => TurtleJsxGraphRenderer.render(scene, "Turtle drawing",
          fullInfo.signals.textSignal(TurtleJsxGraphRenderer.ResetViewLabel)))),
        // The legend explains the check colors. It keeps its place while the own colors show, so the button stays put.
        div(cls := "turtle-preview__key", cls("turtle-preview__key--own-colors") <-- inOwnColors,
          TurtleLegend(assessments.map(_.fold(Nil)(shown => TurtleLegend.comparison(shown.scene))), id => fullInfo.signals.textSignal(id), single = false),
          child.maybe <-- assessments.map(_.exists(_.ownColors.nonEmpty)).distinct.map(Option.when(_)(
            button(typ := "button", cls := "turtle-colors-button",
              text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TurtleStitch("OwnColors")),
              L.title <-- fullInfo.signals.textSignal(InteractionEditorLabel.TurtleStitch("OwnColorsHint")),
              onMouseEnter.mapTo(true) --> colorsHovered, onMouseLeave.mapTo(false) --> colorsHovered,
              onFocus.mapTo(true) --> colorsFocused, onBlur.mapTo(false) --> colorsFocused,
              onUnmountCallback(_ => Var.set(colorsHovered -> false, colorsFocused -> false))))))))
  }
}
