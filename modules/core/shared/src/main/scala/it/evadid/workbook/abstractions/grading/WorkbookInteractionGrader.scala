package it.evadid.workbook.abstractions.grading

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.{CommandUsageGrader, ProgrammingPermissionsGrader, ProtectedFunctionsGrader}

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{FeedbackEntity, GraderReference}
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgramDataTestGrader, ProgrammingUnitTestGrader}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleCommandUsageGrader, ProgramStructureGrader}
import it.evadid.workbook.interactions.slideshow.SlideshowGrader
import it.evadid.workbook.interactions.basic.TextAnswerGrader
import it.evadid.workbook.interactions.blockchain.{HashCollisionGrader, HashPreimageGrader, MinedChainGrader, Sha256PrefixGrader}
import it.evadid.workbook.interactions.compression.CompressionChallengeGrader
import it.evadid.workbook.interactions.pixel.{PixelGuessingGrader, PixelTargetGrader}
import it.evadid.workbook.interactions.network.NetworkAccuracyGrader
import it.evadid.workbook.interactions.choice.ChoiceGrader
import it.evadid.workbook.interactions.reorderExercise.ReorderGrader
import it.evadid.workbook.interactions.table.TableCellGrader
import it.evadid.workbook.interactions.assignment.AssignmentGrader
import it.evadid.workbook.interactions.clustering.PointGroupsGrader
import it.evadid.workbook.interactions.imageMarks.ImageMarksGrader
import it.evadid.workbook.interactions.programming.findLine.FindLineGrader
import it.evadid.workbook.interactions.mailbox.{MailLinkCheckGrader, MailSortingGrader}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationReader, WorkbookInteractionAnnotator}
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import upickle.default.*

import scala.reflect.ClassTag

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal
import it.evadid.core.util.crypto.ContentIdentity

trait WorkbookInteractionGrader[T, GA] {
  /** The stable name this grader type is persisted and identified under, independent of its class name. */
  def persistedName: String

  /** The grader's persisted type and parameters; two graders of one type differ by their parameters. */
  protected def identityContent: ujson.Value = productIdentity

  /** [[identityContent]] without the parameters named `added` while they are empty collections: graders saved before
    * those parameters existed keep their identity, and so their saved checks.
    */
  protected final def identityWithoutEmpty(added: String*): ujson.Value = {
    val identity = productIdentity
    this match {
      case product: Product => product.productElementNames.zip(product.productIterator).foreach {
        case (name, value: IterableOnce[?]) if added.contains(name) && value.iterator.isEmpty => identity("parameters").obj.remove(name)
        case _ => ()
      }
      case _ => ()
    }
    identity
  }

  private def productIdentity: ujson.Value = this match {
    case product: Product => ContentIdentity.typed(persistedName, product)
    case _ => throw IllegalArgumentException(s"$persistedName graders need an explicit identityContent")
  }

  private lazy val contentKey: String = ContentIdentity.key(identityContent)

  def key: String = contentKey

  /** How saved feedback refers to this grader. */
  final def reference: GraderReference = GraderReference(key)

  given ec: ExecutionContext = ExecutionContext.global

  /** Two independent reasons to run: the caller requested grading (`forceGrading`, e.g. the user's check button),
    * or, unrequested, this grader's `runningBehavior` runs it automatically for an answer of `importance`. */
  def shouldRunGrader(forceGrading: Boolean, importance: UpdateImportance): Boolean =
    forceGrading || runningBehavior.runsAutomatically(importance)

  /** Assesses `state`; the future fails where the grader cannot ([[it.evadid.workbook.abstractions.feedback.FeedbackFailure.of]]
    * states why), also where it throws. `evidence` is what the grader reads besides the answer ([[GradingEvidence]]).
    * Without a reader of recorded annotations, the grader generates those it reads itself ([[annotators]]), unrecorded.
    * Whether it runs at all is the caller's ([[shouldRunGrader]]).
    */
  def gradeStateSafe(state: T, contextInformation: ExecutionContextInformation,
      evidence: GradingEvidence[T] = GradingEvidence.none[T]): Future[Assessment[GA]] =
    try {
      val readable = if evidence.annotations.nonEmpty || annotators.isEmpty then evidence
      else evidence.copy(annotations = Some(AnnotationReader.unrecorded(state, annotators, contextInformation)))
      handleGrading(state, readable, contextInformation)
    } catch {
      // A stack overflow from the student's program fails this answer, not the session; other fatal errors propagate.
      case err@(NonFatal(_) | _: StackOverflowError) => Future.failed(err)
    }

