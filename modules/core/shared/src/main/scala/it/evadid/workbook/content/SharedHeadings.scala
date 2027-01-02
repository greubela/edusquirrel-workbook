package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The headings of boxes whose text suggests none of its own, the same in every workbook
  * (docs/lookandfeel/workbook-boxes.md).
  */
object SharedHeadings {
  private val key = LanguageMapContentId.inGroup("sharedHeadings")

  /** A section's introduction. */
  val overview: LanguageMapContentId = key("overviewTitle")
  /** What to do. */
  val task: LanguageMapContentId = key("instructionTitle")
  /** How it works exactly. */
  val description: LanguageMapContentId = key("descriptionTitle")
  /** What the program to complete already contains. */
  val alreadyGiven: LanguageMapContentId = key("givenTitle")
  val example: LanguageMapContentId = key("exampleTitle")
  /** A section's closing text on what the learner knows after it. */
  val learned: LanguageMapContentId = key("learnedTitle")
  /** A closing text that only leads on to what follows. */
  val next: LanguageMapContentId = key("nextTitle")
}
