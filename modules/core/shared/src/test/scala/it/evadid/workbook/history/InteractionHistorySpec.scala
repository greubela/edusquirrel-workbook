package it.evadid.workbook.history

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat, ScaffolderReference}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.abstractions.grading.{Assessment, GradedState, GradingResult, Verdict, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, Hint}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction
import it.evadid.workbook.sync.{EventSyncStrategy, UpdateImportance}
import it.evadid.workbook.sync.UpdateImportance.*
import it.evadid.workbook.history.events.*
import it.evadid.workbook.abstractions.scaffolding.HintRequest
import munit.FunSuite
import upickle.default.{read, write}
import java.time.{LocalDateTime, ZoneOffset}

/** The projections every editor, renderer and cache reads from an event history. */
class InteractionHistorySpec extends FunSuite {
  private type F = TextInteractionFormat.type
  private val format: F = TextInteractionFormat

  private def ref(value: String) = InteractionFormat.referenceOf(format, value)

  private def refs(values: String*) = values.map(ref).toSet

  private type Event = InteractionEvent[F]
  private val at = LocalDateTime.of(2026, 5, 4, 10, 0).toInstant(ZoneOffset.UTC)

  private def t(second: Int) = at.plusSeconds(second)

  private def grader(task: String): WorkbookInteractionGrader[String, MessengerModel] =
    TextInputLlmGrader(LanguageMapContentId(s"spec/$task"), None, ContentForLlmInteraction(LanguageMapContentId("spec/criterion"), Map.empty))

  private val spelling = grader("spelling")
  private val content = grader("content")
  private val unused = grader("unused")
  private val tutor = FeedbackEntity.LlmEntity

  private def answer(value: String, second: Int, importance: UpdateImportance = MINOR): Event =
    AnswerChangedEvent[F](value, t(second), importance)

  private def graded(value: String, second: Int, by: WorkbookInteractionGrader[String, MessengerModel] = spelling, verdict: Verdict = Verdict.Correct) =
    GradingResult.completed[String, MessengerModel](by, value, Assessment(verdict), t(second))

  private def gradingSource(by: WorkbookInteractionGrader[String, MessengerModel]) = InteractionFormat.gradingSource(format, by.reference)

  private def gradingDone(value: String, second: Int, by: WorkbookInteractionGrader[String, MessengerModel] = spelling, verdict: Verdict = Verdict.Correct): Event =
    FeedbackEndedEvent[F](FeedbackRecord(gradingSource(by), ref(value), FeedbackOutcome.Completed(Assessment[MessengerModel](verdict)), t(second)))

  private def gradingStarted(value: String, second: Int, by: WorkbookInteractionGrader[String, MessengerModel] = spelling): Event =
    FeedbackRequestedEvent[F](gradingSource(by), ref(value), t(second))

  /** The graders whose assessments `history` records. */
  private def gradedBy(history: InteractionHistory[F]) = history.sourcedEvents.toSeq.map(_.source).collect { case grading: FeedbackSource.Grading[?] => grading.grader }

  private val scaffolder = ScaffolderReference("tutor")
  private val hints = InteractionFormat.hintSource(format, scaffolder)

  private def hint(value: String, second: Int) = FeedbackRecord(hints, ref(value),
    FeedbackOutcome.Completed(Hint[AdditionalInfoLlmScaffolding](LanguageMap.universalMap(s"hint for $value"), tutor, None)), t(second))

  private def hintDone(value: String, second: Int): Event = FeedbackEndedEvent[F](hint(value, second))

  private def hintStarted(value: String, second: Int): Event = FeedbackRequestedEvent[F](hints, ref(value), t(second))

  private def history(events: Event*) = InteractionHistory[F](format, InteractionEvents(events.toSet))

  /** The answers `events` belong to. */
  private def values(events: Iterable[Event]) = events.map(history().stateOf).toSet

