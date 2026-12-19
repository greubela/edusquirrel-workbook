package it.evadid.vm.execution.unittest

import upickle.default.ReadWriter
import upickle.implicits.key

enum BeTestResult derives ReadWriter {
  @key("Passed") case Passed
  @key("Failed") case Failed
  @key("Error") case Error(message: String)
}
