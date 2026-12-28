package it.evadid.workbook.control

import it.evadid.core.util.TestResults.orFail
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId

import it.evadid.workbook.abstractions.{ElementId, FeedbackRunningBehavior, InteractionFormat}
import it.evadid.workbook.model.*

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.abstractions.{FeedbackEntity, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.sync.{SyncConnection, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, AnswerEvent, FeedbackEndedEvent, FeedbackEvent, FeedbackRequestedEvent, InteractionEvent, SourcedFeedbackEvent}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.support.InMemorySyncDestination
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import it.evadid.workbook.sync.model.InteractionHistoryJson

/** Grading while answers change and other devices or the server record feedback events for the same history. */
class InteractionGradingConcurrencySpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val context = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student"))

  // A text exercise whose grader waits for the gate of each answer: "right" is correct, anything else incorrect.
  private type Text = TextInteractionFormat.type

  private final class GatedGrader(behavior: FeedbackRunningBehavior) extends WorkbookInteractionGrader[String, MessengerModel] {
    override val persistedName = "GatedTestGrader"
    val gates = State(Map.empty[String, Promise[Unit]])
    val graded = State(Vector.empty[String])

    def gate(answer: String): Promise[Unit] = gates.now().getOrElse(answer, {
      val created = Promise[Unit]();
      gates.update(_.updated(answer, created));
      created
    })

    override val key = "gated"
    override val importance = GradingImportance.REQUIRED_TEST
    override val runningBehavior = behavior
    override val gradingEntity = FeedbackEntity.TestEntity

    override protected def handleGrading(state: String, context: ExecutionContextInformation): Future[Assessment[MessengerModel]] = {
      graded.update(_ :+ state)
      gate(state).future.map(_ => Assessment(if state == "right" then Verdict.Correct else Verdict.Incorrect))
    }
  }

  private def textExercise(grader: GatedGrader) = new WorkbookInteractionElement[Text] {
    override val elementId = ElementId("gated-text")
    override val defaultValue = ""
    override lazy val childrenOfThisElement = List.empty[WorkbookElement]
    override val associatedFactory = TextInteraction.factory
    override val gradingElements = List(grader)
  }

  private def offline(interaction: WorkbookInteractionElement[?]): InteractionController = {
    val controller = InteractionController(State(InteractionInfo.empty(context)))
    controller.bind(InteractionScope(context, Seq(interaction), SyncConnection.offline))
    controller
  }

  /** What the history knows about the only grader's assessment of `answer`. */
  private def status[F <: InteractionFormat](answers: InteractionController,
      interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F]): GradingResult[?, ?] =
    answers.currentHistory(interaction).gradingForState(interaction.gradingElements, answer).testsWithResults.head

  private def gradingStarts(history: InteractionHistory[?]): Int = history.gradingEvents.count(_.isInstanceOf[FeedbackRequestedEvent[?]])

  // A choice exercise graded only on request; its histories cross a destination.
  private def id(name: String) = LanguageMapContentId(s"test/$name")

  private val choice = WorkbookContentChoiceInteraction(ElementId("choice"), ChoiceConfig(id("prompt"), Some(false), FeedbackRunningBehavior.RUN_ONLY_MANUALLY),
    (0 to 1).map(i => ChoiceOptionWorkbookContent(WorkbookContent(id(s"option$i")),
      Some(GradingForChoice(if i == 0 then Verdict.Correct else Verdict.Incorrect, id(s"feedback$i"))))))
  private val right = choice.select(choice.defaultValue, 0, true)
  private val wrong = choice.select(choice.defaultValue, 1, true)
  private val grader = choice.gradingElements.head
  private type Choice = choice.interactionFormat.type

  private def remote(events: InteractionEvent[Choice]*): InteractionHistory[Choice] =
    events.foldLeft(InteractionHistory.empty[Choice](choice.interactionFormat))(_.addEvent(_))

  private def ref(state: InteractionFormat.State[Choice]) =
    InteractionFormat.referenceOf[Choice](choice.interactionFormat, state)

  /** Whether a feedback event of `answers`' text exercise refers to `answer`. */
  private def about(event: InteractionEvent[Text], answer: String) = event match {
    case feedback: FeedbackEvent[Text] =>
      feedback.state == InteractionFormat.referenceOf[Text](TextInteractionFormat, answer)
    case answerEvent: AnswerEvent[Text] => answerEvent.newState == answer
  }

  test("an answer changed while the previous answer is graded keeps each result with its own answer") {
    val grader = GatedGrader(FeedbackRunningBehavior.RUN_ALWAYS)
    val exercise = textExercise(grader)
    val answers = offline(exercise)
    answers.setStateFromUserInteraction(exercise, "wrong", MAJOR)
    answers.setStateFromUserInteraction(exercise, "right", MAJOR, Instant.now().plusSeconds(1))
    assertEquals(grader.graded.now(), Vector("wrong", "right"), "each answer starts its own automatic grading")
    assertEquals(status(answers, exercise, "right").pending, true)
    val earlier = answers.feedback(exercise).getOrCalculateGrading(false, "wrong")
    grader.gate("right").success(())
    grader.gate("wrong").success(())
    answers.feedback(exercise).getOrCalculateGrading().zip(earlier).map { (current, _) =>
      assertEquals(current.state, "right")
      assertEquals(status(answers, exercise, "right").verdict, Some(Verdict.Correct))
      assertEquals(status(answers, exercise, "wrong").verdict, Some(Verdict.Incorrect), "the late result belongs to the earlier answer")
      assertEquals(answers.currentValue(exercise), "right")
    }
  }

  test("automatic grading follows answer changes the graders run for, not feedback events") {
    val grader = GatedGrader(FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR)
    val exercise = textExercise(grader)
    val answers = offline(exercise)
    // All at the same time, as Scala.js's millisecond clock may record them: the more important answer is the latest.
    val at = Instant.now()
    answers.setStateFromUserInteraction(exercise, "typing", UpdateImportance.TEMPORARY, at)
    assertEquals(grader.graded.now(), Vector.empty, "a temporary answer is not graded automatically")
    answers.setStateFromUserInteraction(exercise, "wrong", UpdateImportance.MINOR, at)
    grader.gate("wrong").success(())
    answers.feedback(exercise).getOrCalculateGrading().map { _ =>
      answers.updateHistory(exercise)(identity)
      answers.setStateFromUserInteraction(exercise, "wrong", UpdateImportance.MAJOR, at)
      assertEquals(grader.graded.now(), Vector("wrong"), "grading events and a new importance of the same answer start nothing")
      assert(answers.currentHistory(exercise).answerEvents.forall(_.newState != "typing"), "the superseded temporary answer is gone")
      assert(answers.currentHistory(exercise).gradingEvents.forall(about(_, "wrong")))
    }
  }

  test("going back and forth in the history reuses the feedback of the restored answers instead of grading again") {
    val grader = GatedGrader(FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR)
    val exercise = textExercise(grader)
    val answers = offline(exercise)
    val start = Instant.now()
    Seq("wrong", "right").foreach(grader.gate(_).success(()))
    answers.setStateFromUserInteraction(exercise, "wrong", UpdateImportance.MINOR, start)
    answers.feedback(exercise).getOrCalculateGrading().flatMap { _ =>
      answers.setStateFromUserInteraction(exercise, "right", UpdateImportance.MINOR, start.plusSeconds(1))
      answers.feedback(exercise).getOrCalculateGrading()
    }.flatMap { _ =>
      val started = gradingStarts(answers.currentHistory(exercise))
      answers.navigate(exercise, _.back, start.plusSeconds(2))
      answers.navigate(exercise, _.latest, start.plusSeconds(3))
      answers.navigate(exercise, _.back, start.plusSeconds(4))
      answers.feedback(exercise).getOrCalculateGrading().map { graded =>
        assertEquals(answers.currentValue(exercise), "wrong")
        assertEquals(grader.graded.now(), Vector("wrong", "right"), "each answer is graded once")
        assertEquals(gradingStarts(answers.currentHistory(exercise)), started)
        assertEquals(graded.testsWithResults.map(_.verdict), Set[Option[Verdict]](Some(Verdict.Incorrect)), "the restored answer keeps its result")
      }
    }
  }

  test("a superseded temporary answer takes its pending feedback events with it") {
    val grader = GatedGrader(FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val exercise = textExercise(grader)
    val answers = offline(exercise)
    answers.setStateFromUserInteraction(exercise, "draft", UpdateImportance.TEMPORARY)
    val pending = answers.feedback(exercise).getOrCalculateGrading(forceGrading = true)
    assert(answers.currentHistory(exercise).gradingEvents.exists(about(_, "draft")))
    answers.setStateFromUserInteraction(exercise, "right", MAJOR, Instant.now().plusSeconds(1))
    grader.gate("draft").success(())
    pending.map { _ =>
      assert(answers.currentHistory(exercise).events.values.forall(!about(_, "draft")),
        "neither the start nor the late completion of the superseded draft is kept")
    }
  }

  test("a remote completion merged while the local grading is pending keeps the latest result") {
    val grader = GatedGrader(FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val exercise = textExercise(grader)
    val answers = offline(exercise)
    answers.setStateFromUserInteraction(exercise, "right", MAJOR)
    val pending = answers.feedback(exercise).getOrCalculateGrading(forceGrading = true)
    val earlier = GradingResult.completed[String, MessengerModel](grader, "right", Assessment(Verdict.Incorrect), Instant.now().minusSeconds(5))
    answers.updateHistory(exercise)(_.mergeWith(InteractionHistory.empty[Text](TextInteractionFormat).addGrading(earlier)))
    assertEquals(answers.feedback(exercise).getCurrentStateOfGrading("right").testsWithResults.head.pending, true,
      "the newer local start is still running")
    grader.gate("right").success(())
    pending.map { result =>
      assertEquals(result.testsWithResults.head.verdict, Some(Verdict.Correct))
      assertEquals(status(answers, exercise, "right").verdict, Some(Verdict.Correct), "the local completion is newer than the merged one")
    }
  }

  test("a new answer submitted while the server records a grading start for the previous one is not shown as pending") {
    val store = InMemorySyncDestination()
    val now = Instant.now()
    store.seed(context, choice, remote(AnswerChangedEvent[Choice](wrong, now.minusSeconds(10), MAJOR),
      FeedbackRequestedEvent[Choice](InteractionFormat.gradingSource(choice.interactionFormat, grader.reference), ref(wrong), now.minusSeconds(5))))
    val answers = store.controllerFor(context, choice)
    answers.setStateFromUserInteraction(choice, right, MAJOR)
    answers.sync.fetch(choice, forceFlush = true).flatMap { _ =>
      assertEquals(answers.currentValue(choice), right, "the newer local answer stays current")
      assertEquals(status(answers, choice, wrong).pending, true, "the server's start belongs to the previous answer")
      assertEquals(status(answers, choice, right).state, FeedbackState.NotRequested)
      answers.feedback(choice).getOrCalculateGrading(forceGrading = true)
    }.map { graded =>
      assertEquals(graded.state, right)
      assertEquals(status(answers, choice, right).verdict, Some(Verdict.Correct))
      assertEquals(status(answers, choice, wrong).pending, true, "no grading runs for an answer that is not current")
    }
  }

  test("a grading start read for the current answer shows as pending until a request grades it here") {
    val store = InMemorySyncDestination()
    val now = Instant.now()
    store.seed(context, choice, remote(AnswerChangedEvent[Choice](wrong, now.minusSeconds(10), MAJOR),
      FeedbackRequestedEvent[Choice](InteractionFormat.gradingSource(choice.interactionFormat, grader.reference), ref(wrong), now.minusSeconds(5))))
    val answers = store.controllerFor(context, choice)
    answers.sync.fetch(choice, forceFlush = true).flatMap { _ =>
      assertEquals(answers.currentValue(choice), wrong)
      assertEquals(answers.feedback(choice).getCurrentStateOfGrading(wrong).testsWithResults.head.pending, true)
      answers.feedback(choice).getOrCalculateGrading(forceGrading = true)
    }.flatMap { graded =>
      assertEquals(graded.testsWithResults.head.verdict, Some(Verdict.Incorrect))
      assertEquals(status(answers, choice, wrong).verdict, Some(Verdict.Incorrect), "the local completion is newer than the remote start")
      answers.sync.store(choice, forceFlush = true)
    }.map { _ =>
      val stored = InteractionHistoryJson.deserialize(store.values.now().values.head).typedAs(choice.interactionFormat).orFail
      assertEquals(stored.gradingForState(choice.gradingElements, wrong).testsWithResults.head.verdict, Some(Verdict.Incorrect),
        "the destination receives the completion")
    }
  }

  test("a completed grading read from another device is reused instead of grading again") {
    val store = InMemorySyncDestination()
    val now = Instant.now()
    val completed = FeedbackRecord(InteractionFormat.gradingSource(choice.interactionFormat, grader.reference), ref(right),
      FeedbackOutcome.Completed(Assessment[InteractionFormat.Grading[Choice]](Verdict.Correct)), now.minusSeconds(5))
    store.seed(context, choice, remote(AnswerChangedEvent[Choice](right, now.minusSeconds(10), MAJOR), FeedbackEndedEvent[Choice](completed)))
    val answers = store.controllerFor(context, choice)
    answers.sync.fetch(choice, forceFlush = true).flatMap(_ => answers.feedback(choice).getOrCalculateGrading(forceGrading = true)).map { graded =>
      assertEquals(graded.testsWithResults.head.verdict, Some(Verdict.Correct))
      assertEquals(gradingStarts(answers.currentHistory(choice)), 0, "no local grading started")
    }
  }

  test("a grading completing after the user's session was replaced is dropped, also for the same answer") {
    val grader = GatedGrader(FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
    val exercise = textExercise(grader)
    val answers = offline(exercise)
    answers.setStateFromUserInteraction(exercise, "right", MAJOR)
    val pending = answers.feedback(exercise).getOrCalculateGrading(forceGrading = true)
    answers.bind(InteractionScope(context.copy(userId = UserId("next")), Seq(exercise), SyncConnection.offline))
    answers.setStateFromUserInteraction(exercise, "right", MAJOR)
    grader.gate("right").success(())
    pending.map { _ =>
      assertEquals(status(answers, exercise, "right").state, FeedbackState.NotRequested, "the next user's identical answer is not graded by the previous run")
      assert(answers.currentHistory(exercise).gradingEvents.isEmpty)
    }
  }
}
