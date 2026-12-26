package it.evadid.homepage.workbook.syncDestination

import it.evadid.workbook.sync.remote.HistoryRequest
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.history.events.EventId
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.LocalIndexedDbSyncDefinition
import it.evadid.workbook.sync.destination.SyncDestinationHistoryHandler
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UsageContext}
import org.scalajs.dom
import org.scalajs.dom.{IDBDatabase, IDBObjectStore, IDBTransaction, IDBTransactionMode}

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import java.util.UUID
import scala.util.chaining.scalaUtilChainingOps
import scala.util.{Failure, Success, Try}

/** The browser's store of the answers ([[LocalIndexedDbSyncDefinition]]): one record per event, so that a write adds
  * or removes the events it names without reading or rewriting the rest of the history.
  *
  * A record holds its context, the event's ID, the context's format and the event's JSON as the current codecs wrote
  * it. Writes follow [[InteractionHistoryJson.storing]]: the sent format decides, stored events that cannot be read in
  * it are replaced, and a context whose stored events conflict with the sent ones keeps them all and confirms none. The
  * synchronization decides what is kept ([[LocalIndexedDbSyncDefinition.retention]]) and names the events to remove.
  *
  * Events whose write has not committed are also kept synchronously in `localStorage` until it has, so that closing
  * or reloading the page right after a change loses nothing ([[LocalIndexedDbEventStore.Unconfirmed]]).
  *
  * The store replaces the one record per context that the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version wrote: opening it
  * imports their events and deletes that store ([[LocalIndexedDbEventStore.previousStore]]). This is part of the one
  * sanctioned exception to the persisted-data policy (docs/architecture/state-and-serialization.md, "Data written by the
  * DEPLOYED_FOR_GDP_DO_NOT_CHANGE version").
  */
