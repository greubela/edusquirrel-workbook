package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader

import scala.concurrent.ExecutionContext

/** The world the program leaves of `start`, run as `run` asks ([[PreviewRuns]]): computed once the program has rested and
  * drawn once, as a turtle program's drawing is; after a run that stopped, the world it stopped in and why.
  */
final class LeftRobotWorld(program: Signal[ProgrammingState], start: RobotWorld, run: ProgramRunRequest, runs: PreviewRuns,
    name: Signal[String], text: LanguageMapContentId => Signal[String], status: LatestResultStatus.Labels) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private val latest = runs.latest(program, run)

  private val shown = latest.map(Some(_))

  private val world = latest.map(_.value.fold(start)(RecreateWorldGrader.lastWorld(start, _))).distinct

  override def getDomElement(): Element = div(cls := "step-panel",
    LatestResultStatus.line(shown, status),
    div(LatestResultStatus.dimmed(shown), cls := "step-panel__frame", child <-- world.map(RobotWorldPicture(_, name))),
    PreviewRuns.problemLine(latest, text))
}
