package it.evadid.workbook.abstractions.grading

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.{CommandUsageGrader, ProgrammingPermissionsGrader, ProtectedFunctionsGrader}

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.distribution.command.SerializedException
import it.evadid.workbook.abstractions.{FeedbackEntity, GraderReference}
import it.evadid.workbook.abstractions.grading.GradingStatus.*
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgramDataTestGrader, ProgrammingUnitTestGrader}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleCommandUsageGrader, ProgramStructureGrader}
import it.evadid.workbook.interactions.slideshow.SlideshowGrader
import it.evadid.workbook.interactions.basic.TextAnswerGrader
import it.evadid.workbook.interactions.blockchain.{HashCollisionGrader, HashPreimageGrader, Sha256PrefixGrader}
import it.evadid.workbook.interactions.pixel.PixelTargetGrader
import it.evadid.workbook.interactions.choice.ChoiceGrader
import it.evadid.workbook.interactions.reorderExercise.{ReorderCodeGrader, ReorderMapIdGrader}
import it.evadid.workbook.interactions.table.TableCellGrader
import it.evadid.workbook.interactions.matching.MatchingGrader
import it.evadid.workbook.interactions.programming.findLine.FindLineGrader
import it.evadid.workbook.interactions.emailSimulator.{MailLinkCheckGrader, MailSortingGrader}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationReader, WorkbookInteractionAnnotator}
import upickle.default.*

import scala.reflect.ClassTag

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal
import it.evadid.core.util.crypto.ContentIdentity

trait WorkbookInteractionGrader[T, GA] {
  /** The stable name this grader type is persisted and identified under, independent of its class name. */
  def persistedType: String

  /** The grader's persisted type and parameters; two graders of one type differ by their parameters. */
  protected def identityContent: ujson.Value = this match {
    case product: Product => ContentIdentity.typed(persistedType, product)
    case _ => throw IllegalArgumentException(s"$persistedType graders need an explicit identityContent")
  }

  private lazy val contentKey: String = ContentIdentity.key(identityContent)

  def key: String = contentKey

  /** How saved feedback refers to this grader. */
  final def reference: GraderReference = GraderReference(key)

  given ec: ExecutionContext = ExecutionContext.global

  private def failWith(state: T, err: Either[String, Throwable]): Future[GradingResult[T, GA]] = err.match {
    case Left(str) => Future.successful(GradingResult[T, GA](this, state, TestError(SerializedException(str))))
    case Right(err) => Future.successful(GradingResult[T, GA](this, state, TestError(SerializedException(err))))
  }

  /** Two independent reasons to run: the caller requested grading (`forceGrading`, e.g. the user's check button),
    * or, unrequested, this grader's `runningBehavior` runs it automatically for an answer of `importance`. */
  def shouldRunGrader(forceGrading: Boolean, importance: UpdateImportance): Boolean =
    forceGrading || runningBehavior.runsAutomatically(importance)

  /** `importance` is the update importance the answer was recorded with; `evidence` what the grader reads besides the
    * answer ([[GradingEvidence]]). Without a reader of recorded annotations, the grader generates those it reads itself
    * ([[annotators]]), unrecorded.
    */
  def gradeStateSafe(state: T, forceGrading: Boolean, importance: UpdateImportance, contextInformation: ExecutionContextInformation,
      evidence: GradingEvidence[T] = GradingEvidence.none[T]): Future[GradingResult[T, GA]] =
    try {
      val readable = if evidence.annotations.nonEmpty || annotators.isEmpty then evidence
      else evidence.copy(annotations = Some(AnnotationReader.unrecorded(state, annotators, contextInformation)))
      if (shouldRunGrader(forceGrading, importance)) handleGrading(state, readable, contextInformation).recoverWith {
        case err: Throwable => failWith(state, Right(err))
      }
      else Future.successful(GradingResult[T, GA](this, state, NotRequested))
    } catch {
      // A stack overflow from the student's program fails this answer, not the session; other fatal errors propagate.
      case err@(NonFatal(_) | _: StackOverflowError) => failWith(state, Right(err))
    }

