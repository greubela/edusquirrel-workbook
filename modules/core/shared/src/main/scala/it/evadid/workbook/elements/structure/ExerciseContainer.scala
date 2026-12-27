package it.evadid.workbook.elements.structure

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookStructuringType.EXERCISE_CONTAINER
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookStructureElement, WorkbookStructuringType}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

object ExerciseContainer {
  val factory: WorkbookElementFactory[ExerciseContainer] = new WorkbookElementFactory[ExerciseContainer] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "title", "content")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId] =
      element.getElementsAs[WorkbookElementReference]("content").map(_.referencedId).toSet

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): ExerciseContainer =
      ExerciseContainer(element.elementId, element.getElementAs[LanguageMapContentId]("title"), element.getAndResolveWorkbookElements("content", parsedElements))

    override def toSerializableElement(element: ExerciseContainer): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("title", element.containerTitle).withElementsAddedAs[WorkbookElementReference]("content", element.containerContent.map(_.asRef))
  }
}

case class ExerciseContainer(override val elementId: ElementId, containerTitle: LanguageMapContentId, containerContent: Seq[WorkbookElement]) extends WorkbookStructureElement[WorkbookElement] {
  override val associatedFactory = ExerciseContainer.factory

  override val groupElements: Seq[WorkbookElement] = containerContent

  override lazy val structureType: WorkbookStructuringType = EXERCISE_CONTAINER

}
