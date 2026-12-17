package it.evadid.workbook.abstractions.grading

import upickle.default.*
import upickle.implicits.key

enum GradingImportance derives ReadWriter {
  @key("HIDDEN_TEST") case HIDDEN_TEST
  @key("REQUIRED_TEST") case REQUIRED_TEST
  @key("OPTIONAL_TEST") case OPTIONAL_TEST
}
