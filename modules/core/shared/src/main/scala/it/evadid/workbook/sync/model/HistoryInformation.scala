package it.evadid.workbook.sync.model

import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteCursor}
import it.evadid.core.util.io.serializer.DefaultSerializer
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{EventId, EventKind, EventMetadata}
import it.evadid.workbook.sync.SyncContext
import upickle.default.ReadWriter

/** A destination's answer to a [[HistoryRequest]] as self-describing envelopes, the transport form of
  * [[it.evadid.workbook.sync.remote.HistoryResponse]]: what a handler and the backend's
  * `fetch-history-information-request` answer.
  */
final case class HistoryInformation(
    historyOnlyLatest: Map[SyncContext, InteractionHistoryJson],
    full: Map[SyncContext, InteractionHistoryJson],
    metadataOnly: Map[SyncContext, Seq[EventMetadata]],
    cursors: Map[SyncContext, RemoteCursor]) derives ReadWriter {

  /** Both answers; a key's content of both is merged, `other`'s cursor wins. */
  def combine(other: HistoryInformation): HistoryInformation = HistoryInformation(
    HistoryInformation.merged(historyOnlyLatest, other.historyOnlyLatest), HistoryInformation.merged(full, other.full),
    (metadataOnly.keySet ++ other.metadataOnly.keySet).map(key =>
      key -> (metadataOnly.getOrElse(key, Nil) ++ other.metadataOnly.getOrElse(key, Nil)).distinct).toMap,
    cursors ++ other.cursors)

  /** The part of this answer that concerns `keys`. */
  def restrictedTo(keys: Set[SyncContext]): HistoryInformation = HistoryInformation(
    historyOnlyLatest.filter((key, _) => keys(key)), full.filter((key, _) => keys(key)),
    metadataOnly.filter((key, _) => keys(key)), cursors.filter((key, _) => keys(key)))
}

object HistoryInformation {
  val empty: HistoryInformation = HistoryInformation(Map.empty, Map.empty, Map.empty, Map.empty)

  private def merged(first: Map[SyncContext, InteractionHistoryJson], second: Map[SyncContext, InteractionHistoryJson])
  : Map[SyncContext, InteractionHistoryJson] =
    second.foldLeft(first) { case (all, (key, history)) => all.updated(key, all.get(key).fold(history)(_.merge(history))) }

  /** A stored history as a destination answers from it: the metadata of the strategy's selection of its events, the
    * position its record reached, the events stored after a given position (by the store's own order, not by event
    * time), and `contents`, which holds at least the events an answer sends in full ([[contentsNeeded]]): a store that
    * reads contents apart from metadata (the browser's event store) reads only those.
    */
  final case class Stored(metadata: Seq[EventMetadata], cursor: Option[RemoteCursor], storedAfter: RemoteCursor => Set[EventId],
      contents: InteractionHistoryJson)

  object Stored {
    /** A stored history whose contents are all read. */
    def complete(history: InteractionHistoryJson, cursor: Option[RemoteCursor], storedAfter: RemoteCursor => Set[EventId]): Stored =
      Stored(history.metadata, cursor, storedAfter, history)

    /** Histories stored whole (local stores, the blob layout), positioned by event time ([[byEventTimeOf]]). */
    def byEventTime(histories: Map[SyncContext, InteractionHistoryJson]): Map[SyncContext, Stored] =
      histories.map((key, history) => key -> byEventTimeOf(history.metadata, history))

    /** Positioned by event time: the cursor is the latest event's time ([[DefaultSerializer.instantText]], which sorts by
      * time), and the events stored after it are those from that time on (inclusively, as a write may add events of the
      * same time). An event stored later with an earlier time is found by the next full comparison.
      */
    def byEventTimeOf(events: Seq[EventMetadata], contents: InteractionHistoryJson): Stored = {
      def position(event: EventMetadata) = RemoteCursor(DefaultSerializer.instantText(event.timestamp))

      Stored(events, events.map(position).maxOption,
        from => events.filter(event => Ordering[RemoteCursor].gteq(position(event), from)).map(_.eventId).toSet, contents)
    }
  }

