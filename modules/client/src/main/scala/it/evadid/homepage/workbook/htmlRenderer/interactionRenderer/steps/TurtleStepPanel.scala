package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.DeferredRendering
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleJsxGraphRenderer, TurtleLegend}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer.{LineResult, RenderedAngle, RenderedLine, Scene}
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.execution.turtle.TurtleExecutionStatus
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.FiniteDuration

/**
  * Replays how the turtle drawing of the central answer state is created, one command per step, on the
  * same JSXGraph board as the comparison panel: earlier strokes are drawn, the current step's strokes are
  * highlighted, later strokes stay faint (so the view keeps its bounds), and a marker with an arrow shows where the
  * turtle stands and which way it looks. A `target` lies beneath as the template and stays in view.
  */
final class TurtleStepPanel(source: Signal[ProgrammingState], text: LanguageMapContentId => Signal[String],
    delay: FiniteDuration = DeferredRendering.defaultDelay, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared, target: Option[TurtleGraphic] = None) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  // The shared analysis worker runs the program once the answer has rested; step navigation stays immediate.
  private val rendering = new DeferredRendering[ProgrammingState, Either[String, ProgramAnalysis.TurtleRun]](
    source, value => analyzer.analyse(value).map(_.drawingRun), delay)

  private val executions: Signal[Option[Either[String, ProgramAnalysis.TurtleRun]]] =
    rendering.result.map(_.map(_.toEither.left.map(error => Option(error.getMessage).getOrElse(error.getClass.getSimpleName)).flatten))

  private val commands: Signal[Vector[TurtleCommand[Double]]] =
    executions.map(_.flatMap(_.toOption).fold(Vector.empty)(_.commands.toVector)).distinct

  private val navigator = new StepNavigator(commands.map(_.size), text)

  private val template = target.fold(Nil)(TurtleJsxGraphRenderer.template)

  private val scenes: Signal[Scene] =
    commands.combineWith(navigator.step).map((all, step) => TurtleStepPanel.scene(all, step).copy(template = template))

  override def getDomElement(): Element = div(cls := "step-panel turtle-step-panel",
    rendering.status(text),
    // Each program and step gets a fresh board in its default view.
    TurtleJsxGraphRenderer.render(scenes, "Turtle steps", text(TurtleJsxGraphRenderer.ResetViewLabel)),
    TurtleLegend(scenes.map(TurtleLegend.steps), text, single = true),
    navigator.element,
    p(cls := "step-panel__caption", aria.live := "polite", child.text <-- LabelSelection.formatted(commands.combineWith(navigator.step), Seq(InteractionEditorLabel.TurtleSteps("Start"), InteractionEditorLabel.TurtleSteps("Command")), text) { (all, step) =>
      Some(if step == 0 then InteractionEditorLabel.TurtleSteps("Start") -> Nil
      else InteractionEditorLabel.TurtleSteps("Command") -> Seq(step.toString, TurtleStepPanel.describe(all(step - 1))))
    }),
    child.maybe <-- executions.map {
      case Some(Left(message)) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.ProgramData("Unavailable"), message, text)))
      case Some(Right(run)) => run.status match {
        case TurtleExecutionStatus.Failed(message) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.ProgramData("Failed"), message, text)))
        case TurtleExecutionStatus.LimitExceeded => Some(p(cls := "step-panel__problem", child.text <-- text(InteractionEditorLabel.ProgramData("Limit"))))
        case _ => None
      }
      case None => None
    })
}

object TurtleStepPanel {
  /** Strokes of the first `step` commands, with the strokes of command `step` highlighted and later ones faint;
    * the marker shows the turtle's position and heading after them.
    */
  def scene(commands: Seq[TurtleCommand[Double]], step: Int): Scene = {
    def graphic(count: Int) = TurtleGraphic.TurtleGraphicProgram(commands.take(count))

    val done = graphic(step)
    val drawn = done.renderMovements
    val before = if step == 0 then Nil else graphic(step - 1).renderMovements
    val newFrom = if drawn.startsWith(before) then before.size else drawn.size
    val all = TurtleGraphic.TurtleGraphicProgram(commands).renderMovements
    val upcoming = if all.startsWith(drawn) then all.drop(drawn.size) else Nil
    val lines = drawn.zipWithIndex.map { (movement, index) =>
      RenderedLine(movement.start, movement.end, if index >= newFrom then LineResult.Current else LineResult.Neutral, movement.jump)
    } ++ upcoming.map(movement => RenderedLine(movement.start, movement.end, LineResult.Upcoming, movement.jump))
    val angles = done.renderAngles.map(angle =>
      RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, angle.lineBefore, angle.lineAfter))
    val (position, heading) = TurtleGraphic.pose(commands.take(step))
    Scene(lines, angles, Some(position), texts = done.renderLabels, heading = Some(heading))
  }

  def describe(command: TurtleCommand[Double]): String = {
    def number(value: Double) = if value.isWhole then value.toLong.toString else value.toString

    val arguments = command.args.map(number) ++ command.stringArgs.map(text => s"\"$text\"")
    s"${command.name.universalInterpretation()}(${arguments.mkString(", ")})"
  }
}
