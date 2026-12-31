package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.Loadable
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot.RobotWorldPicture
import it.evadid.vm.execution.{ExecutionOutcome, ProgramRunRecord}
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.{BeModules, RobotCommand}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader

import scala.concurrent.ExecutionContext

/** Replays how the answer changes the start world of `grader`, one robot command per step, and says what the grader
  * says of the world it leaves against `target`, the grader's target world ([[RecreateWorldGrader.evaluate]]). The run is
  * the grader's, a preview run of the answer ([[PreviewRuns]]).
  */
final class RobotStepPanel(state: Signal[ProgrammingState], grader: RecreateWorldGrader, target: RobotWorld, runs: PreviewRuns,
    text: LanguageMapContentId => Signal[String]) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private val executions: Signal[Loadable[ProgramRunRecord]] =
    runs.rendering(state, grader.run).result.map(_.flatMap(PreviewRuns.outcome))

  private val commands: Signal[Vector[RobotCommand]] =
    executions.map(_.toOption.fold(Vector.empty)(_.commands(BeModules.Robot))).distinct

  private val worlds: Signal[Vector[RobotWorld]] = commands.map(grader.start.replay)

  private val navigator = new StepNavigator(worlds.map(_.size - 1), text)

  /** The grader's verdict on a run that ended, with what it tells the learner. */
  private val assessed: Signal[Option[(ExecutionOutcome, Verdict, Option[LanguageMapContentId])]] = executions.map(_.toOption.collect {
    case execution if execution.outcome != ExecutionOutcome.Cancelled =>
      val (verdict, message) = grader.evaluate(execution, target)
      (execution.outcome, verdict, message)
  })

  override def getDomElement(): Element = div(cls := "step-panel robot-step-panel",
    div(cls <-- assessed.map(result => s"step-panel__frame${if result.exists(_._2 == Verdict.Correct) then " step-panel__frame--correct" else ""}"),
      child <-- worlds.combineWith(navigator.step).map((worlds, step) =>
        RobotWorldPicture(worlds(step.min(worlds.size - 1)), text(InteractionEditorLabel.RobotWorld("Steps"))))),
    navigator.element,
    p(cls := "step-panel__caption", aria.live := "polite", child.text <-- commands.combineWith(navigator.step).flatMapSwitch { (commands, step) =>
      if step == 0 then text(InteractionEditorLabel.RobotWorld("Start")) else Val(commands.lift(step - 1).fold("")(_.call))
    }),
    child.maybe <-- executions.combineWith(assessed).map {
      case (failed: Loadable.Failed, _) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.ProgramData("Unavailable"), failed.message, text)))
      case (_, Some((ExecutionOutcome.Failed(reason), _, Some(message)))) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(message, reason, text)))
      case (_, Some((ExecutionOutcome.Unrunnable(reason), _, Some(message)))) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(message, reason, text)))
      case (_, Some((_, Verdict.Correct, _))) => Some(p(cls := "step-panel__stats", child.text <-- text(InteractionEditorLabel.RobotWorld("Matches"))))
      case (_, Some((_, _, Some(message)))) => Some(p(cls := "step-panel__problem", child.text <-- text(message)))
      case _ => None
    })
}