final case class LocalIndexedDbEventStore(definition: LocalIndexedDbSyncDefinition, syncLogger: SyncLogger)
  extends SyncDestinationHistoryHandler {

  import LocalIndexedDbEventStore.*

  override def storeHistories(histories: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])
    (using ExecutionContext): Future[SyncSuccess[EventId]] = {
    val keys = histories.keySet ++ removed.filter(_._2.nonEmpty).keySet
    if keys.isEmpty then Future.successful(SyncSuccess.emptyNow()) else
      // The events are written before the transaction starts, so that a history that cannot be written fails alone.
      val sent = histories.flatMap((key, history) => Try(history.eventTexts).fold(error => {
        syncLogger.logExceptionWarn(s"Could not store the history of ${key.keyForSerialisation}; the others were stored", error)
        None
      }, texts => Some(key -> (history -> texts))))
      val database = openDatabase()
      // Openings write only earlier pages' unconfirmed events; this write keeps its own only now and removes them once committed.
      val unconfirmed = sent.toSeq.flatMap((key, written) => written._2.map((id, text) => Row(key, id, written._1.format.name, text)))
      Unconfirmed.add(unconfirmed, syncLogger)
      writeAll(database, keys, sent, removed).andThen { case Success(_) => Unconfirmed.remove(unconfirmed) }
  }

  /** Writes `sent` and removes `removed` for each of `keys` in one transaction. */
  private def writeAll(database: Future[IDBDatabase], keys: Set[SyncContext], sent: Map[SyncContext, (InteractionHistoryJson, Seq[(EventId, String)])],
      removed: Map[SyncContext, Set[EventId]])(using ExecutionContext): Future[SyncSuccess[EventId]] =
    IndexedDbAccess.inTransaction(database, storeName, IDBTransactionMode.readwrite, "IndexedDB event store transaction aborted") { (_, store) =>
      Future.sequence(keys.toSeq.map(key => IndexedDbAccess.onResult(store.getAll(rangeOf(key))) { found =>
        write(store, key, readRows(found), sent.get(key), removed.getOrElse(key, Set.empty))
      })).map(_.foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_)))
    }

  /** Writes one context's events in the transaction of `store`, with `stored` its records. */
  private def write(store: IDBObjectStore, key: SyncContext, stored: Seq[Row], sent: Option[(InteractionHistoryJson, Seq[(EventId, String)])],
      removed: Set[EventId]): SyncSuccess[EventId] = {
    val gone = stored.filter(row => removed(row.eventId))
    gone.foreach(row => store.delete(row.id))
    val removal = SyncSuccess.removed(gone.map(_.eventId).toSet)
    sent.fold(removal) { (history, texts) =>
      val live = stored.filterNot(row => removed(row.eventId))
      val sentIds = texts.map(_._1).toSet
      // The store keeps one record per event: where they are stored under the sent format, the rule needs only those
      // the sent history names; records of another format make the stored history unreadable in it.
      val needed = live.find(_.format != history.format.name).fold(live.filter(row => sentIds(row.eventId)).map(history.format.name -> _))(
        foreign => live.map(foreign.format -> _))
      InteractionHistoryJson.storing(history)(needed.headOption.map((format, _) => InteractionHistoryJson(InteractionFormat.fromName(format),
        InteractionFormat.codecsFor(history.format).historyOf(needed.map((_, row) => JsonText.parse(row.event)))))) match {
        case Failure(error) =>
          syncLogger.logExceptionWarn(s"Kept the stored history of ${key.keyForSerialisation}: it conflicts with the events to store", error)
          removal
        case Success(storing) =>
          storing.report(key.keyForSerialisation, syncLogger.logExceptionWarn)
          val replaced = if storing.replaced.isDefined then live else Nil
          replaced.foreach(row => store.delete(row.id))
          val keptIds = live.filterNot(replaced.contains).map(_.eventId).toSet
          // A sent event takes the place of an unreadable stored one of its ID (the put replaces its record).
          val added = texts.filterNot((id, _) => storing.kept(id))
          added.foreach((id, text) => store.put(Row(key, id, history.format.name, text).toJs))
          removal.combine(SyncSuccess.removed(replaced.map(_.eventId).toSet))
            .combine(SyncSuccess.immutable(sentIds, storing.kept, keptIds ++ added.map(_._1)))
      }
    }
  }

  override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
    (using ExecutionContext): Future[HistoryInformation] = {
    val keys = request.keys.toSeq
    // Keys asked only for their latest answer decode only that answer and its feedback, not the whole history.
    val beyondLatest = request.keysBeyondLatest
    if keys.isEmpty then Future.successful(HistoryInformation.empty) else
      inTransaction(IDBTransactionMode.readonly, "IndexedDB event read aborted") { (_, store) =>
        Future.sequence(keys.map(key => IndexedDbAccess.onResult(store.getAll(rangeOf(key)))(found => key -> readRows(found))))
      }.map { found =>
        val stored = found.filter(_._2.nonEmpty).toMap
        val reading = stored.map((key, rows) => key -> (rows, if beyondLatest(key) then InteractionHistoryJson.ofEvents else InteractionHistoryJson.latestOfEvents))
        HistoryInformation.answer(request, HistoryInformation.Stored.byEventTime(InteractionHistoryJson.readable(reading)({ case (rows, read) => history(rows, read) }, strategy,
          (key, error) => syncLogger.logExceptionWarn(s"Left out unreadable data of the history of ${key.keyForSerialisation}", error))),
          inFull = true)
      }
  }

  /** A context's history of its records, read by `read`; records of another format than the first are ignored with a
    * warning.
    */
  private def history(rows: Seq[Row], read: (InteractionFormat, Iterable[String]) => InteractionHistoryJson): InteractionHistoryJson = {
    val format = rows.head.format
    val (same, other) = rows.partition(_.format == format)
    if other.nonEmpty then syncLogger.logExceptionWarn(s"Ignored ${other.size} stored events of another format",
      IllegalStateException(s"The context ${rows.head.context} holds events of $format and ${other.map(_.format).distinct.mkString(", ")}"))
    read(InteractionFormat.fromName(format), same.map(_.event))
  }

  /** The records of `found`; one of another layout is left out with a warning, so that it cannot hide the others. */
  private def readRows(found: js.Array[dom.IDBValue]): Seq[Row] = found.toSeq.flatMap(record => Row.of(record.asInstanceOf[js.Any]).fold(error => {
    syncLogger.logExceptionWarn("Ignored an unreadable IndexedDB record", error)
    None
  }, Some(_)))

  override def clearValue(context: SyncContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] =
    clear(Some(rangeOf(context)), Function.const(true))

  override def clearValues(context: UsageContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] =
    clear(None, _.toUsageContext == context)

  override def clearAllHistories(context: UsageContext)(using ExecutionContext): Future[SyncSuccess[SyncContext]] =
    clear(None, Function.const(true))

  /** Deletes the records in `range` (all where None) whose context `matches`; the result names those contexts. */
  private def clear(range: Option[dom.IDBKeyRange], matches: SyncContext => Boolean)(using ExecutionContext): Future[SyncSuccess[SyncContext]] =
    inTransaction(IDBTransactionMode.readwrite, "IndexedDB event clear aborted") { (_, store) =>
      IndexedDbAccess.onResult(range.fold(store.getAll())(store.getAll(_))) { found =>
        val rows = readRows(found).flatMap(row => SyncContext.serializer.tryDeserialize(row.context).toOption.filter(matches).map(_ -> row))
        rows.foreach((_, row) => store.delete(row.id))
        SyncSuccess.removed(rows.map(_._1).toSet)
      }
    }

  private def inTransaction[A](mode: IDBTransactionMode, abortMessage: => String)(
      start: (IDBTransaction, IDBObjectStore) => Future[A])(using ExecutionContext): Future[A] =
    IndexedDbAccess.inTransaction(openDatabase(), storeName, mode, abortMessage)(start)

  /** Opens the database once the [[Unconfirmed]] events of earlier pages are written, so that every read and write
    * sees them. This page's own unconfirmed events belong to writes still under way and are left to them. The first
    * opening that finds an earlier page's events marks them as this page's before it writes them, so that openings
    * meanwhile do not write them again; a write of them that fails is reported and retried by the next page.
    */
  private def openDatabase()(using ExecutionContext): Future[IDBDatabase] = {
    val unconfirmed = Unconfirmed.takeOverEarlier(syncLogger)
    if unconfirmed.isEmpty then openConnection() else {
      val sent = unconfirmed.groupBy(row => (row.context, row.format)).toSeq.flatMap { case ((context, format), rows) =>
        Try {
          val key = SyncContext.serializer.tryDeserialize(context).toOption.getOrElse(throw IllegalArgumentException(s"Unreadable context $context"))
          key -> InteractionHistoryJson.ofEvents(InteractionFormat.fromName(format), rows.map(_.event))
        }.fold(error => {
          syncLogger.logExceptionWarn(s"Dropped unreadable unconfirmed events of $context", error)
          Unconfirmed.remove(rows)
          None
        }, (key, history) => {
          // Unreadable events are reported and not written; their items are removed with the others once written.
          history.reportUnreadable(context, syncLogger.logExceptionWarn)
          Some(key -> (history -> history.eventTexts))
        })
      }.toMap[SyncContext, (InteractionHistoryJson, Seq[(EventId, String)])]
      writeAll(openConnection(), sent.keySet, sent, Map.empty).transformWith { outcome =>
        outcome.fold(syncLogger.logExceptionWarn("Could not write the unconfirmed events of an earlier page; they are kept for the next page", _),
          _ => Unconfirmed.remove(unconfirmed))
        openConnection()
      }
    }
  }

  private def openConnection(): Future[IDBDatabase] =
    IndexedDbAccess.open(dbName, dbVersion) { (db, upgrade, _) =>
      if !db.objectStoreNames.contains(storeName) then db.createObjectStore(storeName, IndexedDbAccess.keyPath("id"))
      if db.objectStoreNames.contains(previousStore) then importPrevious(db, upgrade)
    }

  /** Splits every readable record of [[previousStore]] into its events, then deletes that store; a record that cannot
    * be read is dropped with a warning.
    */
  private def importPrevious(db: IDBDatabase, upgrade: IDBTransaction): Unit = {
    val events = upgrade.objectStore(storeName)
    val request = upgrade.objectStore(previousStore).getAll()
    request.onsuccess = (_: dom.Event) => {
      val imported = request.result.toSeq.map(record => Try {
        val stored = fields(record.asInstanceOf[js.Any])
        val context = text(stored.id, "id")
        val history = InteractionHistoryJson.deserialize(text(stored.value, "value"))
        history.eventTexts.map((id, text) => Row(context, id, history.format.name, text))
      })
      imported.foreach(_.fold(error => syncLogger.logExceptionWarn("Dropped an unreadable history of the previous browser store", error),
        _.foreach(row => events.put(row.toJs))))
      db.deleteObjectStore(previousStore)
    }
  }
}

