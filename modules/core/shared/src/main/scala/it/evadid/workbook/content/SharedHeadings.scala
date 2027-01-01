package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The headings of boxes whose text suggests none of its own, the same in every workbook: a section's introduction, and
  * the parts of a task's text in their order (docs/lookandfeel/workbook-boxes.md).
  */
object SharedHeadings {
  private val key = LanguageMapContentId.inGroup("sharedSections")

  val overview: LanguageMapContentId = key("overviewTitle")
  val task: LanguageMapContentId = key("instructionTitle")
  val description: LanguageMapContentId = key("descriptionTitle")
  val alreadyGiven: LanguageMapContentId = key("givenTitle")
  val example: LanguageMapContentId = key("exampleTitle")
}
