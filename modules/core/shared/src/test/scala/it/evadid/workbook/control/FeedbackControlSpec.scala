package it.evadid.workbook.control

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.{ElementId, FeedbackRunningBehavior}
import it.evadid.workbook.history.InteractionHistory

import it.evadid.workbook.model.InteractionScope

import it.evadid.workbook.support.OfflineController
import it.evadid.workbook.sync.SyncConnection
import it.evadid.workbook.sync.UsageContext
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, Hint, HintRequest, ScaffoldingEvidence, WorkbookInteractionScaffolder}
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackState}
import it.evadid.workbook.abstractions.{FeedbackEntity, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future, Promise}
import it.evadid.workbook.history.events.{FeedbackEndedEvent, FeedbackRequestedEvent}
import java.util.UUID
import java.time.{Instant, LocalDateTime, ZoneOffset}

class FeedbackControlSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val context = TestExecutionContext()
  private val time = LocalDateTime.of(2026, 11, 7, 0, 0).toInstant(ZoneOffset.UTC)

  private class CountingGrader(status: Verdict = Verdict.Correct, failFirst: Boolean = false,
      synchronous: Boolean = false, gate: Option[Promise[Unit]] = None, retryGate: Option[Promise[Unit]] = None,
      behavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ALWAYS) extends WorkbookInteractionGrader[String, MessengerModel] {
    override val key = UUID.randomUUID().toString
    override val persistedName = "CountingTestGrader"
    val calls = State(0)
    override val importance = GradingImportance.REQUIRED_TEST
    override val runningBehavior = behavior
    override val gradingEntity = FeedbackEntity.TestEntity

    override protected def handleGrading(state: String, context: ExecutionContextInformation): Future[Assessment[MessengerModel]] = {
      calls.update(_ + 1)
      val first = calls.now() == 1
      if first && failFirst && synchronous then throw IllegalStateException("temporary outage")
      (if first then gate else retryGate).map(_.future).getOrElse(Future.unit).flatMap { _ =>
        if first && failFirst then Future.failed(IllegalStateException("temporary outage"))
        else Future.successful(Assessment(status))
      }
    }
  }

  /** A hint of the test scaffolder with `text` in every language. */
  private def hintOf(text: String) = Hint[AdditionalInfoLlmScaffolding](LanguageMap.universalMap[HumanLanguage](text), FeedbackEntity.TestEntity, None)

  /** Every counting scaffolder is the same scaffolder: their hints are recorded under one reference. */
  private lazy val tutor = CountingScaffolder(_ => Future.never).reference

  private lazy val hintSource = InteractionFormat.hintSource(TextInteractionFormat, tutor)

  private class CountingScaffolder(reply: String => Future[Hint[AdditionalInfoLlmScaffolding]], override val answersQuestions: Boolean = false,
      identity: String = "tutor")
    extends WorkbookInteractionScaffolder[String, MessengerModel, AdditionalInfoLlmScaffolding] {
    val calls = State(0)
    /** The request and the task's earlier hints of each call. */
    val asked = State(Vector.empty[(HintRequest, Seq[HintRequest])])
    override val scaffoldingEntity = FeedbackEntity.TestEntity
    override val persistedName = "CountingScaffolder"
    override protected def identityContent: ujson.Value = ujson.Obj("type" -> persistedName, "identity" -> identity)

    override def handleFeedbackGeneration(state: String, request: HintRequest, evidence: ScaffoldingEvidence.Reader[String, MessengerModel, AdditionalInfoLlmScaffolding],
        context: ExecutionContextInformation): Future[Hint[AdditionalInfoLlmScaffolding]] = {
      calls.update(_ + 1)
      asked.update(_ :+ (request, evidence().hints.flatMap(_.outcome.arrived).map(_.request)))
      reply(state)
    }
  }

  private def element(id: String, graders: List[WorkbookInteractionGrader[String, MessengerModel]],
      scaffolders: List[WorkbookInteractionScaffolder[String, MessengerModel, AdditionalInfoLlmScaffolding]]) =
    Exercise(new WorkbookInteractionElement[TextInteractionFormat.type] {
      override val elementId = ElementId(id)
      override val defaultValue = "answer"
      override lazy val childrenOfThisElement = List.empty[WorkbookElement]
      override val associatedFactory = TextInteraction.factory
      override val gradingElements = graders
      override val scaffoldingElements = scaffolders
    })

  /** An exercise with its answers in an offline controller of its own that executes feedback with `context`. */
  private final case class Exercise(interaction: WorkbookInteractionElement[TextInteractionFormat.type]) {
    val controller: InteractionController = OfflineController.of(context, interaction)

    def control: FeedbackControl[TextInteractionFormat.type] = controller.feedback(interaction)
  }

  private def variable(graders: List[WorkbookInteractionGrader[String, MessengerModel]]) = element("retry-tests", graders, Nil)

  private def hintVariable(scaffolder: WorkbookInteractionScaffolder[String, MessengerModel, AdditionalInfoLlmScaffolding]) =
    element("hint-cache-tests", Nil, List(scaffolder))

  private def feedbackIn(result: GradingResult[String, MessengerModel], language: HumanLanguage): Option[String] =
    result.feedbackInformation.collect { case WorkbookContent.LanguageMapBasedContent(map) => map }.flatMap(_.contentIn(language).map(_.asString))

  for synchronous <- List(true, false) do
    test(s"retry a cached execution error without repeating completed assessments (synchronous=$synchronous)") {
      val failed = new CountingGrader(failFirst = true, synchronous = synchronous)
      val correct = new CountingGrader()
      val incorrect = new CountingGrader(Verdict.Incorrect)
      val value = variable(List(failed, correct, incorrect))
      value.control.getOrCalculateGrading(forceGrading = true).flatMap { first =>
        assert(first.graderResultMap(failed).failure.nonEmpty)
        value.control.getOrCalculateGrading(forceGrading = true)
      }.flatMap { second =>
        assertEquals(second.graderResultMap(failed).verdict, Some(Verdict.Correct))
        assertEquals(second.graderResultMap(incorrect).verdict, Some(Verdict.Incorrect))
        value.control.getOrCalculateGrading(forceGrading = true)
      }.map { _ =>
        assertEquals(failed.calls.now(), 2)
        assertEquals(correct.calls.now(), 1)
        assertEquals(incorrect.calls.now(), 1)
      }
    }

  test("a request for some graders grades only those and keeps the others' results") {
    val stage = new CountingGrader(behavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val later = new CountingGrader(behavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val value = variable(List(stage, later))
    value.control.getOrCalculateGradingOf(Seq(stage), forceGrading = true).flatMap { graded =>
      assertEquals(graded.graderResultMap(stage).verdict, Some(Verdict.Correct))
      assertEquals(graded.graderResultMap(later).state, FeedbackState.NotRequested)
      value.control.getOrCalculateGrading(forceGrading = true)
    }.map { all =>
      assertEquals(all.graderResultMap(later).verdict, Some(Verdict.Correct))
      assertEquals((stage.calls.now(), later.calls.now()), (1, 1))
    }
  }

  test("unrequested grading follows each grader's behaviour for the answer's importance; a request always grades") {
    val onEveryChange = new CountingGrader()
    val onMinor = new CountingGrader(behavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR)
    val manual = new CountingGrader(behavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val value = variable(List(onEveryChange, onMinor, manual))

    def statuses(graded: GradedState[String, MessengerModel]) =
      List(onEveryChange, onMinor, manual).map(grader => graded.graderResultMap(grader).isCorrect)

    value.controller.setStateFromUserInteraction(value.interaction, "half-typed", UpdateImportance.TEMPORARY)
    value.control.getOrCalculateGrading().flatMap { temporary =>
      assertEquals(statuses(temporary), List(true, false, false))
      value.controller.setStateFromUserInteraction(value.interaction, "finished word", UpdateImportance.MINOR)
      value.control.getOrCalculateGrading()
    }.flatMap { minor =>
      assertEquals(statuses(minor), List(true, true, false))
      value.controller.setStateFromUserInteraction(value.interaction, "half-typed again", UpdateImportance.TEMPORARY)
      // A request joins a pending automatic grading; requesting afterwards grades the skipped graders.
      value.control.getOrCalculateGrading().flatMap(_ => value.control.getOrCalculateGrading(forceGrading = true))
    }.map(requested => assertEquals(statuses(requested), List(true, true, true)))
  }

  test("concurrent requests share the pending attempt, including a retry") {
    val gate = Promise[Unit]()
    val retryGate = Promise[Unit]()
    val grader = new CountingGrader(failFirst = true, gate = Some(gate), retryGate = Some(retryGate))
    val value = variable(List(grader))
    val first = value.control.getOrCalculateGrading(forceGrading = true)
    val joined = value.control.getOrCalculateGrading(forceGrading = true)
    assertEquals(grader.calls.now(), 1)
    gate.success(())
    first.flatMap { _ =>
      val retry = value.control.getOrCalculateGrading(forceGrading = true)
      val joinedRetry = value.control.getOrCalculateGrading(forceGrading = true)
      retryGate.success(())
      retry.map(_ => assertEquals(grader.calls.now(), 2))
    }
  }

  test("explicit retries execute errors and unrequested graders while retaining completed assessments") {
    val failed = new CountingGrader()
    val missing = new CountingGrader()
    val incorrect = new CountingGrader(Verdict.Incorrect)
    val value = variable(List(failed, missing, incorrect))
    value.controller.updateHistory(value.interaction)(_.addGradings(List(
      GradingResult.failed(failed, "answer", FeedbackFailure(FailureCause.Internal, "old failure")),
      GradingResult.notRequested(missing, "answer"),
      GradingResult.completed(incorrect, "answer", Assessment(Verdict.Incorrect)))))
    OfflineController.checked(value.control).map { result =>
      assertEquals(result.testsWithResults.size, 3)
      assertEquals(failed.calls.now(), 1)
      assertEquals(missing.calls.now(), 1)
      assertEquals(incorrect.calls.now(), 0)
    }
  }

  test("a forced request retries an error and grades a missing grader in one attempt") {
    val failed = new CountingGrader(failFirst = true)
    val manual = new CountingGrader(behavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val value = variable(List(failed, manual))
    value.control.getOrCalculateGrading().flatMap { automatic =>
      assert(automatic.graderResultMap(failed).failure.nonEmpty)
      assertEquals(automatic.graderResultMap(manual).state, FeedbackState.NotRequested)
      value.control.getOrCalculateGrading(forceGrading = true)
    }.map { requested =>
      assertEquals(requested.graderResultMap(failed).verdict, Some(Verdict.Correct))
      assertEquals(requested.graderResultMap(manual).verdict, Some(Verdict.Correct))
      assertEquals((failed.calls.now(), manual.calls.now()), (2, 1))
    }
  }

  test("a forced request joins a grader's pending automatic grading and runs the graders that did not run") {
    val gate = Promise[Unit]()
    val automatic = new CountingGrader(gate = Some(gate))
    val manual = new CountingGrader() {
      override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
    }
    val value = variable(List(automatic, manual))
    val first = value.control.getOrCalculateGrading()
    val joined = value.control.getOrCalculateGrading(forceGrading = true)
    gate.success(())
    first.zip(joined).map { (original, forced) =>
      assertEquals(forced.graderResultMap(automatic), original.graderResultMap(automatic))
      assertEquals(original.graderResultMap(manual).state, FeedbackState.NotRequested)
      assertEquals(forced.graderResultMap(manual).verdict, Some(Verdict.Correct))
      assertEquals((automatic.calls.now(), manual.calls.now()), (1, 1))
    }
  }

  test("a successful retry replaces an error even when both attempts have the same clock timestamp") {
    val grader = new CountingGrader() {
      override protected def handleGrading(state: String, context: ExecutionContextInformation): Future[Assessment[MessengerModel]] = {
        calls.update(_ + 1)
        if calls.now() == 1 then Future.failed(SerializedException("outage")) else Future.successful(Assessment(Verdict.Correct))
      }
    }
    val value = variable(List(grader))
    value.control.getOrCalculateGrading(forceGrading = true).flatMap(_ => value.control.getOrCalculateGrading(forceGrading = true)).map { result =>
      assertEquals(result.graderResultMap(grader).verdict, Some(Verdict.Correct))
      assertEquals(grader.calls.now(), 2)
    }
  }

  test("batch history insertion selects the newest result of each grader regardless of input order") {
    val first = new CountingGrader()
    val second = new CountingGrader()
    val old = GradingResult.completed[String, MessengerModel](first, "answer", Assessment(Verdict.Incorrect), time)
    val current = GradingResult.completed[String, MessengerModel](first, "answer", Assessment(Verdict.Correct), time.plusSeconds(1))
    val other = GradingResult.completed[String, MessengerModel](second, "answer", Assessment(Verdict.Incorrect), time)
    List(old, current, other).permutations.foreach { results =>
      val saved = InteractionHistory.empty(TextInteractionFormat).addGradings(results)
        .gradingForState(List(first, second), "answer")
      assertEquals(saved.graderResultMap, Map[WorkbookInteractionGrader[String, MessengerModel], GradingResult[String, MessengerModel]](first -> current, second -> other))
    }
  }

  test("language changes preserve an in-flight hint and reuse its completed feedback") {
    val language = State[HumanLanguage](German)
    val pending = Promise[Hint[AdditionalInfoLlmScaffolding]]()
    val scaffolder = CountingScaffolder(_ => pending.future)
    val value = hintVariable(scaffolder)
    val first = value.control.getOrCalculateScaffolding(tutor)
    language.set(English)
    val second = value.control.getOrCalculateScaffolding(tutor)
    assertEquals(scaffolder.calls.now(), 1)
    val original = Hint[AdditionalInfoLlmScaffolding](LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Ein Hinweis")), FeedbackEntity.TestEntity, None)
    pending.success(original)
    first.zip(second).flatMap { (a, b) =>
      assertEquals(a.outcome, FeedbackOutcome.Completed(original))
      assertEquals(b, a)
      assertEquals(value.controller.currentHistory(value.interaction).recordedHint(tutor, "answer"), Some(a))
      value.control.getOrCalculateScaffolding(tutor).map { cached =>
        assertEquals(cached, a)
        assertEquals(scaffolder.calls.now(), 1)
      }
    }
  }

  test("a newer hint takes the languages it lacks from an earlier one") {
    def hint(texts: Map[HumanLanguage, String], at: Instant) = FeedbackRecord(hintSource,
      InteractionFormat.referenceOf(TextInteractionFormat, "answer"),
      FeedbackOutcome.Completed(Hint[AdditionalInfoLlmScaffolding](LanguageMap.mapBasedLanguageMap(texts), FeedbackEntity.TestEntity, None)), at)

    val history = InteractionHistory.empty(TextInteractionFormat)
      .addFeedback(hint(Map(German -> "Hinweis"), time)).addFeedback(hint(Map(English -> "Hint"), time.plusSeconds(1)))
    val text = history.recordedHint(tutor, "answer").flatMap(_.outcome.arrived).get.text
    assertEquals(text.contentIn(German).map(_.asString), Some("Hinweis"))
    assertEquals(text.contentIn(English).map(_.asString), Some("Hint"))
  }

  test("only an explicit hint request retries a failed hint and concurrent retries share the result") {
    val firstReply = Promise[Hint[AdditionalInfoLlmScaffolding]]()
    val retryReply = Promise[Hint[AdditionalInfoLlmScaffolding]]()
    val scaffolder = CountingScaffolder(_ => if firstReply.isCompleted then retryReply.future else firstReply.future)
    val value = hintVariable(scaffolder)
    val initial = value.control.getOrCalculateScaffolding(tutor)
    val hint = hintOf("A hint")
    firstReply.failure(SerializedException("outage"))
    for {
      failed <- initial
      cached <- value.control.getOrCalculateScaffolding(tutor)
      (first, second) <- {
        assert(failed.outcome.shouldRetry, failed.toString)
        assertEquals(cached, failed)
        assertEquals(scaffolder.calls.now(), 1)
        val retry = value.control.getOrCalculateScaffolding(tutor, retryErrors = true)
        val joined = value.control.getOrCalculateScaffolding(tutor, retryErrors = true)
        assertEquals(scaffolder.calls.now(), 2)
        retryReply.success(hint)
        retry.zip(joined)
      }
      saved <- value.control.getOrCalculateScaffolding(tutor, retryErrors = true)
    } yield {
      assertEquals(first.outcome, FeedbackOutcome.Completed(hint))
      assertEquals(List(second, saved), List(first, first))
      assertEquals(scaffolder.calls.now(), 2)
    }
  }

  test("reading feedback status never starts a load and exposes pending cache requests") {
    val gate = Promise[Unit]()
    val grader = new CountingGrader(gate = Some(gate))
    val graded = variable(List(grader))
    assertEquals(graded.control.getCurrentStateOfGrading("answer").graderResultMap(grader).state, FeedbackState.NotRequested)
    assertEquals(grader.calls.now(), 0)
    val grading = graded.control.getOrCalculateGrading(forceGrading = true)
    assertEquals(graded.control.getCurrentStateOfGrading("answer").graderResultMap(grader).pending, true)
    gate.success(())
    val reply = Promise[Hint[AdditionalInfoLlmScaffolding]]()
    val scaffolder = CountingScaffolder(_ => reply.future)
    val hinted = hintVariable(scaffolder)
    assertEquals(hinted.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.NotRequested)
    assertEquals(scaffolder.calls.now(), 0)
    val hint = hinted.control.getOrCalculateScaffolding(tutor)
    assert(hinted.control.getCurrentStateOfScaffolding(tutor, "answer").isInstanceOf[FeedbackState.Requested[?]])
    reply.success(hintOf("A hint"))
    grading.zip(hint).map { _ =>
      assertEquals(grader.calls.now(), 1)
      assertEquals(scaffolder.calls.now(), 1)
    }
  }

  test("results computed in the session are reused and recorded again where the history lost them") {
    val grader = new CountingGrader()
    val value = variable(List(grader))
    val scaffolder = CountingScaffolder(_ => Future.successful(hintOf("Cached hint")))
    val hinted = hintVariable(scaffolder)
    value.control.getOrCalculateGrading(forceGrading = true).zip(hinted.control.getOrCalculateScaffolding(tutor)).flatMap { expected =>
      value.controller.updateHistory(value.interaction)(history => InteractionHistory.empty(history.format))
      hinted.controller.updateHistory(hinted.interaction)(history => InteractionHistory.empty(history.format))
      assert(value.control.getCurrentStateOfGrading("answer").testsWithResults.forall(_.state == FeedbackState.NotRequested),
        "the status is the recorded one")
      assertEquals(hinted.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.NotRequested)
      value.control.getOrCalculateGrading(forceGrading = true).zip(hinted.control.getOrCalculateScaffolding(tutor)).map { reused =>
        assertEquals(reused, expected)
        assertEquals(grader.calls.now(), 1)
        assertEquals(scaffolder.calls.now(), 1)
        assertEquals(value.control.getCurrentStateOfGrading("answer"), expected._1)
        assertEquals(hinted.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.Ended(expected._2.outcome, expected._2.time))
      }
    }
  }

  test("every question is asked anew with the task's earlier hints, while the hint on an unchanged answer is reused") {
    val scaffolder = CountingScaffolder(state => Future.successful(hintOf(s"reply to $state")), answersQuestions = true)
    val value = hintVariable(scaffolder)
    val why = HintRequest.Question("Warum?")
    for {
      hint <- value.control.getOrCalculateScaffolding(tutor)
      first <- value.control.getOrCalculateScaffolding(tutor, request = why)
      again <- value.control.getOrCalculateScaffolding(tutor, request = why)
      reused <- value.control.getOrCalculateScaffolding(tutor)
    } yield {
      assertEquals(Seq(hint, first, again).flatMap(_.outcome.arrived).map(_.request), Seq(HintRequest.OfAnswer, why, why))
      assertEquals(reused, hint)
      assertEquals(scaffolder.asked.now(), Vector(
        HintRequest.OfAnswer -> Nil, why -> Seq(HintRequest.OfAnswer), why -> Seq(HintRequest.OfAnswer, why)))
      val history = value.controller.currentHistory(value.interaction)
      assertEquals(history.taskHints.size, 3)
      assertEquals(history.recordedHint(tutor, "answer"), Some(hint), "questions are no hint on the answer")
    }
  }

  test("a scaffolder that answers no questions is asked only for hints on the answer") {
    val scaffolder = CountingScaffolder(_ => Future.successful(hintOf("hint")))
    hintVariable(scaffolder).control.getOrCalculateScaffolding(tutor, request = HintRequest.Question("Warum?")).failed.map { _ =>
      assertEquals(scaffolder.calls.now(), 0)
    }
  }

  test("an answer a hint was written for is kept when later answers make it obsolete") {
    val scaffolder = CountingScaffolder(_ => Future.successful(hintOf("hint")))
    val value = hintVariable(scaffolder)
    value.controller.setStateFromUserInteraction(value.interaction, "typed", UpdateImportance.TEMPORARY)
    value.control.getOrCalculateScaffolding(tutor).map { hint =>
      value.controller.setStateFromUserInteraction(value.interaction, "typed more", UpdateImportance.TEMPORARY)
      value.controller.setStateFromUserInteraction(value.interaction, "finished", UpdateImportance.MAJOR)
      val history = value.controller.currentHistory(value.interaction)
      assertEquals(history.taskHints, Seq(hint))
      assert(history.answerEvents.exists(_.newState == "typed"), history.answerEvents.map(_.newState))
      assert(!history.answerEvents.exists(_.newState == "typed more"), "answers without hints are cleaned up as before")
    }
  }

  test("an interaction with no graders has an empty completed result") {
    variable(Nil).control.getOrCalculateGrading(forceGrading = true).map(result => assertEquals(result.testsWithResults, Set.empty))
  }

  test("scaffolders of one task write their hints side by side, each reading the other's") {
    val cards = CountingScaffolder(_ => Future.successful(hintOf("card")), identity = "cards")
    val llm = CountingScaffolder(_ => Future.successful(hintOf("llm")))
    val value = element("two-scaffolders", Nil, List(cards, llm))
    for {
      card <- value.control.getOrCalculateScaffolding(cards.reference)
      written <- value.control.getOrCalculateScaffolding(llm.reference)
      again <- value.control.getOrCalculateScaffolding(cards.reference)
    } yield {
      val history = value.controller.currentHistory(value.interaction)
      assertEquals(again, card, "each scaffolder reuses its own hint on the answer")
      assertEquals((cards.calls.now(), llm.calls.now()), (1, 1))
      assertEquals(history.recordedHint(cards.reference, "answer").flatMap(_.outcome.arrived).flatMap(_.text.contentIn(German))
        .map(_.asString), Some("card"))
      assertEquals(history.recordedHint(llm.reference, "answer"), Some(written))
      assertEquals(history.taskHints, Seq(card, written))
      assertEquals(llm.asked.now(), Vector((HintRequest.OfAnswer, Seq(HintRequest.OfAnswer))), "the task's hints include the other scaffolder's")
    }
  }

  test("received scaffolding lifecycle events expose pending and completed states without executing feedback") {
    type F = TextInteractionFormat.type
    val value = variable(Nil)
    val timestamp = LocalDateTime.of(2026, 11, 17, 12, 0).toInstant(ZoneOffset.UTC)
    val entity = FeedbackEntity.LlmEntity

    val source = hintSource

    value.controller.updateHistory(value.interaction)(_.addFeedbackRequest(source, "answer", timestamp))
    assertEquals(value.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.Requested(timestamp))
    val completed = FeedbackOutcome.Completed(Hint[AdditionalInfoLlmScaffolding](LanguageMap.universalMap("Hint"), entity, None))
    value.controller.updateHistory(value.interaction)(_.addFeedback(FeedbackRecord(source,
      InteractionFormat.referenceOf(TextInteractionFormat, "answer"), completed, timestamp)))
    assertEquals(value.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.Ended(completed, timestamp))
    value.controller.updateHistory(value.interaction)(_.addFeedbackRequest(source, "answer", timestamp.plusNanos(1)))
    assertEquals(value.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.Requested(timestamp.plusNanos(1)))
  }
  private val nextUser = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("next user"))

  /** A new session of the same interactions, as after a user change. */
  private def rebind(value: Exercise): Unit =
    value.controller.bind(InteractionScope(nextUser, value.controller.info.interactions, SyncConnection.offline))

  test("a replaced session drops pending hints and starts with empty feedback caches") {
    val gate = Promise[Unit]()
    val scaffolder = CountingScaffolder(_ => gate.future.map(_ => hintOf("private hint")))
    val value = hintVariable(scaffolder)
    val pending = value.control.getOrCalculateScaffolding(tutor)
    val retired = value.controller.bind(InteractionScope(nextUser, value.controller.info.interactions, SyncConnection.offline))
    value.controller.setStateFromUserInteraction(value.interaction, "answer", UpdateImportance.MAJOR)
    gate.success(())
    pending.flatMap { _ =>
      assert(value.controller.currentHistory(value.interaction).sourcedEvents.isEmpty)
      assert(retired.historyOf(value.interaction).sourcedEvents.forall(_.isInstanceOf[FeedbackRequestedEvent[?]]), "dropped, not recorded late")
      assertEquals(value.control.getCurrentStateOfScaffolding(tutor, "answer"), FeedbackState.NotRequested)
      value.control.getOrCalculateScaffolding(tutor)
    }.map(_ => assertEquals(scaffolder.calls.now(), 2))
  }

  test("reconnecting the session with new credentials keeps its pending feedback") {
    val gate = Promise[Unit]()
    val value = variable(List(new CountingGrader(gate = Some(gate))))
    val pending = value.control.getOrCalculateGrading(forceGrading = true)
    value.controller.connect(SyncConnection.offline.copy(execution = TestExecutionContext()))
    gate.success(())
    pending.map(_ => assert(value.controller.currentHistory(value.interaction).gradingRecords.nonEmpty))
  }

}
