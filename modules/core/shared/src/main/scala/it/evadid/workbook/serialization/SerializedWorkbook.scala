package it.evadid.workbook.serialization

import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.UnreadableElement
import it.evadid.workbook.elements.structure.WorkbookSection
import upickle.default.*

/** A root reference plus the serialized definitions needed to reconstruct its workbook graph. */
case class SerializedWorkbook(rootId: ElementId, elements: Seq[WorkbookElementSerializable]) derives ReadWriter {
  /** The root, read as far as it can be ([[WorkbookElementFactory.parseAllAsMap]]); a missing or unreadable root fails. */
  def toElement: WorkbookElement = WorkbookElementFactory.parseAllAsMap(elements).get(rootId) match {
    case Some(unreadable: UnreadableElement) => throw unreadable.error
    case Some(root) => root
    case None => throw new IllegalArgumentException(s"Missing workbook root: $rootId")
  }
}

object SerializedWorkbook {
  /** `element` and the elements it reaches, each once; an unreadable element's saved entries are written back beside
    * them where no element reached has their ID.
    */
  def fromElement(element: WorkbookElement): SerializedWorkbook = {
    val reached = collect(List(element), Map.empty)
    val kept = reached.valuesIterator.collect { case unreadable: UnreadableElement => unreadable.referenced }.flatten
      .filterNot(entry => reached.contains(entry.elementId)).toSeq.distinctBy(_.elementId)
    SerializedWorkbook(element.elementId, reached.valuesIterator.map(_.toSerialized).toSeq ++ kept)
  }

  private def collect(pending: Seq[WorkbookElement], known: Map[ElementId, WorkbookElement]): Map[ElementId, WorkbookElement] = pending match {
    case Seq() => known
    case element +: remaining => known.get(element.elementId) match {
      case Some(previous) =>
        require(previous == element, s"Conflicting workbook element id: ${element.elementId}")
        collect(remaining, known)
      case None =>
        val prerequisites = element match {
          case section: WorkbookSection =>
            section.metadata.sectionsRequiredBefore ++ section.metadata.sectionsRecommendedBefore
          case _ => Nil
        }
        collect(element.childrenOfThisElement ++ prerequisites ++ remaining, known.updated(element.elementId, element))
    }
  }

}