  test("cleaning drops the initial default answer and its feedback once the user has answered") {
    val start = answer("start", 0, DEFAULT)
    val typed = answer("typed", 2)
    val feedback = gradingDone("typed", 3)
    val normalized = history(start, gradingDone("start", 1), typed, feedback).cleanedHistory()
    assertEquals(normalized.events.values, Set(typed, feedback))
    assertEquals(values(normalized.events.values), refs("typed"))
    assertEquals(normalized.answerEvents.size, 1)
    assertEquals(normalized.gradingEvents.size, 1)
  }

  test("normalization keeps only the latest of several defaults and keeps feedback for values that are still answered") {
    val onlyDefaults = history(answer("old", 0, DEFAULT), answer("new", 1, DEFAULT), gradingDone("old", 2)).cleanedHistory()
    assertEquals(values(onlyDefaults.events.values), refs("new"))
    val repeated = history(answer("same", 0, DEFAULT), answer("same", 1), gradingDone("same", 2)).cleanedHistory()
    assertEquals(repeated.answerEvents.map(_.updateImportance), Set(MINOR))
    assertEquals(repeated.gradingEvents.size, 1, "the feedback still belongs to an answer in the history")
    assertEquals(history().cleanedHistory(), history())
  }

  test("of equally important answers given at the same time, the one with the greater event ID is the latest, with exactly its feedback") {
    val tieA = answer("tieA", 5)
    val tieB = answer("tieB", 5)
    val (later, earlier) = if tieA.eventId.value > tieB.eventId.value then ("tieA", "tieB") else ("tieB", "tieA")
    val events = Seq(answer("first", 1), gradingDone("first", 2), tieA, tieB,
      gradingDone(later, 6), hintDone(later, 7), gradingDone(earlier, 6), hintStarted("first", 8))
    val latest = history(events *).latestAnswerEvents
    assertEquals(values(latest), refs(later))
    assertEquals(latest.size, 3)
    assertEquals(history().latestAnswerEvents, Set.empty[Event])
    assertEquals(history(answer("start", 0, DEFAULT), answer("mine", 1)).latestAnswerEvents.map(history().stateOf), refs("mine"))
  }

  test("grading projects the latest lifecycle event per configured grader") {
    val state = "answer"
    val restarted = history(answer(state, 0), gradingStarted(state, 1), gradingDone(state, 2),
      gradingDone(state, 1, content), gradingStarted(state, 3, content), gradingDone("other answer", 9))
    val projected = restarted.gradingForState(Seq(spelling, content, unused, spelling), state)
    assertEquals(projected.state, state)
    assertEquals(projected.graderResultMap.keySet, Set(spelling, content, unused), "known graders appear once")
    assertEquals(projected.graderResultMap(spelling).verdict, Some(Verdict.Correct))
    assertEquals(projected.graderResultMap(content).pending, true, "a newer start supersedes an older result")
    assertEquals(projected.graderResultMap(content).time, Some(t(3)))
    assertEquals(projected.graderResultMap(unused).state, FeedbackState.NotRequested)
    val tie = history(gradingStarted(state, 4), gradingDone(state, 4, verdict = Verdict.Incorrect))
    assertEquals(tie.gradingForState(Seq(spelling), state).graderResultMap(spelling).verdict, Some(Verdict.Incorrect),
      "completion wins a timestamp tie")
    assertEquals(restarted.gradingForState(Seq(spelling), "never graded").graderResultMap(spelling).state, FeedbackState.NotRequested)
  }

