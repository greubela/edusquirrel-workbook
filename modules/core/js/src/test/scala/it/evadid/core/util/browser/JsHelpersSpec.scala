package it.evadid.core.util.browser

import it.evadid.core.util.io.Base64Text
import scala.scalajs.js
import scala.scalajs.js.typedarray.{Int8Array, Uint8Array}

class JsHelpersSpec extends JsDomSuite {
  test("array buffers decode to signed bytes and survive a base64 round trip") {
    val bytes = new Uint8Array(js.Array[Short](0, 1, 127, 128, 255))
    val decoded = JsHelpers.decodeArrayBuffer(bytes.buffer)
    assertEquals(decoded.toList, List[Byte](0, 1, 127, -128, -1))
    val encoded = Base64Text.write(decoded)
    assertEquals(encoded, "AAF/gP8=")
    assertEquals(Base64Text.read(encoded).toList, decoded.toList)
    assertEquals(JsHelpers.decodeArrayBuffer(new Int8Array(0).buffer).length, 0)
  }
}
