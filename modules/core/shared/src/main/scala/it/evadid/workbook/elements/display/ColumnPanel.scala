package it.evadid.workbook.elements.display

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import upickle.default.ReadWriter

/** Independently renderable workbook elements side by side, each column equally wide. `transitions` optionally puts a
  * labelled arrow after a column: `transitions(i)` stands between column `i` and column `i + 1` (plain text → cipher
  * text, labelled with the method), so an index names a gap between two columns.
  */
case class ColumnPanel(override val elementId: ElementId, columns: Seq[WorkbookElement],
    transitions: Map[Int, LanguageMapContentId] = Map.empty) extends WorkbookDisplayElement {
  require(columns.nonEmpty, s"The column panel $elementId has no columns")
  require(transitions.keys.forall(i => i >= 0 && i < columns.size - 1), s"A transition of $elementId stands outside its columns")

  /** The arrow after column `index`, if any. */
  def transitionAfter(index: Int): Option[LanguageMapContentId] = transitions.get(index)

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = columns
  override val associatedFactory = ColumnPanel.factory
}

object ColumnPanel {
  given ReadWriter[ColumnPanel] = WorkbookElement.subtypeCodec

  val factory: WorkbookElementFactory[ColumnPanel] = new WorkbookElementFactory[ColumnPanel] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "columns", "transitions")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("columns").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ColumnPanel] =
      for {
        columns <- element.getAndResolveWorkbookElements[WorkbookElement]("columns", parsedElements)
        transitions <- element.getElementAs[Map[Int, LanguageMapContentId]]("transitions")
        panel <- Either.cond(columns.nonEmpty && transitions.keys.forall(i => i >= 0 && i < columns.size - 1),
          ColumnPanel(element.elementId, columns, transitions),
          SerializedException(s"The column panel ${element.elementId} needs columns and transitions between them"))
      } yield panel

    override def toSerializableElement(element: ColumnPanel): WorkbookElementSerializable =
      toFactoryBase(element).withElementsAddedAs[WorkbookElementReference]("columns", element.columns.map(_.asRef))
        .withElementAddedAs("transitions", element.transitions)
  }
}
