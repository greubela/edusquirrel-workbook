package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.datastructures.state.LoadableSignals
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeComparison
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramEntry

import scala.concurrent.duration.FiniteDuration
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Compares the bound answer with the target as the exercise's grader does: what the answer draws from `entry` (the
  * program's start or the grader's call).
  *
  * The board shows the latest drawing ([[LoadableSignals.latestResultOf]]): comparing starts once the answer has rested for
  * `delay`, and while the current answer cannot be drawn, the last drawing stays, dimmed, with the reason in the status
  * line above it ([[LatestResultStatus]]); before the first drawing there is none. Scene and verdict come from
  * [[ProgramForms.comparison]], so the page only draws them. All views of one preview share its latest assessment, each
  * new one drawn on a fresh board.
  *
  * Where the program set pen colors, a button below the drawing shows it in them while it is hovered or focused.
  */
final case class CompareShapePreview(fullInfo: FullInfo, source: Signal[ProgrammingState], expected: TurtleGraphic, comparison: ShapeComparison,
    delay: FiniteDuration = PreviewRuns.restingDelay, forms: ProgramForms = PageWorkers.programForms,
    entry: ProgramEntry = ProgramEntry.start) extends HtmlAppElement {

  private lazy val latest = LoadableSignals.latestResultOf(source, delay.toMillis.toInt)(forms.comparison(_, entry, expected, comparison))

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
