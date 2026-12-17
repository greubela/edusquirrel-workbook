package it.evadid.vm.modules

import upickle.default.ReadWriter
import upickle.implicits.key

/** Console events retain stdout/stderr ordering independently of drawing commands. */
enum SystemCommand(val text: String) derives ReadWriter {
  @key("PrintToOut") case PrintToOut(value: String) extends SystemCommand(value)
  @key("PrintToErr") case PrintToErr(value: String) extends SystemCommand(value)
}
