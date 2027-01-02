package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.LatestResult
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.execution.robot.{RobotWorld, RobotWorldScene}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader

/** The world the `latest` run of the answer by `grader` leaves against `target`, as the grader compares them
  * ([[RobotWorldScene.compared]]): one picture in the frame the world's steps have, what is missing or too much marked,
  * with its legend below. While the run
  * is computed or cannot start, the earlier one stays, marked as outdated; before the first run the start shows. Why a
  * run is incomplete stands below ([[PreviewRuns.problemLine]]).
  */
object CompareWorldPreview {
  def apply(fullInfo: FullInfo, latest: Signal[LatestResult[?, ProgramRunRecord]], grader: RecreateWorldGrader, target: RobotWorld,
      status: LatestResultStatus.Labels, name: Signal[String]): Element = {
    val text = (id: LanguageMapContentId) => fullInfo.signals.textSignal(id)
    val scene = latest.map(result => result.value.fold(grader.start)(RecreateWorldGrader.lastWorld(grader.start, _))).distinct
      .map(world => RobotWorldScene.compared(world, target, grader.start).getOrElse(RobotWorldScene.of(world)))
    div(cls := "robot-compare",
      LatestResultStatus.line(latest.map(Some(_)), status),
      div(cls := "step-panel__frame", LatestResultStatus.dimmed(latest.map(Some(_))), child <-- scene.map(RobotWorldPicture.scene(_, name))),
      RobotWorldPicture.legend(scene.map(_.matches), text),
      PreviewRuns.problemLine(latest, text, InteractionEditorLabel.RobotWorld("Stopped"), InteractionEditorLabel.RobotWorld("Limit")))
  }
}
