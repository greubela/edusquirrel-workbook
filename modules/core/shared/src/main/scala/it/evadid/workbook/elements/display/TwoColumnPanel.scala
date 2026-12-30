package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import upickle.default.ReadWriter

/** Two independently renderable workbook elements displayed side by side. */
case class TwoColumnPanel(override val elementId: ElementId, left: WorkbookElement, right: WorkbookElement) extends WorkbookDisplayElement {
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List(left, right)
  override val associatedFactory = TwoColumnPanel.factory
}

object TwoColumnPanel {
  given ReadWriter[TwoColumnPanel] = WorkbookElement.subtypeCodec

  val factory: WorkbookElementFactory[TwoColumnPanel] = new WorkbookElementFactory[TwoColumnPanel] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "left", "right")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      for {
        left <- element.getElementAs[WorkbookElementReference]("left")
        right <- element.getElementAs[WorkbookElementReference]("right")
      } yield Set(left.referencedId, right.referencedId)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, TwoColumnPanel] =
      for {
        left <- element.getAndResolveWorkbookElement[WorkbookElement]("left", parsedElements)
        right <- element.getAndResolveWorkbookElement[WorkbookElement]("right", parsedElements)
      } yield TwoColumnPanel(element.elementId, left, right)

    override def toSerializableElement(element: TwoColumnPanel): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs[WorkbookElementReference]("left", element.left.asRef).withElementAddedAs[WorkbookElementReference]("right", element.right.asRef)
  }
}
