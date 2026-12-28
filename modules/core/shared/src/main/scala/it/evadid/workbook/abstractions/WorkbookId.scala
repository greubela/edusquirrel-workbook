package it.evadid.workbook.abstractions

import upickle.default.ReadWriter

/** The id of a workbook: a workbook's own [[ElementId]], so that it is used wherever an element id is, while places that
  * mean a workbook (its answers' context, drafts, catalogs) take no other element's id. Saved as its text, like every
  * element id. A workbook has it as `Workbook.workbookId`; other ids become one only where a workbook is named from
  * outside (an address, a stored row).
  */
opaque type WorkbookId <: ElementId = ElementId

object WorkbookId {
  def apply(text: String): WorkbookId = ElementId(text)

  /** `id`, an element id read where a workbook is named (a workbook's own definition, a catalog entry). */
  def of(id: ElementId): WorkbookId = id

  given ReadWriter[WorkbookId] = summon[ReadWriter[ElementId]]

  given Ordering[WorkbookId] = summon[Ordering[ElementId]]
}
