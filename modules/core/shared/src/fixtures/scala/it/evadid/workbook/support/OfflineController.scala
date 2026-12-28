package it.evadid.workbook.support

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.GradedState
import it.evadid.workbook.control.{FeedbackControl, InteractionController}
import it.evadid.workbook.model.{InteractionInfo, InteractionScope}
import it.evadid.workbook.sync.{SyncConnection, UsageContext}
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.{ExecutionContext, Future}

/** Controllers that hold the answers of single exercises without any sync destination, for exercise tests. */
object OfflineController {
  val context: UsageContext = UsageContext(Application.Edusquirrel, Some(WorkbookId("standalone")), UserId("student"))

  /** A controller with `interactions`, and the interactions they contain, bound offline and executing feedback with
    * `execution`.
    */
  def of(execution: ExecutionContextInformation, interactions: WorkbookInteractionElement[? <: InteractionFormat]*): InteractionController = {
    val controller = InteractionController(State(InteractionInfo.empty(context)))
    controller.bind(InteractionScope(context, interactions.flatMap(_.allInteractionsInThisInstance).distinct,
      SyncConnection.offline.copy(execution = execution)))
    controller
  }

  def of(interactions: WorkbookInteractionElement[? <: InteractionFormat]*): InteractionController =
    of(ExecutionContextInformation.default, interactions *)

  /** What a learner's check yields: the automatic grading of the last change settles, then the graders it skipped run. */
  def checked[F <: InteractionFormat](control: FeedbackControl[F])(using ExecutionContext)
      : Future[GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]] =
    control.getOrCalculateGrading().flatMap(_ => control.getOrCalculateGrading(forceGrading = true))
}
