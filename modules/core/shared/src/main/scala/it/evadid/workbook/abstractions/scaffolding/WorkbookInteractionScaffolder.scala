package it.evadid.workbook.abstractions.scaffolding

import it.evadid.workbook.abstractions.grading.GradingResult
import it.evadid.workbook.abstractions.feedback.FeedbackRecord
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.ExecutionContextInformation

import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import it.evadid.workbook.interactions.gpt.LlmChatScaffolder
import it.evadid.workbook.interactions.gpt.chat.{ChatEntry, TaskChat}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.workbook.interactions.programming.feedbackdemo.DemoTutorScaffolder
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingHintScaffolder

import scala.concurrent.Future
import scala.reflect.ClassTag
import scala.util.control.NonFatal

import it.evadid.workbook.abstractions.*

/** What the history recorded that a hint reads: the latest answer, the results graded for the answer the hint is about,
  * the task's earlier hints, oldest first ([[it.evadid.workbook.history.InteractionHistory.taskHints]]), and the task's
  * chat ending with the answer the hint is about, in the learner's language ([[TaskChat.of]]).
  */
final case class ScaffoldingEvidence[T, GA, SA](latestAnswer: Option[InteractionState[T]], gradings: Seq[GradingResult[T, GA]],
    hints: Seq[FeedbackRecord[Hint[SA]]], chat: HumanLanguage => TaskChat = (_: HumanLanguage) => TaskChat(Nil))

object ScaffoldingEvidence {
  /** Reads the evidence of the current history; scaffolders read it again to notice changes during preparation. */
  type Reader[T, GA, SA] = () => ScaffoldingEvidence[T, GA, SA]

  def none[T, GA, SA]: Reader[T, GA, SA] = () => ScaffoldingEvidence(None, Nil, Nil)
}

/** Writes the hints of a task, each for what its request asks ([[HintRequest]]) with the answer current when it is asked;
  * a hint that cannot be written fails its future, its cause stated where it arose
  * ([[it.evadid.core.util.error.SerializedException.failed]]). A task may have several scaffolders; its hints are
  * recorded under the scaffolder that wrote them ([[reference]]), as results are under their grader.
  */
trait WorkbookInteractionScaffolder[T, GA, SA] {
  /** The stable name this scaffolder type is identified under, independent of its class name
    * ([[WorkbookInteractionScaffolder.registry]]).
    */
  def persistedName: String

  /** The scaffolder's type and parameters; two scaffolders of one type differ by their parameters. */
  protected def identityContent: ujson.Value = this match {
    case product: Product => ContentIdentity.typed(persistedName, product)
    case _ => throw IllegalArgumentException(s"$persistedName scaffolders need an explicit identityContent")
  }

  private lazy val contentKey: String = ContentIdentity.key(identityContent)

  /** How saved hints refer to this scaffolder: changed parameters make a new scaffolder, whose hints are its own. */
  final def reference: ScaffolderReference = ScaffolderReference(contentKey)

  /** [[handleFeedbackGeneration]], which fails its future instead of throwing. */
  def generateFeedbackSafe(state: T, request: HintRequest, evidence: ScaffoldingEvidence.Reader[T, GA, SA],
      contextInformation: ExecutionContextInformation): Future[Hint[SA]] =
    try handleFeedbackGeneration(state, request, evidence, contextInformation)
    catch {
      // A stack overflow from the student's program fails this hint, not the session; other fatal errors propagate.
      case err@(NonFatal(_) | _: StackOverflowError) => Future.failed(err)
    }

  /** Who writes the scaffolder's hints, their author ([[Hint.author]]). */
  def scaffoldingEntity: FeedbackEntity

  /** Whether it answers the learner's questions ([[HintRequest.Question]]); otherwise it is asked only for hints on the
    * answer.
    */
  def answersQuestions: Boolean = false

  /** How many hints it gives the task, the next one with each request on the answer ([[HintCardScaffolder]]); `None` for
    * a scaffolder whose hint is about the answer, which an unchanged answer reuses.
    */
  def hintSteps: Option[Int] = None

  /** What the task says for the LLM of a chat this scaffolder writes in ([[TaskChat.preface]]); none for a scaffolder
    * that is not an LLM's.
    */
  def chatPreface: Seq[ChatEntry] = Nil

  def handleFeedbackGeneration(currentState: T, request: HintRequest, evidence: ScaffoldingEvidence.Reader[T, GA, SA],
      contextInformation: ExecutionContextInformation): Future[Hint[SA]]
}

object WorkbookInteractionScaffolder {
  /** One scaffolder type under its persisted name. */
  final class Kind(val persistedName: String, val runtimeClass: Class[?]) extends Persisted

  def kind[S <: WorkbookInteractionScaffolder[?, ?, ?]](persistedName: String)(using tag: ClassTag[S]): Kind =
    Kind(persistedName, tag.runtimeClass)

  /** Every scaffolder type. */
  lazy val registry: PersistedNames[Kind] =
    PersistedNames(List(ProgrammingHintScaffolder.kind, DemoTutorScaffolder.kind, LlmChatScaffolder.kind, HintCardScaffolder.kind))
}
