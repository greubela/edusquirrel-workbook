package it.evadid.workbook.sync.model

import it.evadid.workbook.elements.WorkbookContent

import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap, LanguageMapContentId}
import it.evadid.core.util.error.SerializedException
import it.evadid.core.util.error.SerializedException.SimpleStackTraceElement
import it.evadid.workbook.abstractions.{FeedbackEntity, ScaffolderReference}
import it.evadid.workbook.abstractions.InteractionFormat.{
  ChoiceInteractionFormat, LabeledCheckboxInteractionFormat,
  SqlCommandExerciseFormat, TextInputWithLlmGradingAndScaffoldingFormat, TextInteractionFormat
}
import it.evadid.workbook.abstractions.grading.{Assessment, Verdict}
import it.evadid.workbook.abstractions.scaffolding.{Hint, HintRequest}
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord}
import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.interactions.gpt.{TextInputLlmGrader, TextInputWithScaffoldingAndGrading}
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import java.time.{Instant, LocalDateTime, ZoneOffset}
import it.evadid.workbook.abstractions.InteractionFormat
import munit.FunSuite
import upickle.default.*

/** The envelope must retain its own type information without any workbook or context registry. */
class InteractionHistoryJsonSpec extends FunSuite {
  private type FeedbackFormat = TextInputWithLlmGradingAndScaffoldingFormat.type
  private val feedbackFormat: FeedbackFormat = TextInputWithLlmGradingAndScaffoldingFormat
  private val time = LocalDateTime.of(2026, 11, 18, 12, 13, 14, 123456789).toInstant(ZoneOffset.UTC)
  private val answer = "quoted \"answer\"\\path\n学校 🧪"
  private val grader = TextInputLlmGrader(LanguageMapContentId("custom/task"), None,
    TextInputWithScaffoldingAndGrading.ContentForLlmInteraction(LanguageMapContentId("custom/criterion"), Map.empty))
  private val transcript = MessengerModel(Seq(Message("feedback transcript\n学校", MessengerModel.pAgent)))
  private val feedback: LanguageMap[AppLanguage.HumanLanguage] = LanguageMap.mapBasedLanguageMap(Map(
    AppLanguage.English -> "Try again", AppLanguage.German -> "Noch einmal"))
  private val answerRef = InteractionFormat.referenceOf(feedbackFormat, answer)
  private val hints = InteractionFormat.hintSource(feedbackFormat, ScaffolderReference("tutor"))
  private val grading = InteractionFormat.gradingSource(feedbackFormat, grader.reference)
  private val feedbackHistory = InteractionHistory[FeedbackFormat](feedbackFormat, InteractionEvents(Set(
    AnswerChangedEvent[FeedbackFormat](answer, time, UpdateImportance.MINOR),
    FeedbackRequestedEvent[FeedbackFormat](grading, answerRef, time.plusNanos(1)),
    FeedbackEndedEvent[FeedbackFormat](FeedbackRecord(grading, answerRef,
      FeedbackOutcome.Completed(Assessment(Verdict.Correct, feedback, Some(transcript))), time.plusNanos(2))),
    FeedbackRequestedEvent[FeedbackFormat](hints, answerRef, time.plusNanos(3)),
    FeedbackEndedEvent[FeedbackFormat](FeedbackRecord(hints, answerRef,
      FeedbackOutcome.Completed(Hint(feedback, FeedbackEntity.LlmEntity, Some(transcript))), time.plusNanos(4)))
  )))

  private def copies(value: InteractionHistoryJson): Seq[InteractionHistoryJson] = Seq(
    InteractionHistoryJson.deserialize(value.serialized),
    read[InteractionHistoryJson](write[InteractionHistoryJson](value)),
    readBinary[InteractionHistoryJson](writeBinary[InteractionHistoryJson](value)))

  private def assertRoundTrips[F <: InteractionFormat](format: F, history: InteractionHistory[F]): Unit = {
    val original = InteractionHistoryJson.fromHistory(format, history)
    copies(original).foreach { decoded =>
      assertEquals(decoded, original, format.persistedName) // Includes the exact inner JSON string.
      assert(decoded.format eq format)
      assertEquals(decoded.typedAs(format), history)
      val selfTyped = decoded.toTyped
      assertEquals(InteractionHistoryJson.fromHistory[decoded.format.type](decoded.format, selfTyped).typedAs(format), history)
    }
  }

  test("empty envelopes round-trip through JSON and MessagePack for every registered format") {
    InteractionFormat.registry.all.foreach { format =>
      assertRoundTrips[format.type](format, InteractionHistory.empty(format))
    }
  }

