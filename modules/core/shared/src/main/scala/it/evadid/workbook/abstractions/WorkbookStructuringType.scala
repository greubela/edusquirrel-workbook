package it.evadid.workbook.abstractions

import upickle.default.ReadWriter
import upickle.implicits.key

enum WorkbookStructuringType derives ReadWriter {
  @key("EXERCISE_CONTAINER")
  case EXERCISE_CONTAINER
  @key("SECTION")
  case SECTION
  @key("WORKBOOK")
  case WORKBOOK
}
