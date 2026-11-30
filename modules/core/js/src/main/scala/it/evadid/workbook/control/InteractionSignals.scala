package it.evadid.workbook.control

import com.raquo.airstream.state.{LazyDerivedVar, LazyStrictSignal}
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.StateHelper.RichObservableValue
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationState}
import it.evadid.workbook.sync.{SyncInformationWithContext, UpdateImportance}
import it.evadid.workbook.model.InteractionInfo
import it.evadid.workbook.history.InteractionHistory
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

    /** The annotation of `format` for the current answer: its parts while it runs in this session, else as the
      * history records it; `None` when none was requested. It follows the session's [[FeedbackControl]].
      */
    def annotationSignal[F <: InteractionFormat, A](interaction: WorkbookInteractionElement[F],
        format: AnnotationFormat[InteractionFormat.State[F], A]): Signal[Option[AnnotationState[A]]] =
      projection(_.session).map(_ => controller.feedback(interaction)).flatMapSwitch { control =>
        val running = control.runningAnnotations(format).fold(Signal.fromValue(Map.empty))(_.toSignal(Map.empty))
        historySignal(interaction).combineWith(running).map((history, _) =>
          history.latestAnswer.flatMap(answer => control.getCurrentStateOfAnnotation(format, answer.value)))
      }.distinct

    /** The newest completed annotation of `format` in `interaction`'s history, and whether a newer answer than the
      * annotated one exists (so the annotation is outdated): what to show while newer answers are being annotated.
      */
    def latestCompletedAnnotationSignal[F <: InteractionFormat, A](interaction: WorkbookInteractionElement[F],
        format: AnnotationFormat[InteractionFormat.State[F], A]): Signal[Option[(A, Boolean)]] =
      historySignal(interaction).map(history => history.latestCompletedAnnotation(format).map { (annotated, record) =>
        record.value -> history.latestAnswer.exists(latest => history.referenceOf(latest.value) != history.referenceOf(annotated.value))
      }).distinct

    /** The sync report of `interaction`. */
    def reportSignal(interaction: WorkbookInteractionElement[? <: InteractionFormat]): Signal[InteractionSyncReport[SyncInformationWithContext]] =
      projection(_.reportOf(interaction))
}
