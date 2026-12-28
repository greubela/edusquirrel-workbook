package it.evadid.core.util.browser

import java.util.Base64
import scala.scalajs.js
import scala.scalajs.js.typedarray.{Int8Array, Uint8Array}

class JsHelpersSpec extends JsDomSuite {
  test("array buffers decode to signed bytes and survive a base64 round trip") {
    val bytes = new Uint8Array(js.Array[Short](0, 1, 127, 128, 255))
    val decoded = JsHelpers.decodeArrayBuffer(bytes.buffer)
    assertEquals(decoded.toList, List[Byte](0, 1, 127, -128, -1))
    val encoded = JsHelpers.byteArrayToBase64String(decoded)
    assertEquals(encoded, "AAF/gP8=")
    assertEquals(Base64.getDecoder.decode(encoded).toList, decoded.toList)
    assertEquals(JsHelpers.decodeArrayBuffer(new Int8Array(0).buffer).length, 0)
  }
}