  /** The one answer rule of the destinations. A listing (`AllKnown`) sends every event: the latest answer with its
    * feedback in full (unless the request names it as known) and the others as metadata, whose contents a reader asks
    * for by `Details` where it wants them. `Latest` sends only that latest answer with its feedback (unless known), as
    * `historyOnlyLatest`. `StoredSince` sends the events stored after the cursor in full, `Details` the requested ones.
    * A key the store does not hold is left out.
    */
  def answer(request: HistoryRequest[SyncContext], stored: Map[SyncContext, Stored]): HistoryInformation = {
    val needed = contentsNeeded(request, stored)
    request.queries.foldLeft(empty) { (response, query) =>
      val answered = query match {
        case HistoryQuery.AllKnown(keys) => keys.toSeq.flatMap(key => stored.get(key).map(key -> _)).map { (key, record) =>
          val sent = latestToSend(request, key, record)
          HistoryInformation(if sent.isEmpty then Map.empty else Map(key -> record.contents.only(sent)), Map.empty,
            Map(key -> record.metadata.filterNot(event => sent(event.eventId))), record.cursor.map(key -> _).toMap)
        }
        case HistoryQuery.Latest(keys) => keys.toSeq.flatMap(key => stored.get(key).map(key -> _)).flatMap { (key, record) =>
          Some(latestToSend(request, key, record)).filter(_.nonEmpty).map(sent =>
            HistoryInformation(Map(key -> record.contents.only(sent)), Map.empty, Map.empty, Map.empty))
        }
        case HistoryQuery.StoredSince(cursors) => cursors.toSeq.flatMap((key, from) => stored.get(key).map { record =>
          HistoryInformation(Map.empty, Map(key -> record.contents.only(record.storedAfter(from))), Map.empty,
            Map(key -> record.cursor.fold(from)(Ordering[RemoteCursor].max(_, from))))
        })
        case HistoryQuery.Details(events) => events.toSeq.flatMap((key, ids) => stored.get(key).map(record =>
          HistoryInformation(Map.empty, Map(key -> record.contents.only(ids)), Map.empty, Map.empty)))
      }
      answered.foldLeft(response)(_.combine(_))
    }
  }

  /** Per key, the events whose contents [[answer]] sends in full; read from the metadata alone. */
  def contentsNeeded(request: HistoryRequest[SyncContext], stored: Map[SyncContext, Stored]): Map[SyncContext, Set[EventId]] =
    request.queries.flatMap {
      case HistoryQuery.AllKnown(keys) => keys.toSeq.flatMap(key => stored.get(key).map(record => key -> latestToSend(request, key, record)))
      case HistoryQuery.Latest(keys) => keys.toSeq.flatMap(key => stored.get(key).map(record => key -> latestToSend(request, key, record)))
      case HistoryQuery.StoredSince(cursors) => cursors.toSeq.flatMap((key, from) => stored.get(key).map(record => key -> record.storedAfter(from)))
      case HistoryQuery.Details(events) => events.toSeq.filter((key, _) => stored.contains(key))
    }.groupMapReduce(_._1)(_._2)(_ ++ _)

  /** The latest answer of `record` with its feedback, unless the request names them as known. */
  private def latestToSend(request: HistoryRequest[SyncContext], key: SyncContext, record: Stored): Set[EventId] = {
    val latest = latestAnswerWithFeedback(record.metadata)
    val known = request.latestFullyKnown.getOrElse(key, Set.empty)
    if latest.nonEmpty && latest.subsetOf(known) then Set.empty[EventId] else latest
  }

  /** The latest answer ([[InteractionHistory.latestBy]]) with the feedback that names it, by metadata: the rule of
    * [[InteractionHistory.latestAnswerEvents]] for stores that list without decoding contents, which a history derives
    * from its contents instead, so that it fingerprints only its latest answer.
    */
  private def latestAnswerWithFeedback(events: Seq[EventMetadata]): Set[EventId] =
    InteractionHistory.latestBy(events.filter(_.kind == EventKind.Answer))(identity).fold(Set.empty[EventId]) { answer =>
      events.filter(event => event.kind != EventKind.Answer && event.reference.exists(answer.reference.contains)).map(_.eventId).toSet + answer.eventId
    }
}
