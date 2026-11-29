package it.evadid.workbook.elements.display

import upickle.default.*

/** Where the path an element reads from a language map points. */
enum ResourceLocation derives ReadWriter {
  @upickle.implicits.key("TechnicalResources")
  case TechnicalResources
  @upickle.implicits.key("WorkbookResources")
  case WorkbookResources
  @upickle.implicits.key("Absolute")
  case Absolute
}
