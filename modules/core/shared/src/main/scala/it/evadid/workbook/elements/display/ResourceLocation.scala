package it.evadid.workbook.elements.display

import upickle.default.*
import upickle.implicits.key

/** Where the path an element reads from a language map points. */
enum ResourceLocation derives ReadWriter {
  @key("TechnicalResources")
  case TechnicalResources
  @key("WorkbookResources")
  case WorkbookResources
  @key("Absolute")
  case Absolute
}
