package it.evadid.workbook.elements.structure

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

/** An untitled vertical group of workbook elements, suitable for a slideshow panel. */
case class ExerciseGroup(override val elementId: ElementId, elements: Seq[WorkbookElement]) extends WorkbookDisplayElement {
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = elements
  override val associatedFactory = ExerciseGroup.factory
}

object ExerciseGroup {
  val factory: WorkbookElementFactory[ExerciseGroup] = new WorkbookElementFactory[ExerciseGroup] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "elements")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("elements").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ExerciseGroup] =
      element.getAndResolveWorkbookElements[WorkbookElement]("elements", parsedElements).map(ExerciseGroup(element.elementId, _))

    override def toSerializableElement(element: ExerciseGroup): WorkbookElementSerializable =
      toFactoryBase(element).withElementsAddedAs[WorkbookElementReference]("elements", element.elements.map(_.asRef))
  }
}
