package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** A saved element that cannot be read, in its place ([[WorkbookElementFactory.parseAll]]): a workbook is read as far as it
  * can be. It keeps what was saved, its own `entry` and the entries it references (`referenced`, those they reference
  * in turn included), and writes them back unchanged ([[it.evadid.workbook.serialization.SerializedWorkbook]]), so that
  * a migration finds them as they were written. `error` says why it cannot be read; it is no part of equality, so
  * that the same saved element read twice is the same element. It shows its entry and holds no interactions.
  */
final case class UnreadableElement(entry: WorkbookElementSerializable, referenced: Seq[WorkbookElementSerializable])(
    val error: SerializedException) extends WorkbookDisplayElement {

  override val elementId: ElementId = entry.elementId

  override val associatedFactory: WorkbookElementFactory[UnreadableElement] = UnreadableElement.factory

  /** The IDs this element keeps in use: its own and those of the entries it keeps. */
  def savedIds: Set[ElementId] = (entry +: referenced).map(_.elementId).toSet

  /** The saved entry as indented JSON, as it is shown. */
  lazy val savedJson: String = JsonText.write(entry, indent = 2)
}

object UnreadableElement {

  /** The unreadable elements in `element`'s subtree, itself included. */
  def in(element: WorkbookElement): Seq[UnreadableElement] =
    (element +: element.allChildrenFullSubtree).collect { case unreadable: UnreadableElement => unreadable }

  /** Writes the saved entry back; an unreadable element is only ever made where reading fails, never read itself. */
  val factory: WorkbookElementFactory[UnreadableElement] = new WorkbookElementFactory[UnreadableElement] {
    override def toSerializableElement(element: UnreadableElement): WorkbookElementSerializable = element.entry

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      Right(element.referencedIds)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, UnreadableElement] =
      Left(SerializedException(s"An unreadable element is read as the type it was saved as (${element.elementType})"))
  }
}