  test("scaffolding projects the latest hint lifecycle for the state") {
    assertEquals(history(answer("a", 0)).hintForState(scaffolder, "a"), FeedbackState.NotRequested)
    assertEquals(history(hintStarted("a", 1)).hintForState(scaffolder, "a"), FeedbackState.Requested(t(1)))
    assertEquals(history(hintStarted("a", 1), hintDone("a", 2)).hintForState(scaffolder, "a"), FeedbackState.Ended(hint("a", 2).outcome, t(2)))
    assertEquals(history(hintDone("a", 2), hintStarted("a", 3)).hintForState(scaffolder, "a"), FeedbackState.Requested(t(3)),
      "a requested follow-up hint is pending again")
    assertEquals(history(hintDone("b", 2)).hintForState(scaffolder, "a"), FeedbackState.NotRequested)
    val reply = FeedbackEndedEvent[F](hint("a", 4).copy(outcome = FeedbackOutcome.Completed(Hint[AdditionalInfoLlmScaffolding](
      LanguageMap.universalMap("reply"), tutor, None, HintRequest.Question("why?")))))
    assertEquals(history(hintStarted("a", 1), hintDone("a", 2), hintStarted("a", 3), reply).hintForState(scaffolder, "a"),
      FeedbackState.Ended(hint("a", 2).outcome, t(2)), "a question's reply ends its request but does not stand for the answer")
  }

  test("adding results ignores unfinished gradings and never duplicates a published result") {
    val empty = InteractionHistory.empty(format)
    assertEquals(empty.addGrading(GradingResult(spelling, "a", FeedbackState.Requested(t(1)))), empty)
    assertEquals(empty.addGrading(GradingResult.notRequested(spelling, "a")), empty)
    val once = empty.addGrading(graded("a", 1))
    assertEquals(once.addGrading(graded("a", 1)), once)
    assertEquals(gradedBy(once.addGradings(Seq(graded("a", 1), graded("a", 2)))).size, 2)
    val both = empty.addGrading(GradedState("a", Map(spelling -> graded("a", 1), content -> graded("a", 1, content))))
    assertEquals(gradedBy(both).toSet, Set(spelling.reference, content.reference))
    val finished = empty.addFeedback(hint("a", 2))
    assertEquals(finished.addFeedback(hint("a", 2)), finished)
    assertEquals(finished.recordedHint(scaffolder, "a"), Some(hint("a", 2)))
  }

  test("histories built from results project the same answers and gradings") {
    val states = Set(InteractionState("a", MINOR, t(1)), InteractionState("b", MAJOR, t(2)))
    val built = InteractionHistory.fromResults[F](format, states, Set(GradedState("b", Map(spelling -> graded("b", 3)))))
    assertEquals(built.answerStates, states)
    assertEquals(built.gradingForState(Seq(spelling), "b").graderResultMap(spelling), graded("b", 3))
  }

  test("event identities survive codecs; an equal event or state is added once, different content under a known id never") {
    val first = AnswerChangedEvent[F]("a", t(1), MAJOR)
    val independent = AnswerChangedEvent[F]("a", t(1), MAJOR)
    assertNotEquals(first.eventId, independent.eventId)
    val original = history(first)
    assertEquals(read[InteractionHistory[F]](write(original)), original)
    assertEquals(original.addEvent(independent).size, 2)
    assertEquals(original.addEvent(first), original, "adding an equal event is a no-op")
    val published = original.addState(InteractionState("b", MAJOR, t(2)))
    assertEquals(published.addState(InteractionState("b", MAJOR, t(2))), published, "publishing a state again keeps its event")
    val revised = first.copy[F](newState = "revised")
    intercept[IllegalArgumentException](original.addEvent(revised))
    intercept[IllegalArgumentException](InteractionEvents[F](Set(first, revised)))
    assertEquals(EventId(first.eventId.value), first.eventId)
    intercept[IllegalArgumentException](EventId("7"))
    val codec = format.codecs.eventSerializer
    val malformed = ujson.read(codec.serialize(first))
    malformed("eventId") = "not-a-uuid"
    intercept[Exception](codec.deserialize(ujson.write(malformed)))
    malformed.obj.remove("eventId")
    intercept[Exception](codec.deserialize(ujson.write(malformed)))
  }