object LocalIndexedDbEventStore {
  private val dbName = "EvaDidInteractionDB"
  /** Version 2 holds [[storeName]] instead of [[previousStore]]. */
  private val dbVersion = 2
  private val storeName = "events"
  /** The store of earlier versions: one record per context, holding its whole history. */
  private[syncDestination] val previousStore = "variableHistoryStore"

  /** Separates a record's context from its event's ID in its key, so that a context's records form one key range. */
  private val separator = "\u0000"

  private def rangeOf(context: SyncContext): dom.IDBKeyRange = {
    val prefix = SyncContext.serializer.serialize(context)
    dom.IDBKeyRange.bound(prefix + separator, prefix + "\u0001", false, true)
  }

  /** A stored record's fields; JS values are checked before they become Scala values, so that a record of another
    * layout fails here instead of reaching readers as `undefined`.
    */
  private def fields(stored: js.Any): js.Dynamic =
    if js.typeOf(stored) != "object" || stored == null then
      throw new IllegalArgumentException(s"IndexedDB record is ${if stored == null then "null" else js.typeOf(stored)}, not an object")
    else stored.asInstanceOf[js.Dynamic]

  private def text(value: js.Any, name: String): String =
    if js.typeOf(value) == "string" then value.asInstanceOf[String]
    else throw new IllegalArgumentException(s"IndexedDB record field '$name' is ${js.typeOf(value)}, not a string")

