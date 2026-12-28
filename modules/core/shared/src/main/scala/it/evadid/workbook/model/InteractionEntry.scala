package it.evadid.workbook.model


import it.evadid.workbook.sync.remote.RemoteHistoryCache.CacheState
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.sync.SyncConnection
import it.evadid.workbook.sync.{FormattedSyncDestination, SyncContext, SyncInformationWithContext, UpdateImportance}
import it.evadid.workbook.history.{AnswerNavigation, InteractionHistory, InteractionState}
import it.evadid.workbook.history.events.{AnswerChangedEvent, AnswerEvent, EventId, EventKind, EventMetadata, InteractionEvent}
import it.evadid.workbook.reports.InteractionSyncReport

import java.time.Instant
import scala.util.Try

/** The history of one interaction in an [[InteractionInfo]] and what each destination is known to hold of it.
  *
  * `history` holds only recorded events; synchronization reads and writes it. `historyWithDefault` is derived from it:
  * the recorded history plus the exercise's default answer while it holds no answer, so that whatever expects a current
  * answer (rendering, navigation, feedback) always has one, also before the stores have answered. The default answer
  * is never recorded on its own ([[InteractionEntry.defaultEvent]]).
  */
final case class InteractionEntry[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], syncContext: SyncContext,
    cache: CacheState[SyncContext, F, FormattedSyncDestination[F]]) {

  def history: InteractionHistory[F] = cache.histories(syncContext)

  lazy val historyWithDefault: InteractionHistory[F] = InteractionEntry.withDefault(interaction, history)

  /** Every event known by its metadata ([[CacheState.metadataHistory]]), with the default answer while none is known. */
  lazy val metadataHistory: Map[EventId, EventMetadata] = {
    val known = cache.metadataHistory(syncContext)
    if known.values.exists(_.kind == EventKind.Answer) then known else known ++ historyWithDefault.metadata
  }

  /** Where the answer stands among every answer known and where the history buttons lead. */
  def navigation: AnswerNavigation[InteractionFormat.State[F]] =
    AnswerNavigation.of(historyWithDefault, metadataHistory.values, interaction.defaultValue)

  /** Restores the answer to where `choose` leads ([[AnswerNavigation.restoring]]); a written answer whose content is
    * not held waits as the pending restoration until it is loaded. Also tells whether it waits.
    */
  def restoring(choose: AnswerNavigation[InteractionFormat.State[F]] => Option[AnswerNavigation.Target],
      timestamp: Instant): Try[(InteractionEntry[F], Boolean)] =
    Try(AnswerNavigation.restoring(historyWithDefault, metadataHistory.values, interaction.defaultValue, choose, timestamp)).flatMap {
      (next, waiting) =>
        withHistory(_ => next).map(entry =>
          waiting.fold((entry, false))(restoration => (entry.copy(cache = entry.cache.withPending(syncContext, restoration)), true)))
    }

  /** The current answer: the default one until another is recorded. */
  def currentState: InteractionState[InteractionFormat.State[F]] = historyWithDefault.latestAnswer.get

  def currentValue: InteractionFormat.State[F] = currentState.value

  /** Applies `transition` to the history with default and records what it adds, without the derived default answer;
    * an answer the exercise rejects fails the transition instead.
    */
  def withHistory(transition: InteractionHistory[F] => InteractionHistory[F]): Try[InteractionEntry[F]] = Try {
    val next = transition(historyWithDefault)
    InteractionEntry.validate(interaction, next.events.values -- historyWithDefault.events.values).get
    val default = InteractionEntry.defaultEvent(interaction).eventId
    val recorded = if next.events.ids(default) then next.copy(events = next.events.selecting(_.eventId != default)) else next
    if recorded == history then this else copy(cache = cache.withHistory(syncContext, recorded))
  }

  /** In the connection's order, which decides where the content of an event is loaded from. */
  def destinations(connection: SyncConnection): Seq[FormattedSyncDestination[F]] =
    connection.destinations.map(information => FormattedSyncDestination(information, interaction.interactionFormat))

  /** Keeps what kept destinations hold and forgets the others; new destinations start unknown. */
  def connectedTo(connection: SyncConnection): InteractionEntry[F] = copy(cache = cache.trackingOnly(destinations(connection).toSet))

  /** All destinations of `connection`, those known to hold the latest answer with all its feedback events, and the last
    * failed write to each, unless a later one succeeded.
    */
  def report(connection: SyncConnection): InteractionSyncReport[SyncInformationWithContext] = {
    val connected = destinations(connection).toSet
    InteractionSyncReport(connection.destinations.toSet,
      cache.confirmedDestinations(syncContext).intersect(connected).map(_.information),
      cache.failedWrites(syncContext).filter((destination, _) => connected(destination)).map((destination, failure) => destination.information -> failure))
  }
}

object InteractionEntry {
  def create[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], syncContext: SyncContext,
                                        connection: SyncConnection): InteractionEntry[F] =
    InteractionEntry(interaction, syncContext, CacheState.empty[SyncContext, F, FormattedSyncDestination[F]](Set.empty)
      .withHistory(syncContext, InteractionHistory.empty(interaction.interactionFormat)))
      .connectedTo(connection)

  /** The exercise's default answer, the one way it is built: `DEFAULT`, at the epoch, with an ID named by the
    * interaction and its default value, so that deriving it again yields the same event and a changed default a new one.
    */
  def defaultEvent[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): AnswerChangedEvent[F] =
    AnswerChangedEvent(interaction.defaultValue, Instant.EPOCH, UpdateImportance.DEFAULT, EventId.named(
      interaction.keyForSerialization + "\u0000" + InteractionFormat.referenceOf(interaction.interactionFormat, interaction.defaultValue).fingerprint))

  /** `recorded` with the default answer while it holds no answer of its own. */
  def withDefault[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], recorded: InteractionHistory[F]): InteractionHistory[F] =
    if recorded.answerEvents.nonEmpty then recorded else recorded.addEvent(defaultEvent(interaction))

  /** The history with default of an exercise that has recorded nothing. */
  def defaultHistory[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionHistory[F] =
    withDefault(interaction, InteractionHistory.empty(interaction.interactionFormat))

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
