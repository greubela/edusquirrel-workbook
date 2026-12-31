package it.evadid.core.util.browser

import scala.scalajs.js.typedarray.{ArrayBuffer, DataView}

object JsHelpers {

  def decodeArrayBuffer(buf: ArrayBuffer): Array[Byte] = {
    val data = new DataView(buf)
    Array.tabulate[Byte](data.byteLength)(index => data.getInt8(index))
  }
}
