package it.evadid.workbook.abstractions

import upickle.default.ReadWriter
import upickle.implicits.key

enum WorkbookStructuringType derives ReadWriter {
  @key("EXERCISE_CONTAINER")
  case EXERCISE_CONTAINER
  @key("EXERCISE_SELECTION")
  case EXERCISE_SELECTION
  @key("LEVEL_VARIANTS")
  case LEVEL_VARIANTS
  @key("PROGRAMMING_EXERCISE_STAGE")
  case PROGRAMMING_EXERCISE_STAGE
  @key("SECTION")
  case SECTION
  @key("WORKBOOK")
  case WORKBOOK
}
