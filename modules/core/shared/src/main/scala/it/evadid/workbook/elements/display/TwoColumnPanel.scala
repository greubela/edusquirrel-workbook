package it.evadid.workbook.elements.display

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

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId] =
      Set(element.getElementAs[WorkbookElementReference]("left").referencedId, element.getElementAs[WorkbookElementReference]("right").referencedId)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): TwoColumnPanel =
      TwoColumnPanel(element.elementId, element.getAndResolveWorkbookElement[WorkbookElement]("left", parsedElements), element.getAndResolveWorkbookElement[WorkbookElement]("right", parsedElements))

    override def toSerializableElement(element: TwoColumnPanel): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs[WorkbookElementReference]("left", element.left.asRef).withElementAddedAs[WorkbookElementReference]("right", element.right.asRef)
  }
}
