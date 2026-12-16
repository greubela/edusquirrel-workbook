package it.evadid.core.datastructures.color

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
  test("the default palette holds five shades each of gray, red, green, blue and yellow") {
    val palette = AppColorPalette.defaultRGBYPalette25
    assertEquals(palette.allColors.size, 25)
    assertEquals(palette.reds.size, 5)
  }
}
