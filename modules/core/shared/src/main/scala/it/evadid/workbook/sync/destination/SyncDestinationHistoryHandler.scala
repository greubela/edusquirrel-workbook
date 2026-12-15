package it.evadid.workbook.sync.destination


import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.util.logging.derived.ConsoleLogger
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.core.datastructures.storage.remote.HistoryRequest
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UsageContext}
import it.evadid.workbook.history.events.EventId
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}

trait SyncDestinationHistoryHandler {

  def syncLogger: SyncLogger

  def definition: SyncDestinationDefinition

  def clearValue(context: SyncContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]]

  def clearValues(context: UsageContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]]

  /** Full user reset across workbooks; local answer stores are cleared completely. */
  def clearAllHistories(context: UsageContext)(using ExecutionContext): Future[SyncSuccess[SyncContext]]

  /** The result names the sent events that are stored once the write has committed. */
  def storeHistory(syncContext: SyncContext, history: InteractionHistoryJson)(using ExecutionContext): Future[SyncSuccess[EventId]]

  /** Stores each history on its own: one that cannot be stored is reported and left unconfirmed without failing the
    * others; the result fails only when none could be stored.
    */
  def storeHistories(histories: Map[SyncContext, InteractionHistoryJson])(using ExecutionContext): Future[SyncSuccess[EventId]] =
    Future.traverse(histories.toList)((key, history) => scala.util.Try(storeHistory(key, history)).fold(Future.failed, identity)
      .transform(outcome => scala.util.Success(key -> outcome))).flatMap { outcomes =>
      val failed = outcomes.collect { case (key, scala.util.Failure(error)) => key -> error }
      if failed.nonEmpty && failed.size == outcomes.size then Future.failed(failed.head._2) else {
        failed.foreach((key, error) => syncLogger.logExceptionWarn(s"Could not store the history of ${key.keyForSerialisation}; the others were stored", error))
        Future.successful(outcomes.collect { case (_, scala.util.Success(stored)) => stored }.foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_)))
      }
    }

  def flush(forceFlush: Boolean): Unit = {}

  /** Answers `request` by [[HistoryInformation.answer]]; the strategy selects what the destination reports of its
    * stored histories, and unreadable records are discarded where they are decoded.
    */
  def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)(using ExecutionContext): Future[HistoryInformation]

  lazy val toBuffered: BufferedSyncDestinationHandler = {
    BufferedSyncDestinationHandler(this)
  }

}


object SyncDestinationHistoryHandler {

  /** Stored records by their text, as [[fromBasic]] handlers read or wrote them: a record is decoded once, and a store
    * finds the record it wrote last with its history and its events' JSON ([[InteractionHistoryJson.merge]]), so that it
    * neither decodes nor encodes the events stored before.
    */
  private val records = EvaDataCache[RecordText, scala.util.Try[InteractionHistoryJson]](ConsoleLogger("Stored interaction histories"),
    SyncCacheFunction(record => scala.util.Try(InteractionHistoryJson.deserialize(record.text))), capacity = Some(256))

  /** A record's text as the key of [[records]], hashed by its length: every store looks up the record it replaces, and
    * reading the text for a hash (megabytes for a long history, on every keystroke, as browsers neither keep a string's
    * hash nor flatten a written text before it is read) cost as much as the history is long. Records of one length
    * still compare in full.
    */
  private final case class RecordText(text: String) {
    override def hashCode: Int = text.length
  }

  /** A stored record, or None (logged) when it cannot be read. */
  private def decoded(json: String, logger: SyncLogger): Option[InteractionHistoryJson] =
    records.tryLoadingSync(RecordText(json))(using ExecutionContext.global).flatten.fold(error => {
      logger.logExceptionWarn("Discarding malformed interaction history", error)
      None
    }, Some(_))

  def fromBasic(basic: SyncDestinationHandlerBasic): SyncDestinationHistoryHandler = {
    val typed = SyncDestinationHandlerForType.fromBasic(basic, SyncContext.serializer, it.evadid.core.util.io.Serializer.rawStringIO)

    new SyncDestinationHistoryHandler {
      override def syncLogger: SyncLogger = basic.syncLogger

      override def definition: SyncDestinationDefinition = basic.underlyingDefinition

      override def clearAllHistories(context: UsageContext)(using ExecutionContext): Future[SyncSuccess[SyncContext]] =
        basic.clearAll().map(_.collect(Function.unlift(key => SyncContext.serializer.tryDeserialize(key).toOption)))

      override def clearValue(context: SyncContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] = typed.clearValue(context)

      override def clearValues(context: UsageContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] =
        typed.readFullStore.flatMap(stored => Future.traverse(stored.keys.filter(_.toUsageContext == context).toSeq)(clearValue)
          .map(_.foldLeft(SyncSuccess.emptyNow[SyncContext]())(_.combine(_))))

      override def storeHistory(context: SyncContext, incoming: InteractionHistoryJson)(using ExecutionContext): Future[SyncSuccess[EventId]] =
        basic.updateElement(SyncContext.serializer.serialize(context), previous => {
          val saved = previous.flatMap(decoded(_, syncLogger))
          // A context keeps one format: events of another are inconsistent and ignored, unless the record holds none.
          if saved.exists(record => record.format != incoming.format && record.eventIds.nonEmpty) then {
            syncLogger.logExceptionWarn(s"Ignored the history of ${context.keyForSerialisation} to store",
              IllegalArgumentException(s"It has the format ${incoming.format.name}, the stored one ${saved.get.format.name}"))
            previous.get -> SyncSuccess.emptyNow[EventId]()
          } else scala.util.Try(saved.filter(_.format == incoming.format).fold(incoming)(_.merge(incoming))).fold(error => {
            // Events are immutable: a stored record whose events conflict with the sent ones is kept as it is, and none
            // of the sent events counts as stored, since an ID it holds may name another event.
            syncLogger.logExceptionWarn(s"Kept the stored history of ${context.keyForSerialisation}: it conflicts with the events to store", error)
            previous.getOrElse(incoming.serialized) -> SyncSuccess.emptyNow[EventId]()
          }, merged => {
            val text = merged.serialized
            records.informAboutResult(RecordText(text), scala.util.Success(merged))
            text -> SyncSuccess.immutable(incoming.eventIds, saved.filter(_.format == incoming.format).fold(Set.empty)(_.eventIds), merged.eventIds)
          })
        })

      /** The readable records of `keys` alone: every entry reads its own record on each synchronization, so reading the
        * whole store there would cost the number of entries times the size of all their histories.
        */
      private def readRecords(keys: Seq[SyncContext])(using ExecutionContext): Future[Map[SyncContext, InteractionHistoryJson]] = {
        val byText = keys.map(key => SyncContext.serializer.serialize(key) -> key).toMap
        basic.readElements(byText.keySet).map(_.flatMap((text, json) => decoded(json, syncLogger).map(byText(text) -> _)))
      }

      override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
          (using ExecutionContext): Future[HistoryInformation] =
        readRecords(request.keys.toSeq).map(found => HistoryInformation.answer(request,
          HistoryInformation.Stored.byEventTime(InteractionHistoryJson.readable(found)(identity, strategy,
            (key, error) => syncLogger.logExceptionWarn(s"Discarded the unreadable history of ${key.keyForSerialisation}", error))),
          inFull = true))
    }
  }

}
