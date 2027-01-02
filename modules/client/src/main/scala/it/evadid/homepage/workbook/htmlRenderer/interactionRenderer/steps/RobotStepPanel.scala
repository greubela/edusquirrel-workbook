package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot.RobotWorldPicture
import it.evadid.vm.execution.{ExecutionOutcome, ProgramRunRequest}
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.{BeModules, RobotCommand}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader

import scala.concurrent.ExecutionContext

/** Replays how a program changes the world `start`, one robot command per step, in a preview run as `run` asks
  * ([[PreviewRuns]]). With `test`, a grader and its target world, the steps open at the start and end with what the grader
  * says of the world left ([[RecreateWorldGrader.evaluate]]); without one they open at the world left, as a turtle
  * program's drawing is shown.
  */
final class RobotStepPanel(state: Signal[ProgrammingState], start: RobotWorld, run: ProgramRunRequest, test: Option[(RecreateWorldGrader, RobotWorld)], runs: PreviewRuns,
    text: LanguageMapContentId => Signal[String], status: LatestResultStatus.Labels) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private val latest = runs.latest(state, run)

  private val shown = latest.map(Some(_))

  private val commands: Signal[Vector[RobotCommand]] =
    latest.map(_.value.fold(Vector.empty)(_.commands(BeModules.Robot))).distinct

  private val worlds: Signal[Vector[RobotWorld]] = commands.map(start.replay)

  private val navigator = new StepNavigator(worlds.map(_.size - 1), text, atEnd = test.isEmpty)

  /** The grader's verdict on a run that ended, with what it tells the learner. */
  private val assessed: Signal[Option[(ExecutionOutcome, Verdict, Option[LanguageMapContentId])]] = latest.map(result => for {
    (grader, target) <- test
    execution <- result.value.filter(_.outcome != ExecutionOutcome.Cancelled)
  } yield {
    val (verdict, message) = grader.evaluate(execution, target)
    (execution.outcome, verdict, message)
  })

  override def getDomElement(): Element = div(cls := "step-panel robot-step-panel",
    LatestResultStatus.line(shown, status),
    div(LatestResultStatus.dimmed(shown), cls <-- assessed.map(result => s"step-panel__frame${if result.exists(_._2 == Verdict.Correct) then " step-panel__frame--correct" else ""}"),
      child <-- worlds.combineWith(navigator.step).map((worlds, step) =>
        RobotWorldPicture(worlds(step.min(worlds.size - 1)), text(InteractionEditorLabel.RobotWorld("Steps"))))),
    navigator.element,
    p(cls := "step-panel__caption", aria.live := "polite", child.text <-- commands.combineWith(navigator.step).flatMapSwitch { (commands, step) =>
      if step == 0 then text(InteractionEditorLabel.RobotWorld("Start")) else Val(commands.lift(step - 1).fold("")(_.call))
    }),
    Option.when(test.isEmpty)(PreviewRuns.problemLine(latest, text, InteractionEditorLabel.RobotWorld("Stopped"), InteractionEditorLabel.RobotWorld("Limit"))),
    child.maybe <-- assessed.map {
      case Some((ExecutionOutcome.Failed(reason), _, Some(message))) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(message, reason, text)))
      case Some((_, Verdict.Correct, _)) => Some(p(cls := "step-panel__stats", child.text <-- text(InteractionEditorLabel.RobotWorld("Matches"))))
      case Some((_, _, Some(message))) => Some(p(cls := "step-panel__problem", child.text <-- text(message)))
      case _ => None
    })
}