  protected def handleGrading(state: T, contextInformation: ExecutionContextInformation): Future[GradingResult[T, GA]]

  /** Grades `state` with what `evidence` holds besides it: the answers its history recorded, which only graders that
    * read the history use ([[AnswersInHistoryGrader]]), and its annotations, which graders that read them ask for
    * ([[annotators]]).
    */
  protected def handleGrading(state: T, evidence: GradingEvidence[T], contextInformation: ExecutionContextInformation): Future[GradingResult[T, GA]] =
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

  /** The codec of one grader type, stored under its persisted name in `serializedType`. */
  final class Codec[G <: WorkbookInteractionGrader[?, ?]](val persistedType: String, val readWriter: ReadWriter[G], val runtimeClass: Class[?])

  def codec[G <: WorkbookInteractionGrader[?, ?]](persistedType: String)(using readWriter: ReadWriter[G], tag: ClassTag[G]): Codec[G] =
    Codec(persistedType, readWriter, tag.runtimeClass)

  /** Reads and writes the graders of `codecs`, tagged with their persisted type. */
  def readWriter[T, A](codecs: Codec[? <: WorkbookInteractionGrader[T, A]]*): ReadWriter[WorkbookInteractionGrader[T, A]] = {
    val byName = codecs.map(codec => codec.persistedType -> codec).toMap
    require(byName.size == codecs.size, s"Grader types must have distinct persisted names: ${codecs.map(_.persistedType)}")

    def codecOf(name: String): Codec[? <: WorkbookInteractionGrader[T, A]] =
      byName.getOrElse(name, throw SerializedException(s"No grader codec registered for '$name' (known: ${byName.keySet})"))

    readwriter[ujson.Value].bimap[WorkbookInteractionGrader[T, A]](
      grader => {
        val codec = codecOf(grader.persistedType).asInstanceOf[Codec[WorkbookInteractionGrader[T, A]]]
        if !codec.runtimeClass.isInstance(grader) then
          throw SerializedException(s"Grader ${grader.persistedType} does not have the type registered under that name")
        val json = writeJs(grader)(using codec.readWriter)
        json.obj.update("serializedType", grader.persistedType)
        json
      },
      json => {
        val name = json.obj.get("serializedType").map(_.str)
          .getOrElse(throw SerializedException("Missing 'serializedType' of a saved grader"))
        JsonText.read[WorkbookInteractionGrader[T, A]](json)(using codecOf(name).readWriter.asInstanceOf[ReadWriter[WorkbookInteractionGrader[T, A]]])
      })
  }

  /** Every grader type; formats restrict their graders to the types they accept. */
  lazy val knownCodecs: Seq[Codec[? <: WorkbookInteractionGrader[?, ?]]] = List(CommandUsageGrader.codec, ProgrammingPermissionsGrader.codec, ProtectedFunctionsGrader.codec, ChoiceGrader.codec, ReorderCodeGrader.codec,
    ReorderMapIdGrader.codec, TableCellGrader.codec, SlideshowGrader.codec, RecreateShapeGrader.codec, TurtleCommandUsageGrader.codec,
    ProgramStructureGrader.codec, TextInputLlmGrader.codec, ProgrammingUnitTestGrader.codec, ProgramDataTestGrader.codec, MatchingGrader.codec,
    MailSortingGrader.codec, MailLinkCheckGrader.codec, TextAnswerGrader.codec, FindLineGrader.codec,
    Sha256PrefixGrader.codec, HashCollisionGrader.codec, HashPreimageGrader.codec, PixelTargetGrader.codec)

  given [T, A]: ReadWriter[WorkbookInteractionGrader[T, A]] =
    readWriter(knownCodecs.map(_.asInstanceOf[Codec[? <: WorkbookInteractionGrader[T, A]]]) *)
}
