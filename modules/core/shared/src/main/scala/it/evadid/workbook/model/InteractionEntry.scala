package it.evadid.workbook.model


import it.evadid.core.datastructures.storage.remote.RemoteHistoryCache.CacheState
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.sync.SyncConnection
import it.evadid.workbook.sync.{FormattedSyncDestination, SyncContext, SyncInformationWithContext, UpdateImportance}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.history.events.{AnswerEvent, InteractionEvent}
import it.evadid.workbook.reports.InteractionSyncReport

import java.time.Instant
import scala.util.Try

/** The history of one interaction in an [[InteractionInfo]] and what each destination is known to hold of it. */
final case class InteractionEntry[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], syncContext: SyncContext,
    cache: CacheState[SyncContext, F, FormattedSyncDestination[F]]) {

  def history: InteractionHistory[F] = cache.histories(syncContext)

  /** Every history holds a current answer: the default one until another is recorded. */
  def currentState: InteractionState[InteractionFormat.State[F]] = history.latestAnswer.get

  def currentValue: InteractionFormat.State[F] = currentState.value

  /** Applies `transition` unless it adds an answer the exercise rejects; that failure is returned instead. */
  def withHistory(transition: InteractionHistory[F] => InteractionHistory[F]): Try[InteractionEntry[F]] = Try {
    val next = transition(history)
    InteractionEntry.validate(interaction, next.events.values -- history.events.values).get
    val withAnswer = if next.latestAnswer.isEmpty then next.mergeWith(InteractionEntry.defaultHistory(interaction)) else next
    copy(cache = cache.withHistory(syncContext, withAnswer))
  }

  /** In the connection's order, which decides where the content of an event is loaded from. */
  def destinations(connection: SyncConnection): Seq[FormattedSyncDestination[F]] =
    connection.destinations.map(information => FormattedSyncDestination(information, interaction.interactionFormat))

  /** Keeps what kept destinations hold and forgets the others; new destinations start unknown. */
  def connectedTo(connection: SyncConnection): InteractionEntry[F] = copy(cache = cache.trackingOnly(destinations(connection).toSet))

  /** All destinations of `connection` and those known to hold the latest answer with all its feedback events. */
  def report(connection: SyncConnection): InteractionSyncReport[SyncInformationWithContext] =
    InteractionSyncReport(connection.destinations.toSet,
      cache.confirmedDestinations(syncContext).intersect(destinations(connection).toSet).map(_.information))
}

object InteractionEntry {
  def create[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], syncContext: SyncContext,
                                        connection: SyncConnection): InteractionEntry[F] =
    InteractionEntry(interaction, syncContext,
      CacheState.empty[SyncContext, F, FormattedSyncDestination[F]](Set.empty).withHistory(syncContext, defaultHistory(interaction)))
      .connectedTo(connection)

  def defaultHistory[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionHistory[F] =
    InteractionHistory.empty(interaction.interactionFormat).addState(
      InteractionState[InteractionFormat.State[F]](interaction.defaultValue, UpdateImportance.DEFAULT, Instant.now()))

  /** Exercise-specific constraints of the answers among `events`; feedback events only refer to answers. Events miss no
    * field: a history holds only complete ones ([[it.evadid.workbook.history.events.InteractionEvents.missingField]]).
    */
  def validate[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], events: Iterable[InteractionEvent[F]]): Try[Unit] =
    Try(events.foreach {
      case answer: AnswerEvent[F] => interaction.validateState(answer.newState)
      case _ => ()
    })

  /** Whether a received value is missing: `null`, or `undefined` in the browser. Boundaries check this before reading
    * a value, as a development build of the browser code fails fatally on reading through a missing one.
    */
  private[evadid] def isMissing(value: Any): Boolean = value == null || value == ()
}
