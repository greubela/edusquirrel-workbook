package it.evadid.homepage.workbook.syncDestination

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.sync.remote.RemoteHistoryCache
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.InteractionFormat.{ProgrammingExerciseFormat, TextInteractionFormat}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.LocalStorageSyncDefinition
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, InteractionEvent, InteractionEvents}
import org.scalajs.dom
import java.time.{Instant, LocalDateTime, ZoneOffset}
import scala.concurrent.{ExecutionContext, Future}

/** Histories cached in the browser's local storage come back unchanged in a fresh session. */
class BrowserHistoryStorageRoundTripSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val logger = SyncLogger(BasicLogger())
  private val at = LocalDateTime.of(2026, 3, 1, 9, 0).toInstant(ZoneOffset.UTC)
  private val usage = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student"))
  private val definition = LocalStorageSyncDefinition(50000)

  override def beforeEach(context: BeforeEach): Unit = dom.window.localStorage.clear()

  private def history[F <: InteractionFormat](format: F)(values: (InteractionFormat.State[F], Int)*): InteractionHistory[F] =
    InteractionHistory(format, InteractionEvents(values.map((value, second) =>
      AnswerChangedEvent[F](value, at.plusSeconds(second), UpdateImportance.MAJOR): InteractionEvent[F]).toSet))

  private def destination[F <: InteractionFormat](format: F, context: UsageContext = usage) = {
    // Built inside a test, after the DOM suite has installed `window`.
    val handler = LocalStorageSyncHandler(definition).withSyncLogger(logger).forHistory()
    FormattedSyncDestination(SyncInformationWithContext(SyncInformation(definition), context, _ => handler), format)
  }

  private def cache[F <: InteractionFormat](target: FormattedSyncDestination[F]) =
    RemoteHistoryCache[SyncContext, F, FormattedSyncDestination[F]](target.format, logger, Seq(target -> EventSyncStrategy.SYNC_EVERYTHING))

  /** The answers a fresh session holds for `keys` after reading them, as on start-up, in time order. */
  private def restore[F <: InteractionFormat](target: FormattedSyncDestination[F], keys: Set[SyncContext]): Future[Map[SyncContext, Seq[Any]]] = {
    val session = cache(target)
    session.refresh(keys, Instant.MAX).map(_ => keys.flatMap(key => session.histories.get(key).map(history =>
      key -> history.answerEvents.toSeq.sortBy(_.timestamp).map(_.newState))).toMap)
  }

  test("local storage restores text and programming histories in a fresh session, then adds new events") {
    val text = TextInteractionFormat
    val programming = ProgrammingExerciseFormat
    val answerKey = usage.toSyncContext("answer")
    val programKey = usage.toSyncContext("program")
    val program: ProgrammingState = ProgrammingState.fromRaw("from turtle import *\n\nn = 2\nfor _ in range(n):\n    forward(5)\n", Python).toBeExpression
    val texts = destination(text)
    val programs = destination(programming)
    for {
      _ <- cache(texts).requestStore(texts, Map(answerKey -> history[text.type](text)("a" -> 1, "b" -> 2)))
      _ <- cache(programs).requestStore(programs, Map(programKey -> history[programming.type](programming)(program -> 1)))
      restoredTexts <- restore(destination(text), Set(answerKey))
      restoredPrograms <- restore(destination(programming), Set(programKey))
      _ <- cache(texts).requestStore(texts, Map(answerKey -> history[text.type](text)("c" -> 3)))
      again <- restore(destination(text), Set(answerKey))
    } yield {
      assertEquals(restoredTexts(answerKey), Seq("a", "b"))
      assertEquals(restoredPrograms(programKey), Seq(program))
      assertEquals(again(answerKey), Seq("a", "b", "c"), "stored deltas merge instead of overwriting")
    }
  }

  test("local storage keeps users apart; reads discard an unreadable entry without losing the others") {
    val text = TextInteractionFormat
    val mine = destination(text)
    val theirs = destination(text, usage.copy(userId = UserId("other")))
    val good = usage.toSyncContext("good")
    val broken = usage.toSyncContext("broken")
    for {
      _ <- cache(mine).requestStore(mine, Map(good -> history[text.type](text)("mine" -> 1), broken -> history[text.type](text)("lost" -> 1)))
      _ <- cache(theirs).requestStore(theirs, Map(usage.copy(userId = UserId("other")).toSyncContext("good") -> history[text.type](text)("theirs" -> 1)))
      _ = dom.window.localStorage.setItem(SyncContext.serializer.serialize(broken), "{\"not\": \"a history\"}")
      // The saved login shares the browser storage; it is not a history and is skipped.
      _ = dom.window.localStorage.setItem("edusquirrel-alluserinfo", "{\"user\": {}, \"config\": {}}")
      restored <- restore(destination(text), Set(good, broken))
    } yield {
      assertEquals(restored(good), Seq("mine"), "another user's entry for the same key is not mixed in")
      assertEquals(restored.getOrElse(broken, Nil), Nil)
    }
  }
}
