package it.evadid.workbook.support

import it.evadid.workbook.model.InteractionInfo
import it.evadid.workbook.model.InteractionScope
import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.{SyncDestinationDefinition, SyncDestinationHandlerBasic}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.Try

/** The tests' one in-memory sync destination: a device or server holding `values`, as the browser stores do, atomically
  * per record. Its operations wait for `gate` while it is set. With `readAllForbidden`, reading every record fails, for
  * operations that must address their records by key.
  */
final class InMemorySyncDestination(initial: Map[String, String] = Map.empty,
    val underlyingDefinition: SyncDestinationDefinition = SyncDestinationDefinition.defaultBrowserHistory,
    readAllForbidden: Boolean = false) extends SyncDestinationHandlerBasic {
  private given ExecutionContext = ExecutionContext.global

  val values = State(initial)
  val gate = State(Option.empty[Promise[Unit]])
  val logger = BasicLogger()
  val syncLogger: SyncLogger = SyncLogger(logger)

  private def gated[A](operation: => A): Future[A] =
    gate.now().fold(Future.unit)(_.future).flatMap(_ => Future.fromTry(Try(synchronized(operation))))

  def readAll(implicit ec: ExecutionContext): Future[Map[String, String]] =
    if (readAllForbidden) Future.failed(IllegalStateException("must not read every saved record")) else gated(values.now())

  override def readElements(keys: Set[String])(using ec: ExecutionContext): Future[Map[String, String]] =
    gated(values.now().view.filterKeys(keys).toMap)

  def readElement(key: String)(implicit ec: ExecutionContext): Future[String] = gated(values.now()(key))

  def storeElement(key: String, value: String)(implicit ec: ExecutionContext): Future[SyncSuccess[String]] =
    updateElement(key, previous => value -> SyncSuccess.written(key, previous, value))

  def updateElement[R](key: String, update: Option[String] => (String, R))(using ec: ExecutionContext): Future[R] = gated {
    val (value, result) = update(values.now().get(key))
    values.update(_.updated(key, value))
    result
  }

  def clearValue(key: String)(implicit ec: ExecutionContext): Future[SyncSuccess[String]] = gated {
    val removed = values.now().keySet.intersect(Set(key))
    values.update(_ - key)
    SyncSuccess.removed(removed)
  }

  def clearAll()(implicit ec: ExecutionContext): Future[SyncSuccess[String]] = gated {
    val removed = values.now().keySet
    values.set(Map.empty)
    SyncSuccess.removed(removed)
  }

  /** Replaces the stored history of `interaction` in `context`, as another device or the server would have written it. */
  def seed[F <: InteractionFormat](context: UsageContext, interaction: WorkbookInteractionElement[F], history: InteractionHistory[F]): Unit =
    values.update(_.updated(SyncContext.serializer.serialize(context.toSyncContext(interaction.keyForSerialization)),
      InteractionHistoryJson.fromHistory(interaction.interactionFormat, history).serialized))

  /** A connection that sends every event of `context` to this destination. */
  def connection(context: UsageContext, execution: ExecutionContextInformation = ExecutionContextInformation.default): SyncConnection = {
    val information = SyncInformation(SyncDestinationDefinition.defaultBrowserHistory)
    SyncConnection(Seq(information.forContext(context, _ => forHistory())), execution, syncLogger)
  }

  /** A controller with `interactions` of `context` bound to this destination. */
  def controllerFor(context: UsageContext, interactions: WorkbookInteractionElement[? <: InteractionFormat]*): InteractionController = {
    val controller = InteractionController(State(InteractionInfo.empty(context)))
    controller.bind(InteractionScope(context, interactions, connection(context)))
    controller
  }
}
