package it.evadid.core.datastructures.color

import it.evadid.core.util.io.JsonText
import munit.FunSuite

class ColorPackageSpec extends FunSuite {
  test("RGB hex encoding pads components and parses them back") {
    val color = RGBColor(1, 15, 254)
    assertEquals(color.toHex(), "#010ffe")
    assertEquals(RGBColor.fromPureSixDigitHex("010ffe"), color)
    assertEquals(color.toRGB, color)
    assertEquals(color.toWebColor, WebColorHexString("010ffe"))
  }
  test("non-primary RGB colors preserve hue through HSB round trips") {
    List(RGBColor(255, 128, 0), RGBColor(60, 180, 120), RGBColor(120, 60, 180), RGBColor.black, RGBColor.white).foreach { color =>
      assertEquals(color.toHSB.toRGB, color)
    }
  }
  test("grayscale HSB colors are opaque and hue wraps around") {
    assertEquals(HSBColor(0.5, 0, 1).toRGB, RGBColor.white)
    assertEquals(HSBColor(0, 0, 0).toRGB, RGBColor.black)
    assertEquals(HSBColor(1, 1, 1).toRGB, RGBColor.red)
    assertEquals(HSBColor(-1, 1, 1).toRGB, RGBColor.red)
    assertEquals(HSBColor(-1.0 / 6, 1, 1).toRGB, RGBColor(255, 0, 255))
    for ((s, b) <- List((-0.1, 0.5), (1.1, 0.5), (0.5, -0.1), (0.5, 1.1), (Double.NaN, 0.5)))
      intercept[IllegalArgumentException](HSBColor(0, s, b).toRGB)
    intercept[IllegalArgumentException](HSBColor(Double.NaN, 1, 1).toRGB)
  }
  test("RGB primaries and secondaries have the expected hue") {
    List(RGBColor(255, 0, 0), RGBColor(255, 255, 0), RGBColor(0, 255, 0), RGBColor(0, 255, 255), RGBColor(0, 0, 255), RGBColor(255, 0, 255))
      .zipWithIndex.foreach((color, index) => assertEqualsDouble(color.toHSB.hue, index / 6.0, 1e-10))
  }
  test("color gradients clamp endpoints and interpolate intermediate values") {
    val start = HSBColor(0, 1, 1)
    val end = HSBColor(0.5, 1, 1)
    assertEquals(RGBColor.getColorGradientHSB(start, end, -1).toRGB, start.toRGB)
    assertEquals(RGBColor.getColorGradientHSB(start, end, 2).toRGB, end.toRGB)
    assertEquals(RGBColor.getColorGradientHSB(start, end, 0.5).toRGB, HSBColor(0.25, 1, 1).toRGB)
    // The hue goes the requested way round the circle, wrapping past 0.
    val (magenta, orange) = (HSBColor(0.9, 1, 1), HSBColor(0.1, 1, 1))
    assertEqualsDouble(RGBColor.getColorGradientHSB(magenta, orange, 0.5).hue, 0, 1e-6)
    assertEqualsDouble(RGBColor.getColorGradientHSB(magenta, orange, 0.5, incHue = false).hue, 0.5, 1e-6)
  }
  test("color text is read as a channel list with or without alpha, or as a web color") {
    assertEquals(RGBColor.parse("1,2,3"), Some(RGBColor(1, 2, 3)))
    assertEquals(RGBColor.parse("1,2,3,1"), Some(RGBColor(1, 2, 3)))
    assertEquals(RGBColor.parse(" 0, 128, 0, 0.5 "), Some(RGBColor(0, 128, 0, 128)))
    assertEquals(RGBColor.parse("0,128,0,200"), Some(RGBColor(0, 128, 0, 200)))
    assertEquals(RGBColor.parse("145.35,26.6,206,1"), Some(RGBColor(145, 27, 206)))
    List("red", "#ff0000", "#f00", "rgb(255,0,0)").foreach(text => assertEquals(RGBColor.parse(text), Some(RGBColor(255, 0, 0)), text))
    List("", "1,2", "1,2,3,4,5", "1,x,2", "1,x,2,3", "1,,2,3", "0,300,0", "-1,0,0", "not a colour").foreach { text =>
      assertEquals(RGBColor.parse(text), None, text)
    }
  }

  test("a colour is stored as the web writes it, its alpha where it is not opaque") {
    for ((color, text) <- Seq(RGBColor(255, 136, 0) -> "#ff8800", RGBColor(255, 136, 0, 10) -> "#ff88000a", RGBColor.transparent -> "#00000000")) {
      assertEquals(JsonText.write(color), s"\"$text\"")
      assertEquals(JsonText.read[RGBColor](s"\"$text\""), color)
    }
  }
}
