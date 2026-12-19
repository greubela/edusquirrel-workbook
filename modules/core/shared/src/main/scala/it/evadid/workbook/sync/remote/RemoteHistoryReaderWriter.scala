package it.evadid.workbook.sync.remote

import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.sync.{EventSyncStrategy, SyncSuccess}
import it.evadid.workbook.history.events.{EventId, EventMetadata, InteractionEvent}
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Where a destination stands in its own record of stored events, written and read only by its reader. Cursors of one
  * reader compare by their text: a later position has a greater text.
  */
final case class RemoteCursor(position: String) derives ReadWriter

object RemoteCursor {
  given Ordering[RemoteCursor] = Ordering.by(_.position)
}

/** What a read asks a destination for. */
sealed trait HistoryQuery[K] derives ReadWriter

object HistoryQuery {
  /** Every event the destination holds for `keys` (on start-up and in occasional full comparisons). */
  final case class AllKnown[K](keys: Set[K]) extends HistoryQuery[K]

  /** The events stored for each key since its cursor (polling). */
  final case class StoredSince[K](cursors: Map[K, RemoteCursor]) extends HistoryQuery[K]

  /** The content of these events, each of which the destination reported before. */
  final case class Details[K](events: Map[K, Set[EventId]]) extends HistoryQuery[K]

  /** Only the latest answer with its feedback for `keys`, asked for before [[AllKnown]] when a page starts, so that it
    * shows each answer before the rest of its history is read. It lists nothing: no cursor, no metadata.
    */
  final case class Latest[K](keys: Set[K]) extends HistoryQuery[K]
}

/** `latestFullyKnown` names, per key, the latest answer and its feedback that the cache holds in full, so that the
  * destination need not send them again.
  */
final case class HistoryRequest[K](queries: Seq[HistoryQuery[K]], latestFullyKnown: Map[K, Set[EventId]]) derives ReadWriter {
  def keys: Set[K] = queries.flatMap(HistoryRequest.keysOf).toSet

  /** The keys a query other than [[HistoryQuery.Latest]] asks for: those whose store must read more than the latest
    * answer.
    */
  def keysBeyondLatest: Set[K] = queries.filter {
    case HistoryQuery.Latest(_) => false
    case _ => true
  }.flatMap(HistoryRequest.keysOf).toSet
}

object HistoryRequest {
  private def keysOf[K](query: HistoryQuery[K]): Set[K] = query match {
    case HistoryQuery.AllKnown(keys) => keys
    case HistoryQuery.StoredSince(cursors) => cursors.keySet
    case HistoryQuery.Details(events) => events.keySet
    case HistoryQuery.Latest(keys) => keys
  }
}

/** A destination's answer. It decides what to send in full: it must send every event asked for by ID in full, may send
  * as much in full as is reasonable, and should send the latest answer with its feedback in full
  * (`historyOnlyLatest`, merged first) unless the request names it as known. Events it only reports are
  * `metadataOnly`. `cursors` are the positions reached by the queries that ask for every or every new event.
  */
final case class HistoryResponse[K, F <: InteractionFormat](
    historyOnlyLatest: Map[K, Seq[InteractionEvent[F]]],
    full: Map[K, Seq[InteractionEvent[F]]],
    metadataOnly: Map[K, Seq[EventMetadata]],
    cursors: Map[K, RemoteCursor])

object HistoryResponse {
  def empty[K, F <: InteractionFormat]: HistoryResponse[K, F] = HistoryResponse(Map.empty, Map.empty, Map.empty, Map.empty)
}

/** Data reader for event-based history. */
trait RemoteHistoryDataReader[K, F <: InteractionFormat] {
  /** Answers every query of `request`; a missing key holds nothing. The strategy selects what the destination
    * reports of its stored history.
    */
  def fetch(logger: SyncLogger, request: HistoryRequest[K], strategy: EventSyncStrategy): Future[HistoryResponse[K, F]]

  def flush(logger: SyncLogger, forceFlush: Boolean): Unit = ()
}

/** Data writer for event-based history. A result names the sent events stored and the events removed once the write
  * has committed.
  */
trait RemoteHistoryDataWriter[K, F <: InteractionFormat] {
  /** Stores `values` and removes the events of `removed`, which only a destination that keeps only what it is sent
    * ([[RemoteHistoryReaderWriter.keepsOnlySelection]]) is asked for.
    */
  def writeAll(logger: SyncLogger, values: Map[K, InteractionHistory[F]], removed: Map[K, Set[EventId]]): Future[SyncSuccess[EventId]]

  def flush(logger: SyncLogger, forceFlush: Boolean): Unit = ()
}

/** Reader/Writer for event-based history. */
trait RemoteHistoryReaderWriter[K, F <: InteractionFormat] {
  def reader: RemoteHistoryDataReader[K, F]

  def writer: RemoteHistoryDataWriter[K, F]

  /** Whether the destination keeps only its strategy's selection of the local history (a local store), so that
    * events it holds beyond it are removed; a server keeps everything it was sent.
    */
  def keepsOnlySelection: Boolean = false
}
