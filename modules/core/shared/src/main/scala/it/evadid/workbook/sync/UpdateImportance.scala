package it.evadid.workbook.sync

import upickle.default.*
import upickle.implicits.key

enum UpdateImportance derives ReadWriter {
  @key("DEFAULT")
  case DEFAULT // default value for new variables
  @key("TEMPORARY")
  case TEMPORARY // keep until the next real event comes
  @key("MINOR")
  case MINOR // keep until the next major event comes
  @key("MAJOR")
  case MAJOR // always keep in history
}
