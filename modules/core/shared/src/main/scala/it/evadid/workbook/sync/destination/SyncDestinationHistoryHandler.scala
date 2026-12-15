package it.evadid.workbook.sync.destination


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

  /** Stores `histories` and removes the events of `removed` (asked only of local stores, which keep only what they are
    * sent). The result names the sent events stored and the events removed once the write has committed. A history
    * that cannot be stored is reported and left unconfirmed without failing the others; the result fails only when
    * none could be stored.
    */
  def storeHistories(histories: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])
      (using ExecutionContext): Future[SyncSuccess[EventId]]

  final def storeHistory(context: SyncContext, history: InteractionHistoryJson)(using ExecutionContext): Future[SyncSuccess[EventId]] =
    storeHistories(Map(context -> history), Map.empty)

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

  /** A stored record, or None (logged) when it cannot be read. */
  private def decoded(json: String, logger: SyncLogger): Option[InteractionHistoryJson] =
    scala.util.Try(InteractionHistoryJson.deserialize(json)).fold(error => {
      logger.logExceptionWarn("Discarding malformed interaction history", error)
      None
    }, Some(_))

  /** Writes each key on its own: one that cannot be written is reported and left unconfirmed without failing the
    * others; the result fails only when none could be written.
    */
  private[destination] def eachKey(keys: Iterable[SyncContext], logger: SyncLogger)(storeKey: SyncContext => Future[SyncSuccess[EventId]])
      (using ExecutionContext): Future[SyncSuccess[EventId]] =
    Future.traverse(keys.toList)(key => scala.util.Try(storeKey(key)).fold(Future.failed, identity)
      .transform(outcome => scala.util.Success(key -> outcome))).flatMap { outcomes =>
      val failed = outcomes.collect { case (key, scala.util.Failure(error)) => key -> error }
      if failed.nonEmpty && failed.size == outcomes.size then Future.failed(failed.head._2) else {
        failed.foreach((key, error) => logger.logExceptionWarn(s"Could not store the history of ${key.keyForSerialisation}; the others were stored", error))
        Future.successful(outcomes.collect { case (_, scala.util.Success(stored)) => stored }.foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_)))
      }
    }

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

      override def storeHistories(histories: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])
          (using ExecutionContext): Future[SyncSuccess[EventId]] = {
        // A key only to remove from is written only where a record exists.
        val removeOnly = removed.keySet -- histories.keySet
        readRecords(removeOnly.toSeq).flatMap(found => eachKey(histories.keySet ++ found.keySet, syncLogger)(key =>
          update(key, histories.get(key), removed.getOrElse(key, Set.empty))))
      }

      private def update(context: SyncContext, incoming: Option[InteractionHistoryJson], removed: Set[EventId])
          (using ExecutionContext): Future[SyncSuccess[EventId]] =
        basic.updateElement(SyncContext.serializer.serialize(context), previous => {
          val saved = previous.flatMap(decoded(_, syncLogger))
          val kept = saved.map(record => record.only(id => !removed(id)))
          val gone = saved.fold(Set.empty[EventId])(_.eventIds) -- kept.fold(Set.empty[EventId])(_.eventIds)
          incoming match {
            case None => kept.fold(previous.get -> SyncSuccess.emptyNow[EventId]())(record => record.serialized -> SyncSuccess.removed(gone))
            // A context keeps one format: events of another are inconsistent and ignored, unless the record holds none.
            case Some(sent) if kept.exists(record => record.format != sent.format && record.eventIds.nonEmpty) =>
              syncLogger.logExceptionWarn(s"Ignored the history of ${context.keyForSerialisation} to store",
                IllegalArgumentException(s"It has the format ${sent.format.name}, the stored one ${kept.get.format.name}"))
              kept.get.serialized -> SyncSuccess.removed(gone)
            case Some(sent) =>
              val base = kept.filter(_.format == sent.format)
              scala.util.Try(base.fold(sent)(_.merge(sent))).fold(error => {
                // Events are immutable: a stored record whose events conflict with the sent ones is kept as it is, and
                // none of the sent events counts as stored, since an ID it holds may name another event.
                syncLogger.logExceptionWarn(s"Kept the stored history of ${context.keyForSerialisation}: it conflicts with the events to store", error)
                kept.fold(previous.getOrElse(sent.serialized))(_.serialized) -> SyncSuccess.removed(gone)
              }, merged => merged.serialized ->
                SyncSuccess.immutable(sent.eventIds, base.fold(Set.empty)(_.eventIds), merged.eventIds).combine(SyncSuccess.removed(gone)))
          }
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
