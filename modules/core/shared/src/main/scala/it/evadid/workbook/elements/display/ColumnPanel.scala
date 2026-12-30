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
  ColumnPanel.problem(elementId, columns, transitions).foreach(message => throw IllegalArgumentException(message))

  /** The arrow after column `index`, if any. */
  def transitionAfter(index: Int): Option[LanguageMapContentId] = transitions.get(index)

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = columns
  override val associatedFactory = ColumnPanel.factory
}

object ColumnPanel {
  /** Why `columns` and `transitions` make no panel: no columns, or a transition outside the gaps between them. */
  def problem(elementId: ElementId, columns: Seq[WorkbookElement], transitions: Map[Int, LanguageMapContentId]): Option[String] =
    if columns.isEmpty then Some(s"The column panel $elementId has no columns")
    else if !transitions.keys.forall(i => i >= 0 && i < columns.size - 1) then Some(s"A transition of $elementId stands outside its columns")
    else None

  given ReadWriter[ColumnPanel] = WorkbookElement.subtypeCodec

  val factory: WorkbookElementFactory[ColumnPanel] = new WorkbookElementFactory[ColumnPanel] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "columns", "transitions")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("columns").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ColumnPanel] =
      for {
        columns <- element.getAndResolveWorkbookElements[WorkbookElement]("columns", parsedElements)
        transitions <- element.getElementAs[Map[Int, LanguageMapContentId]]("transitions")
        panel <- problem(element.elementId, columns, transitions).map(SerializedException(_)).toLeft(ColumnPanel(element.elementId, columns, transitions))
      } yield panel

    override def toSerializableElement(element: ColumnPanel): WorkbookElementSerializable =
      toFactoryBase(element).withElementsAddedAs[WorkbookElementReference]("columns", element.columns.map(_.asRef))
        .withElementAddedAs("transitions", element.transitions)
  }
}