  test("merging is idempotent, commutative and associative; a different event under a known id is rejected") {
    val a = history(answer("a", 1), gradingDone("a", 2))
    val b = history(answer("b", 3), hintStarted("b", 4))
    val c = history(answer("c", 5, MAJOR))
    assertEquals(a.mergeWith(a), a)
    assertEquals(a.mergeWith(b), b.mergeWith(a))
    assertEquals(a.mergeWith(b).mergeWith(c), a.mergeWith(b.mergeWith(c)))
    assertEquals(a.mergeWith(Seq(b, c)), a.mergeWith(b).mergeWith(c))
    val merged = a.mergeWith(Seq(b, c))
    assertEquals((merged.size, merged.timestampLastChanged), (5, Some(t(5))))
    val original = AnswerChangedEvent[F]("draft", t(1), MINOR)
    val revised = original.copy[F](newState = "revised")
    intercept[IllegalArgumentException](history(original).mergeWith(history(revised)))
    assertEquals(history().timestampLastChanged, None)
    assertEquals(history().cleanedHistory(), history(), "an empty history stays empty")
  }

  test("an unchanged history is kept with what it derived: by cleaning it, by merging known events, and by its fingerprints") {
    val latest = answer("b", 3, MAJOR)
    val known = history(answer("a", 1, MAJOR), gradingDone("a", 2), latest)
    assert(known.cleanedHistory() eq known, "a clean history is its own cleanup")
    assert(known.mergeWith(known) eq known)
    assert(known.mergeWith(history(latest)) eq known, "merging events it holds")
    assert(known.latestAnswerEvents eq known.latestAnswerEvents)
    val typing = history(answer("a", 1, MAJOR), answer("typing", 2, TEMPORARY), answer("b", 3, MAJOR))
    assert(typing.cleanedHistory() eq typing.cleanedHistory(), "a history is cleaned once")
    // An answer's fingerprint is derived once, whichever history derives it.
    assert(history(answer("a", 1)).stateOf(answer("a", 1)) eq known.stateOf(answer("a", 4)))
  }

  test("cleaning drops superseded TEMPORARY answers with their own feedback and keeps the current answer") {
    val typing = history(answer("a", 1), gradingDone("a", 2), answer("typing", 3, TEMPORARY), gradingStarted("typing", 4))
    assertEquals(typing.cleanedHistory(), typing, "the current answer stays, even when it is temporary")
    val committed = history(answer("a", 1), gradingDone("a", 2), answer("typing", 3, TEMPORARY), gradingStarted("typing", 4),
      hintStarted("a", 5), answer("b", 6, MAJOR)).cleanedHistory()
    assertEquals(committed.answerEvents.map(_.newState), Set("a", "b"))
    assertEquals(values(committed.events.values), refs("a", "b"), "in-flight feedback of retained answers stays")
  }

  test("of answers recorded at the same time, the more important one is the latest") {
    // Scala.js's millisecond clock gives a draft and the answer recorded right after it the same time.
    val committed = history(answer("typing", 1, TEMPORARY), answer("wrong", 1))
    assertEquals(committed.latestAnswer, Some(InteractionState("wrong", MINOR, t(1))))
    assertEquals(committed.cleanedHistory().answerStates, Set(InteractionState("wrong", MINOR, t(1))), "the draft is superseded")
    assertEquals(history(answer("typing", 1, TEMPORARY), answer("wrong", 1), answer("wrong", 1, MAJOR)).cleanedHistory().answerStates,
      Set(InteractionState("wrong", MAJOR, t(1))))
  }