  /** The events of writes not yet committed, kept in the browser's `localStorage` (one item per record, under
    * [[unconfirmedPrefix]], with the [[page]] that keeps it): it is written synchronously, so it holds the last events
    * when the page is closed while their write is still under way (opening the database and the transaction take
    * several tasks, which a closed page no longer runs). The next page writes them ([[openDatabase]]); a committed
    * write removes its own.
    */
  private object Unconfirmed {
    private def storage: Option[dom.Storage] = Try(Option(dom.window.localStorage)).toOption.flatten

    private def keep(storage: dom.Storage, row: Row): Unit =
      storage.setItem(unconfirmedPrefix + row.id, js.JSON.stringify(js.Object.assign(row.toJs.asInstanceOf[js.Object],
        js.Dynamic.literal(page = page).asInstanceOf[js.Object])))

    def add(rows: Seq[Row], logger: SyncLogger): Unit = storage.foreach(storage => rows.foreach(row =>
      Try(keep(storage, row)).failed.foreach(logger.logExceptionWarn("Could not keep an event until its write has committed", _))))

    def remove(rows: Seq[Row]): Unit = storage.foreach(storage => rows.foreach(row => Try(storage.removeItem(unconfirmedPrefix + row.id))))

    /** The kept events of earlier pages, from now on kept as this page's; an unreadable item is removed with a warning. */
    def takeOverEarlier(logger: SyncLogger): Seq[Row] = storage.toSeq.flatMap { storage =>
      val keys = (0 until storage.length).flatMap(index => Option(storage.key(index))).filter(_.startsWith(unconfirmedPrefix))
      keys.flatMap(key => Try {
        val item = fields(js.JSON.parse(storage.getItem(key)))
        (text(item.page, "page"), Row.of(item).get)
      }.fold(error => {
        logger.logExceptionWarn("Dropped an unreadable unconfirmed event", error)
        Try(storage.removeItem(key))
        None
      }, (keptBy, row) => Option.when(keptBy != page)(row)))
    }.tap(rows => storage.foreach(storage => rows.foreach(row => Try(keep(storage, row)))))
  }

  /** This page's mark on the [[Unconfirmed]] events it keeps. */
  private[syncDestination] val page: String = UUID.randomUUID().toString

  private val unconfirmedPrefix = s"$dbName.unconfirmed$separator"

  private final case class Row(context: String, eventId: EventId, format: String, event: String) {
    def id: String = context + separator + eventId.value

    def toJs: js.Dynamic = js.Dynamic.literal(id = id, context = context, eventId = eventId.value, format = format, event = event)
  }

  private object Row {
    def apply(context: SyncContext, eventId: EventId, format: String, event: String): Row =
      Row(SyncContext.serializer.serialize(context), eventId, format, event)

    /** A record this store wrote. */
    def of(stored: js.Any): Try[Row] = Try {
      val record = fields(stored)
      Row(text(record.context, "context"), EventId(text(record.eventId, "eventId")), text(record.format, "format"), text(record.event, "event"))
    }
  }
}
