package it.evadid.workbook.elements.structure

import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.workbook.abstractions.WorkbookStructuringType.WORKBOOK
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.*
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import ujson.Value
import upickle.default
import upickle.default.*

case class Workbook(
    elementId: ElementId,
    metadata: WorkbookMetadata,
    sections: Seq[WorkbookSection],
) extends WorkbookStructureElement[WorkbookSection] {

  val workbookId: ElementId = elementId

  override val groupElements: Seq[WorkbookSection] = sections

  override lazy val structureType: WorkbookStructuringType = WORKBOOK

  lazy val allContainedInteractionsById: Map[ElementId, WorkbookInteractionElement[? <: InteractionFormat]] =
    allInteractionsInThisInstance.map(interaction => interaction.elementId -> interaction).toMap

  /** Every graded part (an interaction, or a stage of a shared exercise) with its section, in reading order across all
    * sections.
    */
  lazy val partsInReadingOrder: Seq[(WorkbookSection, GradedPart[? <: InteractionFormat])] =
    sections.flatMap(section => GradedPart.in(section).map(section -> _))

  /** The number the section menu and the page show for each section, by section id: its place in reading order,
    * counted from 0.
    */
  lazy val sectionNumbers: Map[ElementId, Int] = sections.zipWithIndex.map((section, index) => section.sectionId -> index).toMap

  /** The number of each numbered task, by its container's or selection's element id: "N.M", N its section's number, M
    * counting the containers and selections among its section's [[WorkbookSection.tasks]] from 1. Containers without
    * interactions and interactions outside containers have none, so each number names exactly one task point of the
    * section menu.
    */
  lazy val taskNumbers: Map[ElementId, String] = sections.flatMap { section =>
    section.tasks.filter(task => task.isInstanceOf[ExerciseContainer] || task.isInstanceOf[ExerciseSelection]).zipWithIndex
      .map((container, index) => container.elementId -> s"${sectionNumbers(section.sectionId)}.${index + 1}")
  }.toMap

  override val associatedFactory: WorkbookElementFactory[? <: WorkbookElement] = Workbook.factory

  /** What the workbook's derived content refers to; every reference holds. */
  lazy val contentReferences: ContentReferences = ContentReferences(allChildrenFullSubtree)
  require(contentReferences.problems.isEmpty, s"Workbook $elementId shows content it cannot resolve: ${contentReferences.problems.mkString("; ")}")


}


object Workbook {
  given ReadWriter[Workbook] = WorkbookElement.subtypeCodec


  case class WorkbookMetadata(
      author: Set[User],
      contributors: Set[User],
      workbookTitle: LanguageMapContentId,
      languages: LanguageConfig
  ) derives ReadWriter


  lazy val factory: WorkbookElementFactory[Workbook] = new WorkbookElementFactory[Workbook]() {
    /** Only the single-element text formats embed the referenced elements; a saved workbook lists them beside it. */
    override def serializedElementKeysThatContainOtherSerializations(element: WorkbookElementSerializable): Set[String] =
      Set("serializedElements").filter(element.allConstructorFields.contains)

    def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId] = {
      element.getElementsAs[WorkbookElementReference]("sections").map(curRef => curRef.referencedId).toSet
    }

    def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Workbook = {
      val sections = element.getAndResolveWorkbookElements[WorkbookSection]("sections", parsedElements)
      Workbook(
        element.elementId,
        element.getElementAs[WorkbookMetadata]("metadata"),
        sections
      )
    }

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[ConstructorLikeSerializer.VariableDisplayConfig]] = {
      Map(
        0 -> List(VariableDisplayConfig("elementId", true)),
        1 -> List(VariableDisplayConfig("metadata", true)),
        2 -> List(VariableDisplayConfig("sections", false)),
        3 -> List(VariableDisplayConfig("serializedElements", false))
      )
    }

    override def toSerializableElement(workbook: Workbook): WorkbookElementSerializable =
      toFactoryBase(workbook).withElementAddedAs("metadata", workbook.metadata)
        .withElementsAddedAs[WorkbookElementReference]("sections", workbook.sections.map(_.asRef))

    override def addElementsToSerialization(element: Workbook): Map[String, Value] = {
      val allRequiredIds = element.sections.map(_.elementId).toSet ++ element.allChildrenFullSubtree.flatMap { child =>
        child.associatedFactory.idsRequiredForDeserialization(child.toSerialized)
      }
      val requiredToSerialize = element.allChildrenFullSubtree.filter(child => allRequiredIds.contains(child.elementId))
      Map(
        "serializedElements" -> writeJs(requiredToSerialize.map(_.toSerialized))
      )
    }
  }
}