  test("cleaning drops an answer's entry that the same answer with a higher importance supersedes") {
    // The same time, as Scala.js's millisecond clock gives a MINOR answer and its MAJOR commit.
    val upgraded = history(answer("a", 1), answer("a", 1, MAJOR)).cleanedHistory()
    assertEquals(upgraded.answerStates, Set(InteractionState("a", MAJOR, t(1))))
    val both = history(answer("a", 1), gradingDone("a", 2), answer("a", 3, MAJOR), answer("b", 4), answer("b", 4, MAJOR)).cleanedHistory()
    assertEquals(both.answerStates, Set(InteractionState("a", MAJOR, t(3)), InteractionState("b", MAJOR, t(4))))
    assertEquals(values(both.events.values), refs("a", "b"), "the upgraded answer's feedback stays")
    val returned = history(answer("a", 1), answer("b", 2), answer("a", 3, MAJOR))
    assertEquals(returned.cleanedHistory(), returned, "returning to an earlier answer upgrades nothing")
  }

  test("SYNC_MAJOR skips TEMPORARY answers; SYNC_LAST sends only the current answer; KEEP_LAST_MAJOR only the latest major one") {
    val typing = history(answer("start", 0, DEFAULT), answer("a", 1, MAJOR), gradingDone("a", 2), answer("b", 3),
      gradingDone("b", 4), answer("typing", 5, TEMPORARY), gradingStarted("typing", 6))
    assertEquals(values(typing.cleanWithStrategy(EventSyncStrategy.SYNC_MAJOR).events.values), refs("a", "b", "typing"),
      "major answers and the latest committed (MINOR) answer, with feedback, and MAJOR feedback events such as requests")
    assertEquals(values(typing.cleanWithStrategy(EventSyncStrategy.SYNC_LAST).events.values), refs("typing"))
    assertEquals(typing.cleanWithStrategy(EventSyncStrategy.SYNC_EVERYTHING), typing)
    val untouched = history(answer("start", 0, DEFAULT), gradingDone("start", 1))
    assertEquals(untouched.cleanWithStrategy(EventSyncStrategy.SYNC_LAST), untouched)
    assertEquals(untouched.cleanWithStrategy(EventSyncStrategy.SYNC_MAJOR), untouched)
    val major = answer("major", 2, MAJOR)
    assertEquals(history(answer("typing", 1, TEMPORARY), major, answer("minor", 3)).cleanWithStrategy(EventSyncStrategy.KEEP_LAST_MAJOR),
      history(major), "KEEP_LAST_MAJOR keeps the latest major answer, not newer minor ones")
  }

  test("every sync strategy is stable: selecting again keeps the same events") {
    val sample = history(answer("start", 0, DEFAULT), answer("a", 1), answer("b", 2, MAJOR), gradingDone("b", 3),
      answer("c", 4, TEMPORARY), hintStarted("c", 5), answer("d", 6), answer("e", 6), gradingDone("a", 7))
    val strategies = Seq(EventSyncStrategy.SYNC_EVERYTHING, EventSyncStrategy.SYNC_MAJOR, EventSyncStrategy.SYNC_LAST, EventSyncStrategy.KEEP_MINOR,
      EventSyncStrategy.KEEP_LAST_FIVE, EventSyncStrategy.KEEP_LAST_AND_MAJOR, EventSyncStrategy.KEEP_LAST,
      EventSyncStrategy.KEEP_LAST_MAJOR, EventSyncStrategy.Since(t(4)))
    strategies.foreach { strategy =>
      val once = sample.cleanWithStrategy(strategy)
      assertEquals(once.cleanWithStrategy(strategy), once, strategy.toString)
      assert(once.events.values.subsetOf(sample.events.values), strategy.toString)
    }
  }

  // Pinned, alike on the JVM and in the browser: devices derive the same default answer and must agree on its ID.
  test("a named event ID is a canonical UUID, the same for the same name on every platform") {
    assertEquals(EventId.named("essay_history\u0000sha256:ac8d").value, "8dabe394-e48b-8ffd-bec1-a3e209f653ec")
    assertNotEquals(EventId.named("essay_history\u0000sha256:ac8e"), EventId.named("essay_history\u0000sha256:ac8d"))
  }
}
