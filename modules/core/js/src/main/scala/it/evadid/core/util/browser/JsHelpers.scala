package it.evadid.core.util.browser

import java.util.Base64

import scala.scalajs.js.typedarray.{ArrayBuffer, DataView}

object JsHelpers {

  def decodeArrayBuffer(buf: ArrayBuffer): Array[Byte] = {
    val data = new DataView(buf)
    Array.tabulate[Byte](data.byteLength)(index => data.getInt8(index))
  }

  def byteArrayToBase64String(in: Array[Byte]): String = Base64.getEncoder.encodeToString(in)
}
