package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot

import com.raquo.laminar.api.L.*
import scala.concurrent.ExecutionContext
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.Loadable
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepNavigator
import it.evadid.vm.execution.{ExecutionOutcome, ProgramRunRecord}
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.{BeModules, RobotCommand}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader

/** Replays how the answer changes the start world of `grader`, one robot command per step; the last step is compared
  * with `target`, the grader's target world. The run is the grader's, a preview run of the answer ([[PreviewRuns]]).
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

  private val reached: Signal[Option[Boolean]] = executions.combineWith(worlds).map { (execution, worlds) =>
    execution.toOption.filter(_.outcome == ExecutionOutcome.Completed).map(_ => worlds.last.sameAs(target))
  }

  override def getDomElement(): Element = div(cls := "step-panel robot-step-panel",
    div(cls <-- reached.map(matches => s"robot-step-panel__world${if matches.contains(true) then " robot-step-panel__world--reached" else ""}"),
      child <-- worlds.combineWith(navigator.step).map((worlds, step) =>
        RobotWorldPicture(worlds(step.min(worlds.size - 1)), text(InteractionEditorLabel.RobotWorld("Steps"))))),
    navigator.element,
    p(cls := "step-panel__caption", aria.live := "polite", child.text <-- commands.combineWith(navigator.step).flatMapSwitch { (commands, step) =>
      if step == 0 then text(InteractionEditorLabel.RobotWorld("Start")) else Val(commands.lift(step - 1).fold("")(_.call))
    }),
    child.maybe <-- executions.combineWith(reached).map {
      case (failed: Loadable.Failed, _) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.ProgramData("Unavailable"), failed.message, text)))
      case (Loadable.Ready(execution), matches) => execution.outcome match {
        case ExecutionOutcome.Failed(message) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.RobotWorld("Stopped"), message, text)))
        case ExecutionOutcome.LimitExceeded => Some(p(cls := "step-panel__problem", child.text <-- text(InteractionEditorLabel.RobotWorld("Limit"))))
        case _ => matches.map(same => p(cls := "step-panel__stats",
          child.text <-- text(InteractionEditorLabel.RobotWorld(if same then "Matches" else "Different"))))
      }
      case (Loadable.Pending, _) => None
    })
}
