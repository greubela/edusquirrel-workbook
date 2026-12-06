package it.evadid.workbook.model


import it.evadid.core.datastructures.storage.remote.RemoteHistoryCache.{CacheState, RemoteHistoryValue}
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
    copy(cache = cache.copy(histories = cache.histories.updated(syncContext, withAnswer.cleanedHistory())))
  }

  def destinations(connection: SyncConnection): Set[FormattedSyncDestination[F]] =
    connection.destinations.map(information => FormattedSyncDestination(information, interaction.interactionFormat))

  /** Keeps what kept destinations hold and forgets the others; new destinations start unknown. */
  def connectedTo(connection: SyncConnection): InteractionEntry[F] = copy(cache = cache.trackingOnly(destinations(connection)))

  /** All destinations of `connection` and those known to hold the latest answer with all its feedback events. */
  def report(connection: SyncConnection): InteractionSyncReport[SyncInformationWithContext] =
    InteractionSyncReport(connection.destinations,
      cache.confirmedDestinations(syncContext).intersect(destinations(connection)).map(_.information))
}

object InteractionEntry {
  def create[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], syncContext: SyncContext,
      connection: SyncConnection): InteractionEntry[F] =
    InteractionEntry(interaction, syncContext,
      CacheState(Map(syncContext -> defaultHistory(interaction)), Map.empty[FormattedSyncDestination[F], Map[SyncContext, RemoteHistoryValue]]))
      .connectedTo(connection)

  def defaultHistory[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionHistory[F] =
    InteractionHistory.empty(interaction.interactionFormat).addState(
      InteractionState[InteractionFormat.State[F]](interaction.defaultValue, UpdateImportance.DEFAULT, Instant.now()))

  /** Exercise-specific constraints of the answers among `events`; feedback events only refer to answers. An answer that
    * is missing, or misses one of its fields (`null`, or `undefined` in the browser, as a decoder may leave a field it
    * did not find), is rejected before any view reads it.
    */
  def validate[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], events: Iterable[InteractionEvent[F]]): Try[Unit] =
    Try(events.foreach {
      case answer: AnswerEvent[F] =>
        require(isComplete(answer.newState), s"An answer of ${interaction.keyForSerialization} misses its value or one of its fields")
        interaction.validateState(answer.newState)
      case _ => ()
    })

  /** Whether a received value is missing: `null`, or `undefined` in the browser. Boundaries check this before reading
    * a value, as a development build of the browser code fails fatally on reading through a missing one.
    */
  private[evadid] def isMissing(value: Any): Boolean = value == null || value == ()
  private def isComplete(value: Any): Boolean = !isMissing(value) && (value match {
    case product: Product => product.productIterator.forall(!isMissing(_))
    case _ => true
  })
}