  /** [[gradeStateSafe]] as this grader's result for `state`, which never fails: its assessment, or why it gave none. */
  def resultFor(state: T, contextInformation: ExecutionContextInformation, evidence: GradingEvidence[T] = GradingEvidence.none[T]): Future[GradingResult[T, GA]] =
    gradeStateSafe(state, contextInformation, evidence).transform(outcome => scala.util.Success(GradingResult.of(this, state, outcome)))(using
      ExecutionContext.parasitic)

  protected def handleGrading(state: T, contextInformation: ExecutionContextInformation): Future[Assessment[GA]]

  /** Grades `state` with what `evidence` holds besides it: the answers its history recorded, which only graders that
    * read the history use ([[AnswersInHistoryGrader]]), and its annotations, which graders that read them ask for
    * ([[annotators]]).
    */
  protected def handleGrading(state: T, evidence: GradingEvidence[T], contextInformation: ExecutionContextInformation): Future[Assessment[GA]] =
    handleGrading(state, contextInformation)

  /** Whether the result depends on the answers recorded besides the graded one ([[AnswersInHistoryGrader]]): such a
    * result holds for the history it read, so a grading request grades again although a result is recorded
    * ([[it.evadid.workbook.control.FeedbackControl.getOrCalculateGrading]]).
    */
  def readsHistory: Boolean = false

  /** The annotators of the annotations this grader reads, e.g. a unit-test grader's test runs: an interaction holds them
    * beside its own ([[it.evadid.workbook.abstractions.WorkbookInteractionElement.annotators]]), so its session
    * records the annotations; grading outside a session generates them with these, unrecorded.
    */
  def annotators: Seq[WorkbookInteractionAnnotator[T, ?]] = Nil

  def importance: GradingImportance

  def runningBehavior: FeedbackRunningBehavior

  def gradingEntity: FeedbackEntity

}

object WorkbookInteractionGrader {

  /** The codec of one grader type, stored under its persisted name in `$type`. */
  final class Codec[G <: WorkbookInteractionGrader[?, ?]](val persistedName: String, val readWriter: ReadWriter[G], val runtimeClass: Class[?])
    extends Persisted

  def codec[G <: WorkbookInteractionGrader[?, ?]](persistedName: String)(using readWriter: ReadWriter[G], tag: ClassTag[G]): Codec[G] =
    Codec(persistedName, readWriter, tag.runtimeClass)

  /** Every grader type. */
  lazy val registry: PersistedNames[Codec[?]] = PersistedNames(List(CommandUsageGrader.codec, ProgrammingPermissionsGrader.codec,
    ProtectedFunctionsGrader.codec, ChoiceGrader.codec, ReorderGrader.codec, TableCellGrader.codec,
    SlideshowGrader.codec, RecreateShapeGrader.codec, TurtleCommandUsageGrader.codec, ProgramStructureGrader.codec,
    TextInputLlmGrader.codec, ProgrammingUnitTestGrader.codec, ProgramDataTestGrader.codec, AssignmentGrader.codec, ImageMarksGrader.codec, PointGroupsGrader.codec,
    MailSortingGrader.codec, MailLinkCheckGrader.codec, TextAnswerGrader.codec, FindLineGrader.codec, Sha256PrefixGrader.codec,
    HashCollisionGrader.codec, HashPreimageGrader.codec, MinedChainGrader.codec, PixelTargetGrader.codec, PixelGuessingGrader.codec, NetworkAccuracyGrader.codec, CompressionChallengeGrader.codec,
    RecreateWorldGrader.codec))

  /** Graders tagged with their persisted type in `$type`; one codec for all `T` and `A`, which are erased. */
  private lazy val graderReadWriter: ReadWriter[WorkbookInteractionGrader[Any, Any]] = {
    def readWriterOf(name: String): ReadWriter[WorkbookInteractionGrader[Any, Any]] =
      registry.read(name).readWriter.asInstanceOf[ReadWriter[WorkbookInteractionGrader[Any, Any]]]

    readwriter[ujson.Value].bimap[WorkbookInteractionGrader[Any, Any]](
      grader => {
        if !registry.read(grader.persistedName).runtimeClass.isInstance(grader) then
          throw SerializedException(s"Grader ${grader.persistedName} does not have the type registered under that name")
        val json = writeJs(grader)(using readWriterOf(grader.persistedName))
        json.obj.update("$type", grader.persistedName)
        json
      },
      json => {
        val name = json.obj.get("$type").map(_.str)
          .getOrElse(throw SerializedException("Missing '$type' of a saved grader"))
        JsonText.read[WorkbookInteractionGrader[Any, Any]](json)(using readWriterOf(name))
      })
  }

  given [T, A]: ReadWriter[WorkbookInteractionGrader[T, A]] = graderReadWriter.asInstanceOf[ReadWriter[WorkbookInteractionGrader[T, A]]]
}
