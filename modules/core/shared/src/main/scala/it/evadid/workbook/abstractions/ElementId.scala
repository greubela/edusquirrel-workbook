package it.evadid.workbook.abstractions

import upickle.default.ReadWriter

/** The id of a workbook element, workbooks and sections included: unique within its workbook, saved as its text (also as
  * a JSON object key) and written in content as `ElementId("…")`.
  */
opaque type ElementId = String

object ElementId {
  def apply(text: String): ElementId = text

  extension (id: ElementId) def text: String = id

  given ReadWriter[ElementId] = summon[ReadWriter[String]]

  given Ordering[ElementId] = Ordering.String
}
