package it.evadid.workbook.sync.destination

import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteCursor}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UpdateImportance, UsageContext}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.history.events.{EventMetadata, InteractionEvent}
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future, Promise}
import upickle.default.*
import it.evadid.core.datastructures.state.State
import java.time.{LocalDateTime, ZoneOffset}

class SyncDestinationHistoryHandlerSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val context = UsageContext("program", "workbook", "user")
  private val key = context.toSyncContext("answer_history")
  private val at = LocalDateTime.of(2026, 1, 1, 12, 0).toInstant(ZoneOffset.UTC)

  private val textFormat = InteractionFormat.TextInteractionFormat

  private def metadataOf(event: InteractionEvent[InteractionFormat.TextInteractionFormat.type]): EventMetadata =
    InteractionHistory.empty(textFormat).addEvent(event).metadata(event.eventId)

  private val history = InteractionHistoryJson.fromHistory(textFormat,
    InteractionHistory.empty(textFormat).addState(InteractionState("saved", UpdateImportance.MAJOR, at))).serialized

  private class Destination(initial: Map[String, String], prohibitReads: Boolean = false) extends SyncDestinationHandlerBasic {
    val values = State(initial)
    val cleared = Promise[Unit]()
    val syncLogger = SyncLogger(BasicLogger())
    val underlyingDefinition = SyncDestinationDefinition.defaultBrowserHistory

    def readAll(implicit ec: ExecutionContext): Future[Map[String, String]] = {
      assert(!prohibitReads, "must not read every saved record")
      Future.successful(values.now())
    }

    override def readElements(keys: Set[String])(using ec: ExecutionContext): Future[Map[String, String]] =
      Future.successful(values.now().view.filterKeys(keys).toMap)

    def readElement(key: String)(implicit ec: ExecutionContext): Future[String] = Future.successful(values.now()(key))

    def storeElement(key: String, value: String)(implicit ec: ExecutionContext): Future[SyncSuccess[String]] =
      updateElement(key, previous => value -> SyncSuccess.written(key, previous, value))

    def updateElement[R](key: String, update: Option[String] => (String, R))(using ec: ExecutionContext): Future[R] = Future {
      synchronized { // atomic, like the browser stores
        val (value, result) = update(values.now().get(key))
        values.update(_.updated(key, value))
        result
      }
    }

    def clearValue(key: String)(implicit ec: ExecutionContext): Future[SyncSuccess[String]] = {
      val removed = values.now().keySet.intersect(Set(key))
      values.update(_ - key)
      Future.successful(SyncSuccess.removed(removed))
    }

    def clearAll()(implicit ec: ExecutionContext): Future[SyncSuccess[String]] = {
      val removed = values.now().keySet
      values.set(Map.empty)
      cleared.success(())
      Future.successful(SyncSuccess.removed(removed))
    }
  }

  /** Every event `handler` holds for `keys`: listed, then asked for in full. */
  private def readAll(handler: SyncDestinationHistoryHandler, keys: SyncContext*): Future[Map[SyncContext, InteractionHistoryJson]] =
    handler.readHistoryInformation(HistoryRequest(Seq(HistoryQuery.AllKnown(keys.toSet)), Map.empty), EventSyncStrategy.SYNC_EVERYTHING).flatMap { listing =>
      val ids = keys.map(key => key -> (listing.metadataOnly.getOrElse(key, Nil).map(_.eventId) ++
        listing.historyOnlyLatest.get(key).toSeq.flatMap(_.eventIds)).toSet).filter(_._2.nonEmpty).toMap
      if ids.isEmpty then Future.successful(Map.empty)
      else handler.readHistoryInformation(HistoryRequest(Seq(HistoryQuery.Details(ids)), Map.empty), EventSyncStrategy.SYNC_EVERYTHING).map(_.full)
    }

  test("local reads look up only their own records, leaving out absent and malformed ones") {
    val invalid = context.toSyncContext("invalid_history")
    val foreign = key.copy(userId = "other")
    val handler = new Destination(Map(SyncContext.serializer.serialize(key) -> history,
      SyncContext.serializer.serialize(invalid) -> write("not JSON"), SyncContext.serializer.serialize(foreign) -> history),
      prohibitReads = true).forHistory()
    readAll(handler, key, invalid, context.toSyncContext("absent")).map { read =>
      assertEquals(read, Map(key -> InteractionHistoryJson.deserialize(history)))
    }
  }

  test("destinations answer listings with the latest answer in full and the rest as metadata, new and asked events in full") {
    import it.evadid.workbook.history.events.*
    def answer(value: String, seconds: Long) = AnswerChangedEvent[textFormat.type](value, at.plusSeconds(seconds), UpdateImportance.MAJOR)

    val (old, latest, added) = (answer("old", 1), answer("latest", 2), answer("added later", 3))
    val stored = InteractionHistoryJson.fromHistory(textFormat, InteractionHistory(textFormat, InteractionEvents(Set(old, latest))))
    val records = HistoryInformation.Stored.byEventTime(Map(key -> stored))

    def ids(history: InteractionHistoryJson) = history.eventIds

    val listing = HistoryInformation.answer(HistoryRequest(Seq(HistoryQuery.AllKnown(Set(key, context.toSyncContext("absent")))), Map.empty), records)
    assertEquals(listing.historyOnlyLatest.view.mapValues(ids).toMap, Map(key -> Set(latest.eventId)))
    assertEquals(listing.metadataOnly, Map(key -> Seq(metadataOf(old))))
    assertEquals(listing.cursors.keySet, Set(key), "an absent key is left out")
    val known = HistoryInformation.answer(HistoryRequest(Seq(HistoryQuery.AllKnown(Set(key))), Map(key -> Set(latest.eventId))), records)
    assertEquals((known.historyOnlyLatest, known.metadataOnly(key).toSet), (Map.empty, Set(metadataOf(old), metadataOf(latest))),
      "a latest answer the reader holds is not sent again")
    val grown = HistoryInformation.Stored.byEventTime(Map(key -> InteractionHistoryJson.fromHistory(textFormat,
      InteractionHistory(textFormat, InteractionEvents(Set(old, latest, added))))))
    val polled = HistoryInformation.answer(HistoryRequest(Seq(HistoryQuery.StoredSince(listing.cursors),
      HistoryQuery.Details(Map(key -> Set(old.eventId)))), Map.empty), grown)
    assertEquals(polled.full.view.mapValues(ids).toMap, Map(key -> Set(latest.eventId, added.eventId, old.eventId)),
      "events from the cursor on (inclusive for equal times) and the asked ones arrive in full")
    assert(Ordering[RemoteCursor].gt(polled.cursors(key), listing.cursors(key)))
  }

  test("separate and concurrent local deltas merge instead of overwriting saved answer events") {
    import it.evadid.workbook.history.events.*
    val destination = new Destination(Map.empty)
    val handler = destination.forHistory()

    def delta(value: String, offset: Long): InteractionHistoryJson = InteractionHistoryJson.fromHistory(textFormat,
      InteractionHistory.empty(textFormat).addEvent(AnswerChangedEvent[textFormat.type](value, at.plusNanos(offset), UpdateImportance.MAJOR)))

    val deltas = (1 to 8).map(index => delta(index.toString, index))
    Future.traverse(deltas)(json => handler.storeHistory(key, json)).flatMap { _ =>
      readAll(handler, key).map(restored => assertEquals(restored(key).toTyped.size, deltas.size))
    }
  }
  test("full local reset clears corrupt records without decoding histories or keys") {
    val destination = new Destination(Map("unreadable key" -> "invalid JSON"), prohibitReads = true)
    destination.forHistory().clearAllHistories(context).map { result =>
      assert(destination.cleared.isCompleted)
      assertEquals(result.elementsRemoved, Set.empty[SyncContext], "only history keys are reported")
    }
  }

  test("local stores confirm the sent events they hold after merging, distinguishing new from known events") {
    import it.evadid.workbook.history.events.*
    val handler = new Destination(Map.empty).forHistory()

    def answer(value: String, importance: UpdateImportance, offset: Long): InteractionEvent[textFormat.type] =
      AnswerChangedEvent[textFormat.type](value, at.plusSeconds(offset), importance)

    def json(events: InteractionEvent[textFormat.type]*): InteractionHistoryJson =
      InteractionHistoryJson.fromHistory(textFormat, InteractionHistory(textFormat, InteractionEvents(events.toSet)))

    val first = answer("first", UpdateImportance.MAJOR, 1)
    val superseded = answer("draft", UpdateImportance.TEMPORARY, 2)
    val latest = answer("latest", UpdateImportance.MAJOR, 3)
    handler.storeHistory(key, json(first)).flatMap { stored =>
      assertEquals((stored.elementsAdded, stored.elementsUnchanged), (Set(first.eventId), Set.empty[EventId]))
      handler.storeHistory(key, json(first, superseded, latest))
    }.map { stored =>
      assertEquals(stored.elementsAdded, Set(latest.eventId))
      assertEquals(stored.elementsUnchanged, Set(first.eventId))
      assert(!stored.elementsStored.contains(superseded.eventId), "the cleaned merge did not keep the temporary answer")
    }
  }

  test("a local record of another format is replaced by the sent history, whose format is the workbook element's") {
    import it.evadid.workbook.history.events.*
    val destination = new Destination(Map.empty)
    val handler = destination.forHistory()
    val checkbox = InteractionFormat.LabeledCheckboxInteractionFormat
    val changed = InteractionHistory.empty(checkbox).addEvent(AnswerChangedEvent[checkbox.type](true, at, UpdateImportance.MAJOR))
    val sent = InteractionHistoryJson.fromHistory(checkbox, changed)
    handler.storeHistory(key, InteractionHistoryJson.deserialize(history)).flatMap { _ =>
      handler.storeHistory(key, sent)
    }.flatMap { stored =>
      assertEquals(stored.elementsStored, sent.eventIds)
      assert(destination.syncLogger.getOut().contains(s"Replaced the stored history of ${key.keyForSerialisation}"), destination.syncLogger.getOut())
      readAll(handler, key)
    }.map(read => assertEquals(read(key).typedAs(checkbox), changed))
  }

  test("local removal reports the removed history contexts") {
    val other = context.toSyncContext("other")
    val handler = new Destination(Map(SyncContext.serializer.serialize(key) -> history, SyncContext.serializer.serialize(other) -> history)).forHistory()
    handler.clearValue(key).flatMap { removed =>
      assertEquals(removed.elementsRemoved, Set(key))
      handler.clearAllHistories(context)
    }.map(removed => assertEquals(removed.elementsRemoved, Set(other)))
  }

  test("a history that cannot be stored is reported and left unconfirmed without failing the others; failing all fails") {
    val failing = context.toSyncContext("failing")
    val logger = BasicLogger()
    val handler = new SyncDestinationHistoryHandler {
      val syncLogger = SyncLogger(logger)
      val definition = SyncDestinationDefinition.defaultBrowserHistory

      def clearValue(context: SyncContext)(implicit ec: ExecutionContext) = Future.successful(SyncSuccess.emptyNow[SyncContext]())

      def clearValues(context: UsageContext)(implicit ec: ExecutionContext) = Future.successful(SyncSuccess.emptyNow[SyncContext]())

      def clearAllHistories(context: UsageContext)(using ExecutionContext) = Future.successful(SyncSuccess.emptyNow[SyncContext]())

      def storeHistories(histories: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[it.evadid.workbook.history.events.EventId]])(using ExecutionContext) =
        SyncDestinationHistoryHandler.eachKey(histories.keys, syncLogger)(key =>
          if key == failing then throw IllegalStateException("quota exceeded")
          else Future.successful(SyncSuccess.immutable(histories(key).eventIds, Set.empty, histories(key).eventIds)))

      def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)(using ExecutionContext) =
        Future.successful(HistoryInformation.empty)
    }
    val saved = InteractionHistoryJson.deserialize(history)
    handler.storeHistories(Map(key -> saved, failing -> saved), Map.empty).flatMap { stored =>
      assertEquals(stored.elementsStored, saved.eventIds)
      assert(logger.getOut().contains("Recovered from exception by: Could not store the history of failing; the others were stored"), logger.getOut())
      handler.storeHistories(Map(failing -> saved), Map.empty).failed
    }.map(error => assertEquals(error.getMessage, "quota exceeded"))
  }

}
