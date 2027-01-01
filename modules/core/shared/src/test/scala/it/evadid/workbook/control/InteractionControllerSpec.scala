package it.evadid.workbook.control

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.model.{InteractionInfo, InteractionScope}

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.{BasicLogger, Logger}
import it.evadid.core.util.logging.derived.{PrintToStdLogger, SyncLogger}
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.{BinaryPixelInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.pixel.BinaryPixelInteraction
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.UpdateImportance.*
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.events.{AnswerChangedEvent, AnswerRestoredEvent, EventId, InteractionEvent, InteractionEvents}
import it.evadid.workbook.history.{AnswerNavigation, InteractionHistory}
import it.evadid.workbook.interactions.pixel.BinaryPixelImage
import it.evadid.workbook.support.InMemorySyncDestination
import munit.FunSuite

import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}
import scala.concurrent.{ExecutionContext, Promise}

/** The answers of one sync context: edits, restored records, sessions and connections. */
class InteractionControllerSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val logger = Logger.withNameAndPrefixes(Some("InteractionControllerSpec"), PrintToStdLogger.printNothing)
  private val syncLogger = SyncLogger(BasicLogger())
  private val context = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student"))
  private val at = LocalDateTime.of(2026, 6, 1, 8, 0).toInstant(ZoneOffset.UTC)
  private type Text = TextInteractionFormat.type

  private def text(values: (String, Int)*): InteractionHistory[Text] =
    InteractionHistory(TextInteractionFormat, InteractionEvents(values.map((value, second) =>
      AnswerChangedEvent[Text](value, at.plusSeconds(second), MINOR): InteractionEvent[Text]).toSet))

  private def controllerFor(interactions: WorkbookInteractionElement[? <: InteractionFormat]*): InteractionController = {
    val controller = InteractionController(State(InteractionInfo.empty(context)))
    controller.bind(InteractionScope(context, interactions, SyncConnection.offline))
    controller
  }

  test("a bound interaction derives its default answer without recording it, the same event every time, under a stable storage key") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    assertEquals(answers.currentValue(essay), "")
    assertEquals(answers.currentHistory(essay).answerEvents.map(_.updateImportance), Set(DEFAULT))
    assertEquals(answers.info.entryOption(essay).map(_.history.events.values), Some(Set.empty), "nothing is recorded, so nothing is stored")
    assertEquals(controllerFor(essay).currentHistory(essay), answers.currentHistory(essay))
    assertEquals(answers.info.entryOption(essay).map(_.syncContext), Some(context.toSyncContext("essay_history")))
    answers.recordShownAnswer(essay, MAJOR, at)
    assert(answers.currentHistory(essay).latestGiven.nonEmpty, "the shown default is recorded as the learner's while they gave none")
    answers.setStateFromUserInteraction(essay, "typed", MAJOR, at.plusSeconds(1))
    answers.recordShownAnswer(essay, MAJOR, at.plusSeconds(2))
    assertEquals(answers.currentValue(essay), "typed", "once answered, showing records nothing")
  }

  test("user edits append states; repeating the same value and importance is ignored, a higher importance upgrades it") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    answers.setStateFromUserInteraction(essay, "draft", MINOR, at)
    answers.setStateFromUserInteraction(essay, "draft", MINOR, at.plusSeconds(1))
    assertEquals(answers.currentHistory(essay).answerEvents.map(_.newState), Set("draft"), "the default is superseded by the first edit")
    answers.setStateFromUserInteraction(essay, "draft", MAJOR, at.plusSeconds(2))
    assertEquals(answers.currentHistory(essay).answerEvents.map(event => (event.newState, event.updateImportance, event.timestamp)),
      Set(("draft", MAJOR, at.plusSeconds(2))), "the MINOR entry of the same answer is replaced")
  }

  test("of equally important answers recorded at the same time, the one with the greater event ID is the latest, in any order") {
    // A coarse clock (Scala.js's counts milliseconds) gives quick successive changes the same time.
    val first = AnswerChangedEvent[Text]("first", at, MINOR, EventId("00000000-0000-4000-8000-000000000001"))
    val second = AnswerChangedEvent[Text]("second", at, MINOR, EventId("00000000-0000-4000-8000-000000000002"))
    for events <- List(List(first, second), List(second, first)) do
      assertEquals(events.foldLeft(InteractionHistory.empty(TextInteractionFormat))(_.addEvent(_)).latestAnswer.map(_.value), Some("second"))
  }

  test("resetting one answer restores its default as a MINOR reset and keeps the earlier answers") {
    val essay = TextInteraction(ElementId("essay"))
    val other = TextInteraction(ElementId("other"))
    val answers = controllerFor(essay, other)
    answers.setStateFromUserInteraction(essay, "draft", MAJOR, at)
    answers.setStateFromUserInteraction(other, "kept", MAJOR, at)
    answers.navigate(essay, _.reset, at.plusSeconds(5))
    assertEquals((answers.currentValue(essay), answers.currentState(essay).updateImportance, answers.currentState(essay).timestamp),
      ("", MINOR, at.plusSeconds(5)))
    assert(answers.currentHistory(essay).answerEvents.exists {
      case AnswerRestoredEvent("", None, _, MINOR, _) => true
      case _ => false
    }, "a reset is a restoration of the default")
    assert(answers.currentHistory(essay).answerEvents.exists(event => event.newState == "draft" && event.updateImportance == MAJOR))
    assertEquals(answers.currentValue(other), "kept", "other answers stay")
    answers.navigate(essay, _.reset, at.plusSeconds(6))
    assertEquals(answers.currentState(essay).timestamp, at.plusSeconds(5), "an answer already reset is not recorded again")
  }

  test("back, forward and latest step through the written answers; restorations and resets are no steps") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    Seq("a", "b", "c").zipWithIndex.foreach((value, second) => answers.setStateFromUserInteraction(essay, value, MINOR, at.plusSeconds(second)))

    def go(choose: AnswerNavigation[String] => Option[AnswerNavigation.Target], second: Int): String = {
      answers.navigate(essay, choose, at.plusSeconds(second))
      answers.currentValue(essay)
    }

    assertEquals(answers.navigation(essay).forward, None, "the latest answer has nothing after it")
    assertEquals(Seq(go(_.back, 10), go(_.back, 11), go(_.back, 12)), Seq("b", "a", ""), "back reaches the default after the first answer")
    assertEquals(answers.navigation(essay).back, None)
    assertEquals(Seq(go(_.forward, 13), go(_.latest, 14), go(_.reset, 15), go(_.latest, 16)), Seq("a", "c", "", "c"))
    assertEquals(answers.navigation(essay).latest, None, "latest names the last written answer, not a restoration")
    assertEquals(answers.navigation(essay).steps.map(_.value), Vector(Some("a"), Some("b"), Some("c")))
    val restored = answers.currentHistory(essay).answerEvents.collect { case event: AnswerRestoredEvent[?] => event }
    assertEquals(restored.size, 7)
    assert(restored.forall(_.updateImportance == MINOR))
    assertEquals(go(_.back, 17), "b")
    answers.setStateFromUserInteraction(essay, "d", MINOR, at.plusSeconds(18))
    assertEquals(answers.navigation(essay).steps.map(_.value), Vector(Some("a"), Some("b"), Some("c"), Some("d")), "writing after a return adds the newest step")
  }

  test("leaving an uncommitted draft records it first, so that latest returns to it") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    answers.setStateFromUserInteraction(essay, "a", MINOR, at)
    answers.setStateFromUserInteraction(essay, "typed", TEMPORARY, at.plusSeconds(1))
    assertEquals(answers.navigation(essay).draft, Some("typed"))
    answers.navigate(essay, _.back, at.plusSeconds(2))
    assertEquals(answers.currentValue(essay), "a")
    assertEquals(answers.navigation(essay).steps.map(_.value), Vector(Some("a"), Some("typed")))
    answers.navigate(essay, _.latest, at.plusSeconds(3))
    assertEquals(answers.currentValue(essay), "typed")
  }

  test("a restoration names the answer it returns to and reads back after its event was cleaned or not loaded") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    answers.setStateFromUserInteraction(essay, "a", MINOR, at)
    answers.setStateFromUserInteraction(essay, "b", MINOR, at.plusSeconds(1))
    answers.navigate(essay, _.back, at.plusSeconds(2))
    val history = answers.currentHistory(essay)
    val written = history.answerEvents.collectFirst { case event: AnswerChangedEvent[?] if event.newState == "a" => event.eventId }
    assertEquals(history.answerEvents.collectFirst { case event: AnswerRestoredEvent[?] => event.restoredFrom }, Some(written))
    val partial = history.copy(events = InteractionEvents(history.events.values.filterNot(event => written.contains(event.eventId))))
    val navigation = AnswerNavigation.of(partial, Nil, "")
    val second = history.answerEvents.collectFirst { case event: AnswerChangedEvent[?] if event.newState == "b" => event.eventId }
    assertEquals((navigation.current, navigation.forward.flatMap(_.restoredFrom)), ("a", second), "found by its answer instead")
  }

  test("user changes select their importance and unchanged answers are ignored") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    val seen = State(Vector.empty[(String, String)])
    answers.applyUserChange(essay, "a", change => {
      seen.update(_ :+ (change.lastState.value -> change.newState.value));
      MAJOR
    })
    answers.applyUserChange(essay, "a", _ => MINOR)
    assertEquals(seen.now(), Vector("" -> "a"))
    assertEquals(answers.currentState(essay).updateImportance, MAJOR, "an unchanged answer is not recorded again")
  }

  test("answer states record edits with their importance and observe later changes") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    // This is an observation test; the starting answer must precede the edit even on millisecond clocks.
    answers.setStateFromUserInteraction(essay, "a", MAJOR, Instant.now().minusSeconds(60))
    val bound = answers.answerState(essay, MINOR)
    val observed = State(Vector.empty[String])
    bound.observable.addObserver(value => observed.update(_ :+ value))
    bound.set("typed")
    assertEquals(answers.currentValue(essay), "typed")
    assertEquals(answers.currentState(essay).updateImportance, MINOR)
    answers.setStateFromUserInteraction(essay, "restored", MAJOR, Instant.now().plusSeconds(5))
    assertEquals(bound.now(), "restored")
    assertEquals(observed.now(), Vector("a", "typed", "restored"))
  }

  test("restoring a stored record merges it; the newest answer becomes current") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    answers.setStateFromUserInteraction(essay, "local", MINOR, at.plusSeconds(1))
    answers.restoreHistory(logger, essay, InteractionHistoryJson.fromHistory(TextInteractionFormat, text("remote" -> 2, "older" -> 0)))
    assertEquals(answers.currentValue(essay), "remote")
    assertEquals(answers.currentHistory(essay).answerEvents.map(_.newState), Set("older", "local", "remote"))
    val before = answers.currentHistory(essay)
    answers.restoreHistories(logger, Map(context.toSyncContext(essay.keyForSerialization) ->
      InteractionHistoryJson.fromHistory(TextInteractionFormat, before),
      context.copy(scenarioId = Some(WorkbookId("other"))).toSyncContext(essay.keyForSerialization) ->
        InteractionHistoryJson.fromHistory(TextInteractionFormat, text("other workbook" -> 9))))
    assertEquals(answers.currentHistory(essay), before, "known events and records of other contexts change nothing")
  }

  test("an unreadable, foreign or rejected stored record is discarded without touching the current history") {
    val essay = TextInteraction(ElementId("essay"))
    val pixels = BinaryPixelInteraction(ElementId("pixels"), LanguageMapContentId("spec/pixels"), BinaryPixelImage.blank(2, 2))
    val answers = controllerFor(essay, pixels)
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    val before = answers.info
    answers.restoreHistory(logger, essay, InteractionHistoryJson(TextInteractionFormat, "{\"not\": \"a history\"}"))
    answers.restoreHistory(logger, essay, InteractionHistoryJson.fromHistory(BinaryPixelInteractionFormat,
      InteractionHistory.empty(BinaryPixelInteractionFormat)))
    val resized = InteractionHistory[BinaryPixelInteractionFormat.type](BinaryPixelInteractionFormat, InteractionEvents(Set(
      AnswerChangedEvent[BinaryPixelInteractionFormat.type](BinaryPixelImage.blank(3, 3), at, MAJOR))))
    answers.restoreHistory(logger, pixels, InteractionHistoryJson.fromHistory(BinaryPixelInteractionFormat, resized))
    intercept[IllegalArgumentException](answers.setStateFromUserInteraction(pixels, BinaryPixelImage.blank(3, 3), MAJOR, at))
    assertEquals(answers.info, before)
  }

  test("a new session starts from default answers; the retired state keeps its own") {
    val essay = TextInteraction(ElementId("essay"))
    val answers = controllerFor(essay)
    answers.setStateFromUserInteraction(essay, "draft", MAJOR, at)
    answers.resetAllToDefaults(at.plusSeconds(1))
    assertEquals(answers.currentValue(essay), "")
    answers.setStateFromUserInteraction(essay, "mine", MAJOR, at.plusSeconds(2))
    val retired = answers.bind(InteractionScope(context.copy(userId = UserId("next")), Seq(essay), SyncConnection.offline))
    assertEquals(answers.currentValue(essay), "")
    assertNotEquals(answers.info.session, retired.session)
    assertEquals(retired.historyOf(essay).latestAnswer.map(_.value), Some("mine"))
  }

  test("starting over records each changed answer's reset as MINOR and nothing for an answer at its default") {
    val essay = TextInteraction(ElementId("essay"))
    val note = TextInteraction(ElementId("note"))
    val answers = controllerFor(essay, note)
    answers.setStateFromUserInteraction(essay, "draft", MAJOR, at)
    answers.resetAllToDefaults(at.plusSeconds(1))
    assertEquals(answers.currentValue(essay), "")
    assertEquals(answers.currentHistory(essay).events.values.collect { case reset: AnswerRestoredEvent[?] => (reset.restoredFrom, reset.updateImportance) },
      Set((Option.empty[EventId], MINOR)))
    assert(!answers.currentHistory(note).events.values.exists(_.isInstanceOf[AnswerRestoredEvent[?]]), "the untouched answer records nothing")
    val before = answers.currentHistory(essay)
    answers.resetAllToDefaults(at.plusSeconds(2))
    assertEquals(answers.currentHistory(essay), before, "starting over again at the default records nothing")
  }

  test("interactions outside the state read their default answer and ignore writes, also under a shared key") {
    val bound = TextInteraction(ElementId("essay"))
    val sameKey = TextInteraction(ElementId("essay"))
    val answers = controllerFor(bound)
    answers.setStateFromUserInteraction(sameKey, "elsewhere", MAJOR)
    assertEquals((answers.currentValue(bound), answers.currentValue(sameKey)), ("", ""))
    assert(!answers.info.contains(sameKey))
  }

  // SYNCHRONIZATION

  private def connection(store: InMemorySyncDestination): SyncConnection = store.connection(context)

  private def connected(store: InMemorySyncDestination, interactions: WorkbookInteractionElement[? <: InteractionFormat]*) =
    store.controllerFor(context, interactions *)

  private def seed(store: InMemorySyncDestination, interaction: TextInteraction, answer: String): Unit = store.seed(context, interaction,
    InteractionHistory.empty(TextInteractionFormat).addEvent(AnswerChangedEvent(answer, Instant.now().plus(Duration.ofDays(1)), MAJOR)))

  private def confirmed(answers: InteractionController, interaction: TextInteraction): Int =
    answers.report(interaction).destinationsWithSufficientWrites.size

  test("an observed change schedules one store; repeated requests join it and a new session's binding requests none") {
    val essay = TextInteraction(ElementId("essay"))
    val note = TextInteraction(ElementId("note"))
    val scheduled = State(Vector.empty[() => Unit])
    val answers = new InteractionController(State(InteractionInfo.empty(context)), run => scheduled.update(_ :+ run))
    answers.bind(InteractionScope(context, Seq(essay, note), SyncConnection.offline))
    answers.setStateFromUserInteraction(essay, "answer", MAJOR)
    answers.setStateFromUserInteraction(essay, "second answer", MAJOR)
    answers.bind(InteractionScope(context.copy(userId = UserId("next")), Seq(essay, note), SyncConnection.offline))
    assertEquals(scheduled.now().size, 1)
  }

  test("a stored and read answer is confirmed; a new connection keeps the answers but not the confirmation") {
    val essay = TextInteraction(ElementId("essay"))
    val store = InMemorySyncDestination()
    val answers = connected(store, essay)
    answers.setStateFromUserInteraction(essay, "answer", MAJOR)
    answers.sync.store(essay, forceFlush = true).flatMap(_ => answers.sync.fetch(essay, forceFlush = true)).map { _ =>
      assertEquals(confirmed(answers, essay), 1)
      val session = answers.info.session
      answers.connect(connection(InMemorySyncDestination()))
      assertEquals(confirmed(answers, essay), 0)
      assertEquals(answers.currentValue(essay), "answer")
      assertEquals(answers.info.session, session)
    }
  }

  test("results of a replaced connection neither confirm nor change the answers") {
    val essay = TextInteraction(ElementId("essay"))
    val retired = InMemorySyncDestination()
    val answers = connected(retired, essay)
    answers.setStateFromUserInteraction(essay, "answer", MAJOR)
    val held = Promise[Unit]()
    retired.gate.set(Some(held))
    seed(retired, essay, "retired remote answer")
    val write = answers.sync.store(essay, forceFlush = true)
    val read = answers.sync.fetch(essay, forceFlush = true)
    answers.connect(connection(InMemorySyncDestination()))
    held.success(())
    write.flatMap(_ => read).map { _ =>
      assertEquals(confirmed(answers, essay), 0)
      assertEquals(answers.currentValue(essay), "answer")
    }
  }

  test("results of a replaced session reach only that session") {
    val essay = TextInteraction(ElementId("essay"))
    val store = InMemorySyncDestination()
    val answers = connected(store, essay)
    val held = Promise[Unit]()
    store.gate.set(Some(held))
    seed(store, essay, "first user's answer")
    val read = answers.sync.fetch(essay, forceFlush = true)
    answers.bind(InteractionScope(context.copy(userId = UserId("next")), Seq(essay), SyncConnection.offline))
    held.success(())
    read.map(_ => assertEquals(answers.currentValue(essay), ""))
  }

  test("a read answer that the exercise rejects is discarded") {
    val pixels = BinaryPixelInteraction(ElementId("pixels"), LanguageMapContentId("spec/pixels"), BinaryPixelImage.blank(2, 2))
    val store = InMemorySyncDestination()
    val answers = connected(store, pixels)
    val resized = InteractionHistory[BinaryPixelInteractionFormat.type](BinaryPixelInteractionFormat, InteractionEvents(Set(
      AnswerChangedEvent[BinaryPixelInteractionFormat.type](BinaryPixelImage.blank(3, 3), Instant.now(), MAJOR))))
    store.values.set(Map(SyncContext.serializer.serialize(context.toSyncContext(pixels.keyForSerialization)) ->
      InteractionHistoryJson.fromHistory(BinaryPixelInteractionFormat, resized).serialized))
    answers.sync.fetch(pixels, forceFlush = true).map(_ => assertEquals(answers.currentValue(pixels), BinaryPixelImage.blank(2, 2)))
  }
}
