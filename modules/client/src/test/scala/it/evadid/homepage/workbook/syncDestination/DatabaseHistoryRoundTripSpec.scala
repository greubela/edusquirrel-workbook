package it.evadid.homepage.workbook.syncDestination

import it.evadid.core.util.TestResults.orFail
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteHistoryCache}
import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.InteractionFormat.{ProgrammingExerciseFormat, TextInteractionFormat}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.{SyncDestinationBasedOnHistoryDatabase, defaultBlobDatabase, defaultDatabase}
import it.evadid.workbook.sync.destination.SyncDestinationHistoryHandler
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, EventId, InteractionEvent, InteractionEvents}
import java.time.{Instant, LocalDateTime, ZoneOffset}
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

/** Histories stored through the client's caches and database handler come back unchanged from a dummy
  * history database with the server's semantics, in both storage layouts and in a fresh session.
  */
class DatabaseHistoryRoundTripSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val logger = SyncLogger(BasicLogger())
  private val at = LocalDateTime.of(2026, 3, 1, 9, 0).toInstant(ZoneOffset.UTC)
  private val usage = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student"))
  private val text = TextInteractionFormat
  private val programming = ProgrammingExerciseFormat
  private val layouts = Seq(defaultDatabase, defaultBlobDatabase)

  private def handler(database: InMemoryHistoryDatabase, definition: SyncDestinationBasedOnHistoryDatabase): SyncDestinationHistoryHandler =
    DatabaseSyncViaBackendServerHandler(logger, definition, database.client, BackendDatabase)

  private def textHistory(values: (String, Int)*): InteractionHistory[text.type] =
    InteractionHistory(text, InteractionEvents(values.map((value, second) =>
      AnswerChangedEvent[text.type](value, at.plusSeconds(second), UpdateImportance.MAJOR): InteractionEvent[text.type]).toSet))

  /** A programming answer whose expression tree uses computed repeat counts and one-way counting loops. */
  private val program: ProgrammingState =
    ProgrammingState.fromRaw("from turtle import *\n\nn = 3\nfor _ in range(n):\n    forward(10)\nfor i in range(n, 0, -1):\n    right(i)\n", Python).toBeExpression

  private val programmingHistory: InteractionHistory[programming.type] =
    InteractionHistory(programming, InteractionEvents(Set(
      AnswerChangedEvent[programming.type](program, at, UpdateImportance.MAJOR): InteractionEvent[programming.type],
      AnswerChangedEvent[programming.type](ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python), at.plusSeconds(5), UpdateImportance.MINOR))))

  private def destination[F <: InteractionFormat](format: F, history: SyncDestinationHistoryHandler,
                                                     definition: SyncDestinationBasedOnHistoryDatabase, context: UsageContext = usage) =
    FormattedSyncDestination(SyncInformationWithContext(SyncInformation(definition), context, _ => history), format)

  private def cache[F <: InteractionFormat](target: FormattedSyncDestination[F], strategy: EventSyncStrategy = EventSyncStrategy.SYNC_EVERYTHING) =
    RemoteHistoryCache[SyncContext, F, FormattedSyncDestination[F]](target.format, logger, Seq(target -> strategy))

  /** Reads every event of `keys` into `session`, as on start-up, and returns the answers it then holds, in time order. */
  private def restore[F <: InteractionFormat](session: RemoteHistoryCache[SyncContext, F, FormattedSyncDestination[F]],
      keys: Set[SyncContext]): Future[Map[SyncContext, Seq[Any]]] =
    session.refresh(keys, Instant.MAX).map(_ => answers(session, keys))

  private def answers[F <: InteractionFormat](session: RemoteHistoryCache[SyncContext, F, FormattedSyncDestination[F]],
                                                 keys: Set[SyncContext]): Map[SyncContext, Seq[Any]] =
    keys.flatMap(key => session.histories.get(key).map(history => key -> history.answerEvents.toSeq.sortBy(_.timestamp).map(_.newState))).toMap

  /** Every event `history` holds for `keys`, read as a cache does: listed, then the content of those only reported. */
  private def everything(history: SyncDestinationHistoryHandler, keys: SyncContext*): Future[Map[SyncContext, InteractionHistoryJson]] = {
    def read(query: HistoryQuery[SyncContext]) = history.readHistoryInformation(HistoryRequest(Seq(query), Map.empty), EventSyncStrategy.SYNC_EVERYTHING)

    read(HistoryQuery.AllKnown(keys.toSet)).flatMap { listed =>
      read(HistoryQuery.Details(listed.metadataOnly.view.mapValues(_.map(_.eventId).toSet).toMap)).map(listed.combine)
    }.map(all => (all.historyOnlyLatest.keySet ++ all.full.keySet).map(key =>
      key -> (all.historyOnlyLatest.get(key).toSeq ++ all.full.get(key)).reduce(_.merge(_))).toMap)
  }

  layouts.foreach { definition =>
    val layout = definition.format.toString

    test(s"$layout: the database handler stores histories of several formats and reads them back unchanged") {
      val database = InMemoryHistoryDatabase()
      val history = handler(database, definition)
      val answerKey = usage.toSyncContext("answer")
      val programKey = usage.toSyncContext("program")
      val answers = textHistory("first" -> 1, "second" -> 2)
      history.storeHistories(Map(
        answerKey -> InteractionHistoryJson.fromHistory(text, answers),
        programKey -> InteractionHistoryJson.fromHistory(programming, programmingHistory)), Map.empty).flatMap { _ =>
        assertEquals(database.commands.now(), Vector("bulkStore"), "one request per batch")
        everything(history, answerKey, programKey).map { restored =>
          assertEquals(restored(answerKey).typedAs(text).orFail, answers)
          assertEquals(restored(programKey).typedAs(programming).orFail, programmingHistory)
          assertEquals(restored(programKey).typedAs(programming).orFail.latestAnswerEvents.collect { case answer: AnswerChangedEvent[programming.type] => answer.newState }, Set(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python): ProgrammingState))
        }
      }
    }

    // The cache and sync strategy above the handler do not depend on the layout.
    if definition == defaultDatabase then test(s"$layout: a fresh session's cache restores what another session's cache stored, then reads only new events") {
      val database = InMemoryHistoryDatabase()
      val key = usage.toSyncContext("answer")
      val reader = cache(destination(text, handler(database, definition), definition))
      val writerDestination = destination(text, handler(database, definition).toBuffered, definition)
      val writing = cache(writerDestination)
      for {
        _ <- writing.requestStore(writerDestination, Map(key -> textHistory("a" -> 1, "b" -> 2)), forceFlush = true)
        restored <- restore(reader, Set(key))
        _ = assertEquals(restored(key), Seq("a", "b"))
        _ <- writing.requestStore(writerDestination, Map(key -> textHistory("c" -> 3)), forceFlush = true)
        _ <- reader.refresh(Set(key), Instant.MIN)
      } yield {
        assertEquals(answers(reader, Set(key))(key), Seq("a", "b", "c"))
        assert(database.commands.now().count(_ == "bulkStore") == 2, database.commands.now().toString)
      }
    }

    test(s"$layout: a malformed saved record is discarded while the others are restored") {
      val database = InMemoryHistoryDatabase()
      val good = usage.toSyncContext("good")
      val broken = usage.toSyncContext("broken")
      val target = destination(text, handler(database, definition), definition)
      val session = cache(target)
      session.requestStore(target, Map(good -> textHistory("kept" -> 1), broken -> textHistory("lost" -> 1))).flatMap { _ =>
        database.corrupt(definition.format, broken, database.rows.now()(definition.format -> good))
        restore(cache(target), Set(good, broken)).map { restored =>
          assertEquals(restored.get(good), Some(Seq("kept")))
          assertEquals(restored.getOrElse(broken, Nil), Nil)
        }
      }
    }

    if definition == defaultDatabase then test(s"$layout: a write that fails while offline stays pending and is completed later") {
      val database = InMemoryHistoryDatabase()
      val key = usage.toSyncContext("answer")
      val target = destination(text, handler(database, definition), definition)
      val session = cache(target)
      database.offline.set(true)
      session.requestStore(target, Map(key -> textHistory("offline" -> 1))).failed.flatMap { _ =>
        assertEquals(session.reports(key).pendingWrites(target).events.values.size, 1)
        database.offline.set(false)
        session.storeAll().flatMap { _ =>
          assertEquals(session.reports(key).syncedDestinations, Set(target), "the committed acknowledgment confirms the write")
          restore(session, Set(key))
        }.map { restored =>
          assertEquals(restored(key), Seq("offline"))
          assertEquals(session.reports(key).syncedDestinations, Set(target))
        }
      }
    }
  }

  test("storing another format for a context that holds events replaces them: the workbook element's format decides") {
    val database = InMemoryHistoryDatabase()
    val history = handler(database, defaultDatabase)
    val key = usage.toSyncContext("answer")
    val sent = InteractionHistoryJson.fromHistory(programming, programmingHistory)
    history.storeHistory(key, InteractionHistoryJson.fromHistory(text, textHistory("a" -> 1))).flatMap { _ =>
      history.storeHistory(key, sent).map { stored =>
        assertEquals(stored.elementsStored, sent.eventIds)
        assertEquals(database.rows.now()(DatabaseHistoryFormat.RelationalFormat -> key).typedAs(programming).orFail, programmingHistory)
      }
    }
  }
}
