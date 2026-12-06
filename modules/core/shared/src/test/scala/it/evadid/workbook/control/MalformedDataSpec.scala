package it.evadid.workbook.control

import it.evadid.core.datastructures.chat.MessengerModel
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.State
import it.evadid.util.logging.{BasicLogger, Logger}
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, GraderReference, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.{BinaryPixelInteractionFormat, ChoiceInteractionFormat, TextInputWithLlmGradingAndScaffoldingFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.history.{AnswerNavigation, InteractionHistory, InteractionState}
import it.evadid.workbook.history.events.{AnswerChangedEvent, AnswerRestoredEvent, EventId, GradingCompletedEvent, GradingStartedEvent, InteractionEvent, InteractionEvents}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.ChoiceState
import it.evadid.workbook.interactions.pixel.{BinaryPixelImage, BinaryPixelInteraction}
import it.evadid.workbook.model.{InteractionEntry, InteractionInfo, InteractionScope}
import it.evadid.workbook.support.GatedHistoryStore
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.UpdateImportance.*
import it.evadid.workbook.sync.destination.{SyncDestinationDefinition, SyncDestinationHistoryHandler}
import it.evadid.workbook.sync.model.{FetchResponse, InteractionHistoryJson}
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** Malformed data reaching the answers from outside (stored records, destination responses, feedback results) is
  * ignored: nothing is thrown, the affected piece is left out, everything else stays as it was, and a warning is
  * logged through `logExceptionWarn` of the logger in charge.
  */
class MalformedDataSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private type Text = TextInteractionFormat.type
  private val context = UsageContext("program", "workbook", "student")
  private val at = java.time.LocalDateTime.of(2026, 6, 1, 8, 0).toInstant(java.time.ZoneOffset.UTC)
  /** Later than any local answer, so that a read answer becomes current. */
  private def later = Instant.now().plus(java.time.Duration.ofDays(1))

  private def recovered(logger: Logger, by: String): Unit = {
    val out = logger.getOut()
    assert(out.contains(s"Recovered from exception by: $by"), s"expected a warning '$by' in:\n$out")
  }

  private def textHistory(answer: String, time: Instant, id: EventId = EventId.random()): InteractionHistory[Text] =
    InteractionHistory(TextInteractionFormat, InteractionEvents(Set[InteractionEvent[Text]](AnswerChangedEvent[Text](answer, time, MAJOR, id))))

  /** A text history whose one answer event has `fields` instead of the ones written for it. */
  private def withEvent(fields: Seq[(String, ujson.Value)] => Seq[(String, ujson.Value)]): ujson.Value = {
    val written = ujson.read(InteractionHistoryJson.fromHistory(TextInteractionFormat, textHistory("remote", later)).historyJson.render())
    val event = written("events")("values")(0).obj.toSeq
    assert(event.exists(_._1 == "$type"), s"events are tagged: $event")
    ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr(ujson.Obj.from(fields(event)))))
  }
  private def replaced(name: String, value: ujson.Value)(fields: Seq[(String, ujson.Value)]) = fields.map((key, old) => key -> (if key == name then value else old))
  private def without(name: String)(fields: Seq[(String, ujson.Value)]) = fields.filterNot(_._1 == name)

  /** Histories of a text answer that no current reader accepts. */
  private val malformedTextHistories: Seq[(String, ujson.Value)] = Seq(
    "no history" -> ujson.Obj("not" -> "a history"),
    "an unknown event type" -> withEvent(replaced("$type", "NoSuchEvent")),
    "a missing event ID" -> withEvent(without("eventId")),
    "an invalid event ID" -> withEvent(replaced("eventId", "not-an-id")),
    "a missing timestamp" -> withEvent(without("timestamp")),
    "an invalid timestamp" -> withEvent(replaced("timestamp", "yesterday")),
    "a missing answer" -> withEvent(without("newState")),
    "a null answer" -> withEvent(replaced("newState", ujson.Null)),
    "an answer of another type" -> withEvent(replaced("newState", ujson.Obj("value" -> 3))),
    "an unknown importance" -> withEvent(replaced("updateImportance", "URGENT")),
    "a null event ID" -> withEvent(replaced("eventId", ujson.Null)),
    "a null timestamp" -> withEvent(replaced("timestamp", ujson.Null)),
    "a null importance" -> withEvent(replaced("updateImportance", ujson.Null)))

  /** A pixel exercise whose image is 2x2. */
  private def pixels = BinaryPixelInteraction("pixels", LanguageMapContentId("spec/pixels"), BinaryPixelImage.blank(2, 2))
  private def offline(logger: SyncLogger, interactions: WorkbookInteractionElement[? <: InteractionFormat]*): InteractionController = {
    val controller = InteractionController(State(InteractionInfo.empty(context)))
    controller.bind(InteractionScope(context, interactions, SyncConnection.offline.copy(logger = logger)))
    controller
  }

  // STORED RECORDS

  for (malformation, json) <- malformedTextHistories do
    test(s"a stored record with $malformation is discarded and reported; the answers stay unchanged") {
      val essay = TextInteraction("essay")
      val note = TextInteraction("note")
      val logger = BasicLogger()
      val answers = offline(SyncLogger(BasicLogger()), essay, note)
      answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
      val before = answers.info
      answers.restoreHistory(logger, essay, InteractionHistoryJson(TextInteractionFormat, json))
      assertEquals(answers.info, before)
      recovered(logger, "Discarded the stored history of essay_history")
    }

  test("a stored record of another format, a rejected answer or an event ID naming another local event is discarded") {
    val essay = TextInteraction("essay")
    val image = pixels
    val logger = BasicLogger()
    val answers = offline(SyncLogger(BasicLogger()), essay, image)
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    val local = answers.currentHistory(essay).answerEvents.find(_.newState == "kept").get
    val before = answers.info
    answers.restoreHistory(logger, essay, InteractionHistoryJson.fromHistory(BinaryPixelInteractionFormat, InteractionHistory.empty(BinaryPixelInteractionFormat)))
    answers.restoreHistory(logger, essay, InteractionHistoryJson.fromHistory(TextInteractionFormat, textHistory("changed", at, local.eventId)))
    answers.restoreHistory(logger, image, InteractionHistoryJson.fromHistory(BinaryPixelInteractionFormat, InteractionHistory(BinaryPixelInteractionFormat,
      InteractionEvents(Set[InteractionEvent[BinaryPixelInteractionFormat.type]](AnswerChangedEvent[BinaryPixelInteractionFormat.type](
        BinaryPixelImage.blank(3, 3), later, MAJOR))))))
    assertEquals(answers.info, before)
    assertEquals(logger.getOut().split("Recovered from exception by: Discarded the stored history of").length - 1, 3)
  }

  test("restoring several records discards only the malformed one; unknown keys and other workbooks change nothing") {
    val essay = TextInteraction("essay")
    val note = TextInteraction("note")
    val logger = BasicLogger()
    val answers = offline(SyncLogger(BasicLogger()), essay, note)
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    answers.restoreHistories(logger, Map(
      context.toSyncContext(essay.keyForSerialization) -> InteractionHistoryJson(TextInteractionFormat, malformedTextHistories(1)._2),
      context.toSyncContext(note.keyForSerialization) -> InteractionHistoryJson.fromHistory(TextInteractionFormat, textHistory("restored", later)),
      context.toSyncContext("unknown_history") -> InteractionHistoryJson(TextInteractionFormat, malformedTextHistories(0)._2),
      context.copy(scenarioId = "other").toSyncContext(note.keyForSerialization) -> InteractionHistoryJson(TextInteractionFormat, malformedTextHistories(0)._2)))
    assertEquals((answers.currentValue(essay), answers.currentValue(note)), ("kept", "restored"))
    recovered(logger, "Discarded the stored history of essay_history")
    assert(!logger.getOut().contains("unknown_history"), "records of unknown keys are not read")
    assertEquals(logger.getOut().split("Recovered from exception by:").length - 1, 1)
  }

  test("a record without any value is discarded and reported") {
    val essay = TextInteraction("essay")
    val logger = BasicLogger()
    val answers = offline(SyncLogger(BasicLogger()), essay)
    val before = answers.info
    answers.restoreHistory(logger, essay, null)
    answers.restoreHistories(logger, Map(context.toSyncContext(essay.keyForSerialization) -> null))
    assertEquals(answers.info, before)
    recovered(logger, "Discarded the stored history of essay_history")
  }

  private type Choice = ChoiceInteractionFormat.type
  /** An exercise whose answer is a case class that accepts any field when it is constructed. */
  private def choice = new WorkbookInteractionElement[Choice] {
    override val elementId = "choice"
    override val defaultValue = ChoiceState(Nil)
    override lazy val childrenOfThisElement = List.empty[WorkbookElement]
    override val associatedFactory = TextInteraction.factory
  }

  /** Events that miss a field, or a field of their answer or record, as a decoder or a script can leave them. */
  private def incompleteEvents: Seq[InteractionEvent[Text]] = {
    val complete = AnswerChangedEvent[Text]("answer", at, MAJOR)
    val record = GradingRecord[Unit](GraderReference("grader"), InteractionFormat.referenceOf(TextInteractionFormat, "answer"),
      GradingStatus.Correct, None, None, at)
    Seq(null, complete.copy[Text](newState = null), complete.copy[Text](timestamp = null), complete.copy[Text](updateImportance = null),
      complete.copy[Text](eventId = null), complete.copy[Text](gdpDeployedReference = Some(null)),
      AnswerRestoredEvent[Text]("answer", None, null, MINOR), GradingStartedEvent[Text](null, at, GraderReference("grader")),
      GradingCompletedEvent[Text](record.copy(gradingTime = null)), GradingCompletedEvent[Text](record.copy(state = null)))
  }

  test("a history holds only complete events: an event missing a field, or one of its answer or record, never enters it") {
    val kept = AnswerChangedEvent[Text]("kept", at, MAJOR)
    val history = InteractionHistory(TextInteractionFormat, InteractionEvents(Set[InteractionEvent[Text]](kept)))
    assertEquals(InteractionEvents.missingField(kept), None)
    for event <- incompleteEvents do {
      assert(InteractionEvents.missingField(event).nonEmpty, String.valueOf(event))
      intercept[IllegalArgumentException](history.addEvent(event))
      intercept[IllegalArgumentException](InteractionEvents(Set(event)))
    }
    assertEquals(InteractionEvents.missingField(AnswerChangedEvent[Choice](ChoiceState(null), at, MAJOR)), Some("newState.selectionEvents"))
    assertEquals(InteractionEvents.missingField(AnswerChangedEvent[Choice](ChoiceState(Nil), at, MAJOR)), None)
    assertEquals(history.cleanedHistory().answerEvents, Set[it.evadid.workbook.history.events.AnswerEvent[Text]](kept))
  }

  test("a change that would add an incomplete event is ignored with one warning each; the answers stay and can be read") {
    val essay = TextInteraction("essay")
    val note = TextInteraction("note")
    val logger = SyncLogger(BasicLogger())
    val answers = offline(logger, essay, note)
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    answers.setStateFromUserInteraction(note, "other", MINOR, at)
    val before = answers.info
    val changes: Seq[() => Unit] = Seq(
      () => answers.setStateFromUserInteraction(essay, "changed", MAJOR, null),
      () => answers.setStateFromUserInteraction(essay, "changed", null, later),
      () => answers.updateHistory(essay)(_.addState(InteractionState[String](null, MAJOR, later))),
      () => answers.navigate(essay, _ => Some(AnswerNavigation.Target(None, null)), later),
      () => answers.navigate(essay, _.reset, null),
      () => answers.resetToDefault(essay, null)) ++
      incompleteEvents.map(event => () => answers.updateHistory(essay)(_.addEvent(event)))
    changes.foreach(_())
    assertEquals(answers.info, before)
    assertEquals(logger.getOut().split("Recovered from exception by: Ignored a change of essay_history").length - 1, changes.size)
    assertEquals((answers.currentValue(essay), answers.currentValue(note)), ("kept", "other"))
    assertEquals(answers.navigation(essay).current, "kept")
    assertEquals(answers.currentHistory(essay).cleanedHistory().answerEvents.map(_.newState), Set("kept"))
  }

  private def unreadable[F <: InteractionFormat](entry: InteractionEntry[F]): InteractionEntry[F] =
    entry.copy(cache = entry.cache.copy(histories = Map.empty))

  test("an exercise whose history cannot be read shows its default answer and navigation with a warning; the others read theirs") {
    val essay = TextInteraction("essay")
    val note = TextInteraction("note")
    val logger = SyncLogger(BasicLogger())
    val store = State(InteractionInfo.empty(context))
    val answers = InteractionController(store)
    answers.bind(InteractionScope(context, Seq(essay, note), SyncConnection.offline.copy(logger = logger)))
    answers.setStateFromUserInteraction(essay, "lost", MINOR, at)
    answers.setStateFromUserInteraction(note, "other", MINOR, at)
    store.update(info => info.copy(entries = info.entries.updatedWith(essay.keyForSerialization)(_.map(unreadable(_)))))
    assertEquals((answers.currentValue(essay), answers.currentValue(note)), (essay.defaultValue, "other"))
    assertEquals(answers.navigation(essay).current, essay.defaultValue)
    assertEquals(answers.report(essay).destinationsWithSufficientWrites, Set.empty[SyncInformationWithContext])
    recovered(logger, "Showed the default history of essay_history")
    assert(!logger.getOut().contains("default history of note_history"), logger.getOut())
  }

  test("a missing user answer fails at once, before the exercise reads it, and changes nothing") {
    val image = pixels
    val answers = offline(SyncLogger(BasicLogger()), image)
    val before = answers.info
    intercept[IllegalArgumentException](answers.setStateFromUserInteraction(image, null, MAJOR, at))
    intercept[IllegalArgumentException](answers.applyUserChange(image, null, _ => MAJOR))
    assertEquals(answers.info, before)
  }

  test("a stored or read answer whose field was decoded as null is discarded and reported before any view reads it") {
    val exercise = choice
    val written = ujson.read(InteractionHistoryJson.fromHistory(ChoiceInteractionFormat, InteractionHistory(ChoiceInteractionFormat,
      InteractionEvents(Set[InteractionEvent[Choice]](AnswerChangedEvent[Choice](ChoiceState(Nil), later, MAJOR))))).historyJson.render())
    val event = written("events")("values")(0).obj.toSeq.map((key, value) => key -> (if key == "newState" then ujson.Obj("selectionEvents" -> ujson.Null) else value))
    val history = InteractionHistoryJson(ChoiceInteractionFormat, ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr(ujson.Obj.from(event)))))
    val logger = BasicLogger()
    val store = GatedHistoryStore(context)
    val answers = connected(store.syncLogger, Seq(store.forHistory()), exercise)
    val before = answers.info
    answers.restoreHistory(logger, exercise, history)
    assertEquals(answers.info, before)
    recovered(logger, "Discarded the stored history of choice_history")
    store.values.set(Map(raw(exercise) -> history.serialized))
    answers.sync.fetch(exercise, forceFlush = true).map { _ =>
      assertEquals(answers.currentValue(exercise), ChoiceState(Nil))
      assertEquals(answers.currentValue(exercise).selectionEvents, Nil)
      recovered(store.syncLogger, "Discarding malformed interaction history")
    }
  }

  // DESTINATION RESPONSES

  /** A destination in front of `store` whose reads, writes and flushes the test may replace. */
  private final class FaultyDestination(val store: GatedHistoryStore) extends SyncDestinationHistoryHandler {
    private val underlying = store.forHistory()
    val read = State(Option.empty[() => Future[Map[SyncContext, InteractionHistoryJson]]])
    val write = State(Option.empty[() => Future[SyncSuccess[EventId]]])
    val flushes = State(0)
    val flushing = State[() => Unit](() => ())
    def syncLogger: SyncLogger = store.syncLogger
    def definition: SyncDestinationDefinition = underlying.definition
    def clearValue(key: SyncContext)(implicit ec: ExecutionContext) = underlying.clearValue(key)
    def clearValues(usage: UsageContext)(implicit ec: ExecutionContext) = underlying.clearValues(usage)
    def clearAllHistories(usage: UsageContext)(using ExecutionContext) = underlying.clearAllHistories(usage)
    def storeHistory(key: SyncContext, history: InteractionHistoryJson)(using ExecutionContext): Future[SyncSuccess[EventId]] =
      write.now().fold(underlying.storeHistory(key, history))(_())
    override def storeHistories(histories: Map[SyncContext, InteractionHistoryJson])(using ExecutionContext): Future[SyncSuccess[EventId]] =
      write.now().fold(underlying.storeHistories(histories))(_())
    def readHistories(usage: UsageContext)(using ExecutionContext): Future[FetchResponse[SyncContext, InteractionHistoryJson]] = underlying.readHistories(usage)
    override def readHistoriesInRange(usage: UsageContext, keys: Seq[SyncContext], starting: Instant, until: Instant,
        strategy: EventSyncStrategy)(using ec: ExecutionContext): Future[Map[SyncContext, InteractionHistoryJson]] =
      read.now().fold(underlying.readHistoriesInRange(usage, keys, starting, until, strategy))(_())
    override def flush(forceFlush: Boolean): Unit = {
      flushes.update(_ + 1)
      flushing.now()()
    }
  }

  private def destination(): FaultyDestination = FaultyDestination(GatedHistoryStore(context))

  /** Answers of `interactions` synchronized with `destinations`, reporting through `logger`; changes are stored only
    * when the test asks for it.
    */
  private def connected(logger: SyncLogger, destinations: Seq[SyncDestinationHistoryHandler],
      interactions: WorkbookInteractionElement[? <: InteractionFormat]*): InteractionController = {
    val controller = new InteractionController(State(InteractionInfo.empty(context)), _ => ())
    controller.bind(InteractionScope(context, interactions, SyncConnection(destinations.map(handler =>
      SyncInformation(handler.definition, EventSyncStrategy.SYNC_EVERYTHING).forContext(context, _ => handler)).toSet,
      ExecutionContextInformation.default, logger)))
    controller
  }

  private def raw(interaction: WorkbookInteractionElement[?]): String =
    SyncContext.serializer.serialize(context.toSyncContext(interaction.keyForSerialization))
  private def envelope(format: String, history: ujson.Value): String = ujson.write(ujson.Obj("format" -> format, "historyJson" -> history))

  test("unreadable, foreign and malformed records of a destination are discarded and reported; the readable ones arrive") {
    val faults = Seq("not JSON" -> "\"not JSON\"", "no envelope" -> "{\"format\": 3}",
      "an unknown format" -> envelope("NoSuchFormat", malformedTextHistories(0)._2),
      "another format" -> InteractionHistoryJson.fromHistory(BinaryPixelInteractionFormat, InteractionHistory.empty(BinaryPixelInteractionFormat)).serialized) ++
      malformedTextHistories.map((name, history) => name -> envelope(TextInteractionFormat.name, history))
    val broken = faults.map((name, _) => TextInteraction(s"broken-${name.replace(' ', '-')}"))
    val readable = TextInteraction("readable")
    val store = GatedHistoryStore(context)
    val answers = connected(store.syncLogger, Seq(store.forHistory()), (broken :+ readable)*)
    store.values.set(broken.zip(faults).map((interaction, fault) => raw(interaction) -> fault._2).toMap ++ Map(
      raw(readable) -> InteractionHistoryJson.fromHistory(TextInteractionFormat, textHistory("remote", later)).serialized))
    val before = answers.info.entries.view.mapValues(_.history).toMap - readable.keyForSerialization
    answers.sync.fetchAll(forceFlush = true).map { _ =>
      assertEquals(answers.currentValue(readable), "remote")
      assertEquals(answers.info.entries.view.mapValues(_.history).toMap - readable.keyForSerialization, before)
      recovered(store.syncLogger, "Discarding malformed interaction history")
      recovered(store.syncLogger, "Discarded the unreadable history of broken-another-format_history")
    }
  }

  test("a read event whose ID names a different local event is discarded and reported; the other events arrive") {
    val essay = TextInteraction("essay")
    val store = GatedHistoryStore(context)
    val answers = connected(store.syncLogger, Seq(store.forHistory()), essay)
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    val local = answers.currentHistory(essay).answerEvents.find(_.newState == "kept").get
    store.values.set(Map(raw(essay) -> InteractionHistoryJson.fromHistory(TextInteractionFormat,
      textHistory("changed", at, local.eventId).mergeWith(textHistory("other", at.plusSeconds(1)))).serialized))
    answers.sync.fetch(essay, forceFlush = true).map { _ =>
      assertEquals(answers.currentHistory(essay).answerEvents.map(_.newState), Set("kept", "other"))
      recovered(store.syncLogger, s"Discarded 1 events of ${context.toSyncContext(essay.keyForSerialization)} received from")
    }
  }

  test("a write over a stored record whose events conflict with the sent ones keeps the record and reports it") {
    val essay = TextInteraction("essay")
    val store = GatedHistoryStore(context)
    val answers = connected(store.syncLogger, Seq(store.forHistory()), essay)
    answers.setStateFromUserInteraction(essay, "kept", MAJOR, at)
    val local = answers.currentHistory(essay).answerEvents.find(_.newState == "kept").get
    val stored = InteractionHistoryJson.fromHistory(TextInteractionFormat, textHistory("changed", at, local.eventId)).serialized
    store.values.set(Map(raw(essay) -> stored))
    answers.sync.store(essay, forceFlush = true).map { _ =>
      assertEquals(store.values.now(), Map(raw(essay) -> stored))
      assertEquals(answers.report(essay).destinationsWithSufficientWrites, Set.empty[SyncInformationWithContext])
      assertEquals(answers.currentValue(essay), "kept")
      recovered(store.syncLogger, "Kept the stored history of essay_history")
    }
  }

  for (name, failing) <- Seq[(String, () => Future[Map[SyncContext, InteractionHistoryJson]])](
      "throws" -> (() => throw IllegalStateException("offline")),
      "fails" -> (() => Future.failed(IllegalStateException("offline"))),
      "answers nothing" -> (() => Future.successful(null))) do
    test(s"a read that $name is reported; the answers stay and another destination's answers still arrive") {
      val essay = TextInteraction("essay")
      val faulty = destination()
      val healthy = GatedHistoryStore(context)
      healthy.seed(essay, textHistory("remote", later))
      val logger = SyncLogger(BasicLogger())
      val answers = connected(logger, Seq(faulty, healthy.forHistory()), essay)
      faulty.read.set(Some(failing))
      answers.sync.fetch(essay, forceFlush = true).transform(outcome => scala.util.Success(outcome)).map { outcome =>
        assert(outcome.isFailure, "the failure is reported to the caller once the other destinations have been read")
        assertEquals(answers.currentValue(essay), "remote")
        recovered(logger, "Could not fetch event histories for 1 keys")
      }
    }

  test("a read that answers a missing history for a key is reported and leaves the answer unchanged") {
    val essay = TextInteraction("essay")
    val faulty = destination()
    val logger = SyncLogger(BasicLogger())
    val answers = connected(logger, Seq(faulty), essay)
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    val before = answers.currentHistory(essay)
    faulty.read.set(Some(() => Future.successful(Map(context.toSyncContext(essay.keyForSerialization) -> null))))
    answers.sync.fetch(essay, forceFlush = true).map { _ =>
      assertEquals(answers.currentHistory(essay), before)
      recovered(logger, "Discarded the unreadable history of essay_history")
    }
  }

  for (name, failing) <- Seq[(String, () => Future[SyncSuccess[EventId]])](
      "throws" -> (() => throw IllegalStateException("offline")),
      "fails" -> (() => Future.failed(IllegalStateException("offline"))),
      "acknowledges nothing" -> (() => Future.successful(null))) do
    test(s"a write that $name is reported; the answer stays and remains unconfirmed") {
      val essay = TextInteraction("essay")
      val faulty = destination()
      val logger = SyncLogger(BasicLogger())
      val answers = connected(logger, Seq(faulty), essay)
      answers.setStateFromUserInteraction(essay, "kept", MAJOR, at)
      faulty.write.set(Some(failing))
      answers.sync.store(essay, forceFlush = true).transform(outcome => scala.util.Success(outcome)).map { outcome =>
        assert(outcome.isFailure)
        assertEquals(answers.currentValue(essay), "kept")
        assertEquals(answers.report(essay).destinationsWithSufficientWrites, Set.empty[SyncInformationWithContext])
        recovered(logger, "Could not store event histories for 1 keys")
      }
    }

  test("a destination that fails to flush is reported and keeps neither the others from flushing nor a synchronization from completing") {
    val essay = TextInteraction("essay")
    val faulty = destination()
    val healthy = destination()
    val logger = SyncLogger(BasicLogger())
    val answers = connected(logger, Seq(faulty, healthy), essay)
    faulty.flushing.set(() => throw IllegalStateException("no network"))
    answers.setStateFromUserInteraction(essay, "kept", MAJOR, at)
    answers.sync.flush()
    answers.sync.sendPending()
    assert(healthy.flushes.now() >= 2, "the other destination was flushed")
    recovered(logger, "Could not send the buffered requests to")
    answers.sync.ensureSynced().map { _ =>
      assertEquals(answers.currentValue(essay), "kept")
      assertEquals(answers.report(essay).destinationsWithSufficientWrites.size, 2, "the writes reached both destinations")
      recovered(logger, "Could not flush the requests to")
    }
  }

  // FEEDBACK

  private type Graded = TextInputWithLlmGradingAndScaffoldingFormat.type
  private type Result = GradingResult[String, MessengerModel]

  /** A grader whose result `reply` gives. */
  private class Grader(reply: (Grader, String) => Future[Result], behavior: it.evadid.workbook.abstractions.FeedbackRunningBehavior =
      it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ONLY_MANUALLY) extends WorkbookInteractionGrader[String, MessengerModel] {
    override val key = java.util.UUID.randomUUID().toString
    override val persistedType = "MalformedDataTestGrader"
    override val importance = GradingImportance.REQUIRED_TEST
    override val runningBehavior = behavior
    override val gradingEntity = FeedbackEntity.TestEntity
    override protected def handleGrading(state: String, context: ExecutionContextInformation): Future[Result] = reply(this, state)
  }
  private def correct = new Grader((grader, state) => Future.successful(GradingResult(grader, state, GradingStatus.Correct)))

  private def graded(id: String, graders: List[WorkbookInteractionGrader[String, MessengerModel]]): WorkbookInteractionElement[Graded] =
    new WorkbookInteractionElement[Graded] {
      override val elementId = id
      override val defaultValue = "answer"
      override lazy val childrenOfThisElement = List.empty[WorkbookElement]
      override val associatedFactory = TextInteraction.factory
      override val gradingElements = graders
    }

  test("a grader result that is missing, belongs to another grader or is thrown is recorded as that grader's error and reported") {
    val other = correct
    val missing = new Grader((_, _) => Future.successful(null))
    val foreign = new Grader((_, state) => Future.successful(GradingResult(other, state, GradingStatus.Correct)))
    val throwing = new Grader((_, _) => Future.unit.map(_ => ???)) {
      override def gradeStateSafe(state: String, forceGrading: Boolean, importance: UpdateImportance, context: ExecutionContextInformation): Future[Result] =
        throw IllegalStateException("broken grader")
    }
    val good = correct
    val exercise = graded("graded", List(missing, foreign, throwing, good))
    val logger = SyncLogger(BasicLogger())
    val answers = offline(logger, exercise)
    answers.feedback(exercise).getOrCalculateGrading(forceGrading = true).map { result =>
      Seq(missing, foreign, throwing).foreach(grader => assert(result.graderResultMap(grader).gradingStatus.isInstanceOf[GradingStatus.TestError], grader))
      assertEquals(result.graderResultMap(good).gradingStatus, GradingStatus.Correct)
      assertEquals(answers.feedback(exercise).getCurrentStateOfGrading("answer").graderResultMap(good).gradingStatus, GradingStatus.Correct)
      assertEquals(logger.getOut().split("Recovered from exception by: Recorded an error for the malformed result of grader").length - 1, 3)
    }
  }

  test("recorded feedback of unknown graders or answers is ignored; the own graders grade as usual") {
    val own = correct
    val foreign = correct
    val exercise = graded("graded", List(own))
    val logger = SyncLogger(BasicLogger())
    val answers = offline(logger, exercise)
    val received = answers.currentHistory(exercise)
      .addGrading(GradingResult(foreign, "answer", GradingStatus.Incorrect))
      .addGrading(GradingResult(own, "never answered", GradingStatus.Incorrect))
    answers.restoreHistory(logger, exercise, InteractionHistoryJson.fromHistory(TextInputWithLlmGradingAndScaffoldingFormat, received))
    assertEquals(answers.currentValue(exercise), "answer")
    assertEquals(answers.feedback(exercise).getCurrentStateOfGrading("answer").graderResultMap.get(own).map(_.gradingStatus),
      Some(GradingStatus.NotRequested))
    answers.feedback(exercise).getOrCalculateGrading(forceGrading = true).map { result =>
      assertEquals(result.graderResultMap(own).gradingStatus, GradingStatus.Correct)
      assertEquals(result.graderResultMap.keySet.map(_.key), Set(own.key))
      assertEquals(logger.getOut(), "")
    }
  }

  test("a reaction to a change that fails is reported; it neither reaches the writer nor stops the other reactions") {
    val broken = new Grader((grader, state) => Future.successful(GradingResult(grader, state, GradingStatus.Correct))) {
      override def shouldRunGrader(forceGrading: Boolean, importance: UpdateImportance): Boolean = throw IllegalStateException("broken grader")
    }
    val failing = graded("failing", List(broken))
    val working = graded("working", List(new Grader((grader, state) => Future.successful(GradingResult(grader, state, GradingStatus.Correct)),
      it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ALWAYS)))
    val logger = SyncLogger(BasicLogger())
    val answers = offline(logger, failing, working)
    answers.setStateFromUserInteraction(failing, "changed", MAJOR, at)
    answers.setStateFromUserInteraction(working, "changed", MAJOR, at)
    answers.resetAllToDefaults(at.plusSeconds(1))
    assertEquals((answers.currentValue(failing), answers.currentValue(working)), ("answer", "answer"))
    recovered(logger, "Skipped the reactions to the change of failing_history")
    assert(!logger.getOut().contains("working_history"), logger.getOut())
    answers.feedback(working).getOrCalculateGrading().map(result =>
      assert(result.graderResultMap.values.forall(_.gradingStatus == GradingStatus.Correct), "the other interaction was graded automatically"))
  }
}