  test("answer envelopes preserve escaping, importance, timestamp ties and the full nanosecond range") {
    val events = Set[InteractionEvent[TextInteractionFormat.type]](
      AnswerChangedEvent[TextInteractionFormat.type]("minimum", Instant.MIN, UpdateImportance.DEFAULT),
      AnswerChangedEvent[TextInteractionFormat.type](answer, time, UpdateImportance.TEMPORARY),
      AnswerChangedEvent[TextInteractionFormat.type]("same timestamp", time, UpdateImportance.MINOR),
      AnswerChangedEvent[TextInteractionFormat.type]("adjacent nanosecond", time.plusNanos(1), UpdateImportance.MAJOR),
      AnswerChangedEvent[TextInteractionFormat.type]("maximum", Instant.MAX, UpdateImportance.MAJOR))
    assertRoundTrips(TextInteractionFormat, InteractionHistory(TextInteractionFormat, InteractionEvents(events)))
  }

  test("populated Boolean and structured answer envelopes use their declared state codecs") {
    val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR))
    val choice = InteractionHistory.empty(ChoiceInteractionFormat)
      .addEvent(AnswerChangedEvent[ChoiceInteractionFormat.type](ChoiceState(Seq(ChoiceSelectedEvent(time, ChoiceOptionWorkbookContent(WorkbookContent(LanguageMapContentId("custom/option")), None)))), time, UpdateImportance.MAJOR))
    assertRoundTrips(LabeledCheckboxInteractionFormat, checkbox)
    assertRoundTrips(ChoiceInteractionFormat, choice)
  }

  test("all feedback lifecycle events retain multilingual feedback, transcripts and timestamps") {
    assertEquals(feedbackHistory.size, 5)
    assertRoundTrips(TextInputWithLlmGradingAndScaffoldingFormat, feedbackHistory)
  }

  test("a hint keeps the question it answers; a saved hint without a request is a hint on the answer") {
    val question = HintRequest.Question("Warum \"so\"?")
    val asked = feedbackHistory.addFeedback(FeedbackRecord(hints, answerRef,
      FeedbackOutcome.Completed(Hint(feedback, FeedbackEntity.LlmEntity, Some(transcript), question)), time.plusNanos(5)))
    assertRoundTrips(TextInputWithLlmGradingAndScaffoldingFormat, asked)
    assertEquals(asked.taskHints.flatMap(_.outcome.arrived).map(_.request), Seq(HintRequest.OfAnswer, question))
    val saved = InteractionHistoryJson.fromHistory(feedbackFormat, feedbackHistory).serialized
    assert(!saved.contains("\"request\""), "a hint on the answer is saved as before")
  }

  test("feedback-only deltas round-trip without inventing an answer event") {
    val delta = feedbackHistory.copy(events = InteractionEvents(feedbackHistory.events.values.filter {
      case _: AnswerChangedEvent[FeedbackFormat] => false
      case _ => true
    }))
    assert(delta.answerEvents.isEmpty)
    assertRoundTrips(TextInputWithLlmGradingAndScaffoldingFormat, delta)
  }

  test("saved feedback errors keep the messages of an error and its causes, never a stack trace") {
    val cause = SerializedException("root cause", Seq.empty, None)
    val error = SerializedException("execution failed", Seq(SimpleStackTraceElement("Grader", "run", "Grader.scala", 42)), Some(cause))
    val history = InteractionHistory[FeedbackFormat](feedbackFormat, InteractionEvents(Set(
      FeedbackEndedEvent[FeedbackFormat](FeedbackRecord(grading, answerRef,
        FeedbackOutcome.Failed(FeedbackFailure.of(error), Some(Assessment(Verdict.Incorrect, feedback, Some(transcript)))), time)),
      FeedbackEndedEvent[FeedbackFormat](FeedbackRecord(hints, answerRef,
        FeedbackOutcome.Failed(FeedbackFailure.of(error), Some(Hint(feedback, FeedbackEntity.LlmEntity, Some(transcript)))), time.plusNanos(1)))
    )))
    assertRoundTrips(TextInputWithLlmGradingAndScaffoldingFormat, history)
    assertEquals(FeedbackFailure.of(error), FeedbackFailure(FailureCause.Internal, "execution failed: root cause"))
    val saved = InteractionHistoryJson.fromHistory(TextInputWithLlmGradingAndScaffoldingFormat, history).serialized
    assert(!saved.contains("Grader.scala") && !saved.contains("stackTrace"), saved)
  }

  test("the envelope nests the history as JSON; a history read as text is parsed once") {
    val envelope = InteractionHistoryJson.fromHistory(TextInputWithLlmGradingAndScaffoldingFormat, feedbackHistory)
    val json = ujson.read(envelope.serialized)
    assert(json("historyJson").objOpt.isDefined, envelope.serialized)
    assertEquals(InteractionHistoryJson(envelope.format, envelope.historyJson.render()), envelope)
    intercept[IllegalArgumentException](InteractionHistoryJson(envelope.format, "{not json"))
  }

  test("events saved one by one read back whole") {
    val older = AnswerChangedEvent[FeedbackFormat]("older answer", time.minusSeconds(5), UpdateImportance.MAJOR)
    val history = feedbackHistory.mergeWith(InteractionHistory[FeedbackFormat](feedbackFormat, InteractionEvents(Set(older))))
    val texts = InteractionHistoryJson.fromHistory(feedbackFormat, history).eventTexts.map(_._2)
    assertEquals(InteractionHistoryJson.ofEvents(feedbackFormat, texts).typedAs(feedbackFormat), history)
  }

  test("heterogeneous envelope sequences round-trip without a shared interaction type") {
    val text = InteractionHistory.empty(TextInteractionFormat)
      .addEvent(AnswerChangedEvent[TextInteractionFormat.type](answer, time, UpdateImportance.MAJOR))
    val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](false, time, UpdateImportance.MAJOR))
    val original = Seq(InteractionHistoryJson.fromHistory(TextInteractionFormat, text),
      InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, checkbox),
      InteractionHistoryJson.fromHistory(TextInputWithLlmGradingAndScaffoldingFormat, feedbackHistory))
    Seq(read[Seq[InteractionHistoryJson]](write(original)), readBinary[Seq[InteractionHistoryJson]](writeBinary(original))).foreach { decoded =>
      assertEquals(decoded, original)
      assertEquals(decoded(0).typedAs(TextInteractionFormat), text)
      assertEquals(decoded(1).typedAs(LabeledCheckboxInteractionFormat), checkbox)
      assertEquals(decoded(2).typedAs(TextInputWithLlmGradingAndScaffoldingFormat), feedbackHistory)
    }
  }

  test("format identity survives round trips even when two formats have identical payload schemas") {
    val eventId = EventId.random()
    val text = InteractionHistory.empty(TextInteractionFormat)
      .addEvent(AnswerChangedEvent[TextInteractionFormat.type](answer, time, UpdateImportance.MAJOR, eventId))
    val sql = InteractionHistory.empty(SqlCommandExerciseFormat)
      .addEvent(AnswerChangedEvent[SqlCommandExerciseFormat.type](answer, time, UpdateImportance.MAJOR, eventId))
    val textEnvelope = InteractionHistoryJson.fromHistory(TextInteractionFormat, text)
    val sqlEnvelope = InteractionHistoryJson.fromHistory(SqlCommandExerciseFormat, sql)
    assertEquals(textEnvelope.historyJson, sqlEnvelope.historyJson)
    assertRoundTrips(TextInteractionFormat, text)
    assertRoundTrips(SqlCommandExerciseFormat, sql)
    copies(textEnvelope).foreach(decoded => intercept[IllegalArgumentException](decoded.typedAs(SqlCommandExerciseFormat)))
  }

  test("the storage rule: the sent format decides, a record of another format is replaced, conflicting events keep the record") {
    def text(state: String, id: EventId = EventId.random()) =
      InteractionHistory.empty(TextInteractionFormat).addEvent(AnswerChangedEvent[TextInteractionFormat.type](state, time, UpdateImportance.MAJOR, id))

    val stored = text("stored")
    val sent = InteractionHistoryJson.fromHistory(TextInteractionFormat, text("sent"))
    val storedJson = InteractionHistoryJson.fromHistory(TextInteractionFormat, stored)

    val fresh = InteractionHistoryJson.storing(sent)(None).get
    assertEquals((fresh.record, fresh.kept, fresh.replaced), (sent, Set.empty[EventId], None))

    val merged = InteractionHistoryJson.storing(sent)(Some(storedJson)).get
    assertEquals(merged.record.typedAs(TextInteractionFormat), stored.mergeWith(sent.typedAs(TextInteractionFormat)))
    assertEquals((merged.kept, merged.replaced), (stored.events.ids, None))

    val checkbox = InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR)))
    val replaced = InteractionHistoryJson.storing(sent)(Some(checkbox)).get
    assertEquals((replaced.record, replaced.kept), (sent, Set.empty[EventId]))
    assert(replaced.replaced.nonEmpty)
    assert(InteractionHistoryJson.storing(sent)(throw IllegalStateException("unreadable")).get.replaced.nonEmpty)

    val sentId = sent.eventIds.head
    val withUnreadable = InteractionHistoryJson(TextInteractionFormat, InteractionFormat.codecsFor(TextInteractionFormat)
      .historyOf(storedJson.historyJson("events")("values").arr :+ ujson.Obj("eventId" -> sentId.value)))
    val skipping = InteractionHistoryJson.storing(sent)(Some(withUnreadable)).get
    assertEquals(skipping.record.typedAs(TextInteractionFormat), merged.record.typedAs(TextInteractionFormat),
      "the sent event takes the place of an unreadable stored one of its ID")
    assertEquals((skipping.kept, skipping.replaced, skipping.skipped.size), (stored.events.ids, None, 1))
    intercept[IllegalArgumentException](InteractionHistoryJson.storing(withUnreadable)(None))

    val storedId = stored.events.ids.head
    assert(InteractionHistoryJson.storing(InteractionHistoryJson.fromHistory(TextInteractionFormat, text("other", storedId)))(Some(storedJson)).isFailure)
  }

  test("reading is step by step: a malformed structure fails the history, an unreadable event is left out and not rewritten") {
    val valid = InteractionHistoryJson.fromHistory(feedbackFormat, feedbackHistory)
    intercept[Exception](InteractionHistoryJson.deserialize(InteractionHistoryJson(valid.format, "not JSON").serialized))
    intercept[Exception](InteractionHistoryJson.deserialize("""{"format":"unknown-format","historyJson":"{}"}"""))
    intercept[Exception](InteractionHistoryJson.deserialize(InteractionHistoryJson(valid.format, ujson.Obj("events" -> ujson.Obj("values" -> ujson.Obj()))).serialized))

    val broken = Seq(ujson.Obj("eventId" -> EventId.random().value, "$type" -> "unknown"), ujson.Str("not an event"))
    val values = valid.historyJson("events")("values").arr.toSeq ++ broken
    val read = InteractionHistoryJson.deserialize(InteractionHistoryJson(feedbackFormat, InteractionFormat.codecsFor(feedbackFormat).historyOf(values)).serialized)
    assertEquals(read.typedAs(feedbackFormat), feedbackHistory)
    assertEquals(read.unreadableEvents.size, 2)
    val rewritten = read.selected(it.evadid.workbook.sync.EventSyncStrategy.SYNC_EVERYTHING)
    assertEquals(rewritten.unreadableEvents.size, 2, "a derived envelope reports what its record left out")
    assertEquals(ujson.read(rewritten.serialized)("historyJson")("events")("values").arr.size, feedbackHistory.size, "rewriting drops them")
    assertEquals(read.eventTexts.size, feedbackHistory.size)

    val texts = valid.eventTexts.map(_._2) :+ "{not json"
    val ofEvents = InteractionHistoryJson.ofEvents(feedbackFormat, texts)
    assertEquals((ofEvents.typedAs(feedbackFormat), ofEvents.unreadableEvents.size), (feedbackHistory, 1))

    val otherFormat = InteractionHistoryJson.deserialize(valid.copy(format = LabeledCheckboxInteractionFormat).serialized)
    assert(otherFormat.toTyped.answerEvents.isEmpty && otherFormat.unreadableEvents.nonEmpty,
      "answers incompatible with the format are unreadable events")
  }

  test("hints saved before they named their scaffolder are left out; the rest of the history stays") {
    val valid = InteractionHistoryJson.fromHistory(feedbackFormat, feedbackHistory)
    def hintSource(event: ujson.Value): Option[ujson.Obj] =
      event.obj.get("source").orElse(event.obj.get("record").flatMap(_.obj.get("source"))).collect {
        case source: ujson.Obj if source("$type").str == "hint" => source
      }
    val values = valid.historyJson("events")("values").arr.toSeq.map(ujson.copy)
    val old = values.flatMap(hintSource)
    old.foreach { source => source.value.remove("scaffolder"); source("entity") = "LlmEntity" }
    val read = InteractionHistoryJson.deserialize(InteractionHistoryJson(feedbackFormat, InteractionFormat.codecsFor(feedbackFormat).historyOf(values)).serialized)
    assert(old.nonEmpty)
    assertEquals(read.unreadableEvents.size, old.size)
    assertEquals(read.typedAs(feedbackFormat).taskHints, Nil)
    assertEquals(read.typedAs(feedbackFormat).answerEvents, feedbackHistory.answerEvents)
  }
}
