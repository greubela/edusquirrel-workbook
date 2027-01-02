package it.evadid.workbook.abstractions

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

import it.evadid.workbook.serialization.SerializedWorkbook
import upickle.default.ReadWriter
import it.evadid.workbook.elements.{TestViews, WorkbookContent}
import scala.reflect.ClassTag
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator

object WorkbookElement {
  given ReadWriter[WorkbookElement] =
    upickle.default.readwriter[SerializedWorkbook].bimap(SerializedWorkbook.fromElement, _.toElement)

  /** `elements` without repeats of the same instance, in order: an element shared by several others, such as the exercise
    * of several stages, is one element.
    */
  private def once[E <: WorkbookElement](elements: Seq[E]): Seq[E] =
    elements.foldLeft(Vector.empty[E])((found, element) => if found.exists(_ eq element) then found else found :+ element)

  private[workbook] def subtypeCodec[T <: WorkbookElement : ClassTag]: ReadWriter[T] =
    upickle.default.readwriter[WorkbookElement].bimap(element => element,
      element => summon[ClassTag[T]].unapply(element)
        .getOrElse(throw new IllegalArgumentException(s"Unexpected workbook element: ${element.getClass.getSimpleName}")))
}

sealed trait WorkbookElement {
  val elementId: ElementId
  lazy val asRef = WorkbookElementReference(elementId, Some(WorkbookElementFactory.persistedNameOf(this)))

  lazy val childrenOfThisElement: Seq[WorkbookElement]
  /** The interactions in this element's subtree, each once: several stages share one exercise
    * ([[it.evadid.workbook.interactions.programming.ProgrammingExerciseStage]]).
    */
  lazy val allInteractionsInThisInstance: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    WorkbookElement.once(childrenOfThisElement.flatMap(_.allInteractionsInThisInstance))

  /** The elements in this element's subtree, each once (like [[allInteractionsInThisInstance]]). */
  lazy val allChildrenFullSubtree: Seq[WorkbookElement] =
    WorkbookElement.once(childrenOfThisElement ++ childrenOfThisElement.flatMap(_.allChildrenFullSubtree))

  val associatedFactory: WorkbookElementFactory[? <: WorkbookElement]

  /** The content this element itself shows (not that of its children), whose references the workbook checks
    * ([[it.evadid.workbook.elements.structure.ContentReferences]]) and
    * whose language maps load first ([[it.evadid.workbook.elements.structure.Workbook.languageMapIds]]), so it names
    * every text from another map than the workbook's own.
    */
  def shownContents: Seq[WorkbookContent] = Nil

  lazy val toSerialized: WorkbookElementSerializable = associatedFactory.toSerializableElementUnsafe(this)

  lazy val toStringConstructorLike: String = WorkbookElementFactory.serializerConstructorLike.serialize(this)

}

trait WorkbookDisplayElement extends WorkbookElement {
  lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
}


trait WorkbookStructureElement[T <: WorkbookElement] extends WorkbookElement {
  lazy val structureType: WorkbookStructuringType
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = groupElements

  def groupElements: Seq[T]
}


trait WorkbookInteractionElement[F <: InteractionFormat](using v: ValueOf[F]) extends WorkbookElement {

  val interactionFormat: F = v.value

  override lazy val allInteractionsInThisInstance: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    List(this) ++ childrenOfThisElement.collect { case x: WorkbookInteractionElement[? <: InteractionFormat] => x }.flatMap(_.allInteractionsInThisInstance)

  /** Names this interaction's history within its sync context. */
  def keyForSerialization: String = elementId.text + "_history"

  // Type members that use the format's type members
  type InteractionStateType = InteractionFormat.State[F]
  type GradingInfoType = InteractionFormat.Grading[F]
  type ScaffoldingInfoType = InteractionFormat.Scaffolding[F]

  def validateState(value: InteractionStateType): Unit = ()

  /** Wrong parts of an answer, as indices whose meaning the interaction defines (an option, an editable cell, ...).
    * Parts left unanswered are not wrong. Renderers permanently mark the parts that a failed check found wrong, see
    * [[it.evadid.workbook.reports.CheckReport]]; interactions without such parts, like programming tasks, keep the default. */
  def wrongParts(answer: InteractionStateType): Set[Int] = Set.empty

  val defaultValue: InteractionStateType

  /** Whether the learner may step back to earlier answers; not where giving the answer is final. */
  val offersEarlierAnswers: Boolean = true

  /** How `answer` is shown where it stands apart from its editor, such as in the task's chat: by default its plain text
    * ([[InteractionFormat.plainText]]), nothing for formats without one.
    */
  def answerContent(answer: InteractionStateType): Seq[it.evadid.workbook.elements.WorkbookContent] =
    InteractionFormat.plainText(interactionFormat, answer).map(plain => it.evadid.workbook.elements.WorkbookContent.HardcodedContent(plain.text)).toSeq

  def gradingElements: Seq[WorkbookInteractionGrader[InteractionStateType, GradingInfoType]] = List()
  /** The scaffolders that write this interaction's hints, side by side; each records its hints under its own reference
    * ([[WorkbookInteractionScaffolder.reference]]); scaffolders with equal references are one.
    */
  def scaffoldingElements: Seq[WorkbookInteractionScaffolder[InteractionStateType, GradingInfoType, ScaffoldingInfoType]] = List()
  /** The annotations this interaction generates for its answers on its own, e.g. a program's runs. */
  val annotationElements: Seq[WorkbookInteractionAnnotator[InteractionStateType, ?]] = List()

  /** What the editor shows of the answer beside the result of `grader`, one of [[gradingElements]] ([[TestViews]]); none
    * unless the interaction derives views from its tests.
    */
  def testViews(grader: WorkbookInteractionGrader[?, ?]): TestViews = TestViews.none

  /** Every annotator of this interaction's answers, at most one per format: its own ([[annotationElements]]) and those
    * of the annotations its graders read ([[WorkbookInteractionGrader.annotators]]).
    */
  final lazy val annotators: Seq[WorkbookInteractionAnnotator[InteractionStateType, ?]] =
    (annotationElements ++ gradingElements.flatMap(_.annotators)).distinctBy(_.format)

}

object WorkbookInteractionElement {
  given [F <: InteractionFormat](using value: ValueOf[F]): ReadWriter[WorkbookInteractionElement[F]] =
    upickle.default.readwriter[WorkbookElement].bimap(element => element, {
      case element: WorkbookInteractionElement[?] if element.interactionFormat == value.value =>
        element.asInstanceOf[WorkbookInteractionElement[F]]
      case element => throw new IllegalArgumentException(s"Expected interaction format ${value.value.persistedName}, got ${element.getClass.getSimpleName}")
    })
}

object WorkbookDisplayElement {
  given ReadWriter[WorkbookDisplayElement] = WorkbookElement.subtypeCodec
}

object WorkbookStructureElement {
  given [T <: WorkbookElement]: ReadWriter[WorkbookStructureElement[T]] = WorkbookElement.subtypeCodec
}
