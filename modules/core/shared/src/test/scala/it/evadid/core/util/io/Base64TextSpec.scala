package it.evadid.core.util.io

import munit.FunSuite

class Base64TextSpec extends FunSuite {
  test("bytes survive Base64 text, and data URLs name their media type") {
    val bytes = Array[Byte](0, 1, 127, -128, -1)
    assertEquals(Base64Text.write(bytes), "AAF/gP8=")
    assertEquals(Base64Text.read("AAF/gP8=").toList, bytes.toList)
    assertEquals(Base64Text.dataUrl("image/png", bytes), "data:image/png;base64,AAF/gP8=")
    intercept[IllegalArgumentException](Base64Text.read("not base64!"))
  }
}
