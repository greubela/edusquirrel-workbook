package it.evadid.workbook.control

import com.raquo.airstream.state.{LazyDerivedVar, LazyStrictSignal}
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.StateHelper.RichObservableValue
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.workbook.abstractions.{InteractionFormat, StateReference, WorkbookInteractionElement}
import it.evadid.core.datastructures.state.LatestResult
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.sync.{SyncInformationWithContext, UpdateImportance}
import it.evadid.workbook.model.InteractionInfo
import it.evadid.workbook.history.{AnswerNavigation, InteractionHistory}
import it.evadid.workbook.history.InteractionState.InteractionStateChange
import it.evadid.workbook.reports.InteractionSyncReport

import scala.util.Try

/** Airstream views of an [[InteractionController]]: deduplicated projections that observe the answers only while
  * they have observers, and editor Vars whose writes are user changes.
  */
object InteractionSignals {
  /** `project` of the latest value of `source`, current also while nothing observes it. */
  private final class Projection[S, A](source: ObservableValue[S], now: () => S, project: S => A) extends LazyStrictSignal[A, A](
    source.toSignal(now()).map(project).distinct, identity, "InteractionController", ".projection") {
    override def tryNow(): Try[A] = Try(project(now()))
  }

  extension (controller: InteractionController)
    private def projection[A](project: InteractionInfo => A): StrictSignal[A] = Projection(controller.changes, () => controller.info, project)

    def historySignal[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): StrictSignal[InteractionHistory[F]] =
      projection(_.historyOf(interaction))

    /** Where the answer stands in its history and where the history buttons lead. */
    def navigationSignal[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): StrictSignal[AnswerNavigation[InteractionFormat.State[F]]] =
      projection(_.navigationOf(interaction))

    def answerSignal[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): StrictSignal[InteractionFormat.State[F]] =
      projection(_.currentValueOf(interaction))

    /** The answer for an editor: each write is a user change whose importance `relevance` decides; an answer the
      * exercise rejects is reported and not recorded.
      */
    def boundVar[F <: InteractionFormat](interaction: WorkbookInteractionElement[F],
        relevance: InteractionStateChange[InteractionFormat.State[F]] => UpdateImportance): Var[InteractionFormat.State[F]] =
      new LazyDerivedVar[Unit, InteractionFormat.State[F]](Var(()), answerSignal(interaction), (unit, value) => {
        Try(controller.applyUserChange(interaction, value, relevance)).failed
          .foreach(error => controller.logger.logExceptionWarn(s"Ignored an answer of ${interaction.keyForSerialization}", error))
        unit
      }, ".answer")

    def boundVar[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], importance: UpdateImportance): Var[InteractionFormat.State[F]] =
      boundVar(interaction, _ => importance)

    /** Each request to commit what editors of `interaction` hold uncommitted ([[InteractionController.requestCommit]]),
      * from when it is observed on.
      */
    def commitRequests(interaction: WorkbookInteractionElement[? <: InteractionFormat]): EventStream[Unit] = {
      val requests = controller.commitRequestsOf(interaction)
      requests.toSignal(requests.now().getOrElse(0)).distinct.changes.mapToUnit
    }

    /** The annotation of `format` for the current answer that `request` asks for ([[FeedbackControl.getCurrentStateOfAnnotation]]): its parts while it runs in this session, else as the
      * history records it; not requested without a current answer. It follows the session's [[FeedbackControl]].
      */
    def annotationSignal[F <: InteractionFormat, A](interaction: WorkbookInteractionElement[F],
        format: AnnotationFormat[InteractionFormat.State[F], A],
        request: AnnotationRequest = AnnotationRequest.OfAnswer): Signal[FeedbackState[A]] =
      ofCurrentAnswer(interaction, format)((control, answer) => control.getCurrentStateOfAnnotation(format, answer, request), FeedbackState.NotRequested)

    /** The latest annotation of `format` that `request` asks for, as views of the current answer show it
      * ([[FeedbackControl.latestAnnotation]]): the answer's own, else the latest completed one of an earlier answer,
      * pending or outdated; `None` while there never was one. It follows the session's [[FeedbackControl]].
      */
    def latestAnnotation[F <: InteractionFormat, A](interaction: WorkbookInteractionElement[F],
        format: AnnotationFormat[InteractionFormat.State[F], A],
        request: AnnotationRequest = AnnotationRequest.OfAnswer): Signal[Option[LatestResult[StateReference, A]]] =
      ofCurrentAnswer(interaction, format)((control, answer) => control.latestAnnotation(format, answer, request), None)

    /** `read` of the current answer in the session's [[FeedbackControl]], anew whenever the history or a running
      * annotation of `format` changes; `none` without a current answer.
      */
    private def ofCurrentAnswer[F <: InteractionFormat, A, R](interaction: WorkbookInteractionElement[F],
        format: AnnotationFormat[InteractionFormat.State[F], A])(read: (FeedbackControl[F], InteractionFormat.State[F]) => R, none: R): Signal[R] =
      projection(_.session).map(_ => controller.feedback(interaction)).flatMapSwitch { control =>
        val running = control.runningAnnotations(format).fold(Signal.fromValue(Map.empty))(_.toSignal(Map.empty))
        historySignal(interaction).combineWith(running).map((history, _) =>
          history.latestAnswer.fold(none)(answer => read(control, answer.value)))
      }.distinct

    /** The sync report of `interaction`. */
    def reportSignal(interaction: WorkbookInteractionElement[? <: InteractionFormat]): Signal[InteractionSyncReport[SyncInformationWithContext]] =
      projection(_.reportOf(interaction))
}
