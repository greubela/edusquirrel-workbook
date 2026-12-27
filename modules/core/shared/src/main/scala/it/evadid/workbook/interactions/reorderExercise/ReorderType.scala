package it.evadid.workbook.interactions.reorderExercise

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import upickle.default.*
import upickle.implicits.key

/** What the lines of a reorder exercise are; saved by the literal in its `@key`. */
sealed trait ReorderType derives ReadWriter

object ReorderType {

  @key("CODELINES") case class CODELINES(associatedLanguage: ProgrammingLanguage) extends ReorderType derives ReadWriter

  @key("BASIC_STRINGS") case object BASIC_STRINGS extends ReorderType

  @key("LANGUAGE_MAP_IDS") case object LANGUAGE_MAP_IDS extends ReorderType
}
