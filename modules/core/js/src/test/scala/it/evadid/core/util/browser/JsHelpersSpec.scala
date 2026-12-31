package it.evadid.core.util.browser

import scala.scalajs.js
import scala.scalajs.js.typedarray.{Int8Array, Uint8Array}

class JsHelpersSpec extends JsDomSuite {
  test("array buffers decode to signed bytes") {
    val bytes = new Uint8Array(js.Array[Short](0, 1, 127, 128, 255))
    val decoded = JsHelpers.decodeArrayBuffer(bytes.buffer)
    assertEquals(decoded.toList, List[Byte](0, 1, 127, -128, -1))
    assertEquals(JsHelpers.decodeArrayBuffer(new Int8Array(0).buffer).length, 0)
  }
}
