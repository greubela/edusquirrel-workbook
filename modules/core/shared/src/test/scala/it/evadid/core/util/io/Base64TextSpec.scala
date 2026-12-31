package it.evadid.core.util.io

import munit.FunSuite

class Base64TextSpec extends FunSuite {
  test("bytes survive Base64 text, and text that is no Base64 is refused") {
    val bytes = Array[Byte](0, 1, 127, -128, -1)
    assertEquals(Base64Text.write(bytes), "AAF/gP8=")
    assertEquals(Base64Text.read("AAF/gP8=").toList, bytes.toList)
    intercept[IllegalArgumentException](Base64Text.read("not base64!"))
  }
}
