package it.evadid.workbook.abstractions

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

import it.evadid.workbook.serialization.SerializedWorkbook
import it.evadid.core.datastructures.state.State
import upickle.default.ReadWriter
import it.evadid.core.datastructures.language.WorkbookContent
import scala.reflect.ClassTag
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator

object WorkbookElement {
  given ReadWriter[WorkbookElement] =
    upickle.default.readwriter[SerializedWorkbook].bimap(SerializedWorkbook.fromElement, _.toElement)

  private[workbook] def subtypeCodec[T <: WorkbookElement : ClassTag]: ReadWriter[T] =
    upickle.default.readwriter[WorkbookElement].bimap(element => element,
      element => summon[ClassTag[T]].unapply(element)
        .getOrElse(throw new IllegalArgumentException(s"Unexpected workbook element: ${element.getClass.getSimpleName}")))
}

sealed trait WorkbookElement {
  val elementId: String
  lazy val asRef = WorkbookElementReference(elementId, Some(WorkbookElementFactory.persistedTypeOf(this)))

  lazy val childrenOfThisElement: Seq[WorkbookElement]
  lazy val allInteractionsInThisInstance: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    childrenOfThisElement.flatMap(_.allInteractionsInThisInstance)

  lazy val allChildrenFullSubtree: Seq[WorkbookElement] = childrenOfThisElement ++ childrenOfThisElement.flatMap(_.allChildrenFullSubtree)

  val associatedFactory: WorkbookElementFactory[? <: WorkbookElement]

  /** The content this element itself shows (not that of its children), whose references the workbook checks
    * ([[it.evadid.workbook.elements.structure.ContentReferences]]).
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
  lazy val isDisabledState: State[Boolean] = State(false)

  /** Names this interaction's history within its sync context. */
  def keyForSerialization: String = elementId + "_history"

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

  val gradingElements: Seq[WorkbookInteractionGrader[InteractionStateType, GradingInfoType]] = List()
  val scaffoldingElement: Option[WorkbookInteractionScaffolder[InteractionStateType, GradingInfoType, ScaffoldingInfoType]] = None
  /** The annotations this interaction generates for its answers on its own, e.g. a program's runs. */
  val annotationElements: Seq[WorkbookInteractionAnnotator[InteractionStateType, ?]] = List()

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
      case element => throw new IllegalArgumentException(s"Expected interaction format ${value.value.name}, got ${element.getClass.getSimpleName}")
    })
}

object WorkbookDisplayElement {
  given ReadWriter[WorkbookDisplayElement] = WorkbookElement.subtypeCodec
}

object WorkbookStructureElement {
  given [T <: WorkbookElement]: ReadWriter[WorkbookStructureElement[T]] = WorkbookElement.subtypeCodec
}
