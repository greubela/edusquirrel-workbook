package it.evadid.evacuation.core.graphic.model

import munit.FunSuite

class EvaColorSpec extends FunSuite {
  test("RGB to HSB agrees with standard primary, secondary and achromatic colors") {
    val colors = Seq(
      EvaColor(255, 0, 0) -> 0.0, EvaColor(255, 255, 0) -> (1.0 / 6),
      EvaColor(0, 255, 0) -> (2.0 / 6), EvaColor(0, 255, 255) -> (3.0 / 6),
      EvaColor(0, 0, 255) -> (4.0 / 6), EvaColor(255, 0, 255) -> (5.0 / 6),
      EvaColor(0, 0, 0) -> 0.0, EvaColor(128, 128, 128) -> 0.0)
    colors.foreach { (rgb, hue) =>
      val hsb = rgb.toHSB
      assertEqualsDouble(hsb.hue, hue, 1e-9)
      assertEquals(hsb.toRGB, rgb)
      val components = EvaColor.RGBtoHSB(rgb.red / 255.0, rgb.green / 255.0, rgb.blue / 255.0)
      assertEqualsDouble(components(0), hue * 360, 1e-9)
      assertEqualsDouble(components(1), hsb.saturation, 1e-9)
      assertEqualsDouble(components(2), hsb.brightness, 1e-9)
    }
    Seq(EvaColor(25, 100, 230), EvaColor(230, 100, 25), EvaColor(100, 230, 25)).foreach { color =>
      assertEquals(color.toHSB.toRGB, color)
    }
  }

  test("gradients clamp endpoints and interpolate hue in either chosen direction") {
    val red = HSBColor(0.0, 1.0, 1.0)
    val blue = HSBColor(2.0 / 3, 1.0, 1.0)
    assertEquals(EvaColor.getColorGradient2(red, blue, -1), red)
    assertEqualsDouble(EvaColor.getColorGradient2(red, blue, 2).hue, blue.hue, 1e-6)
    assertEqualsDouble(EvaColor.getColorGradient2(red, blue, 0.5, incHue = true).hue, 1.0 / 3, 1e-6)
    assertEqualsDouble(EvaColor.getColorGradient2(red, blue, 0.5, incHue = false).hue, 5.0 / 6, 1e-6)
    assertEqualsDouble(EvaColor.getColorGradient2(blue, red, 0.5, incHue = true).hue, 5.0 / 6, 1e-6)
    assertEqualsDouble(EvaColor.getColorGradient2(blue, red, 0.5, incHue = false).hue, 1.0 / 3, 1e-6)
    assertEquals(EvaColor.getColorGradient(EvaColor.red, EvaColor.blue, 0), EvaColor.red)
    assertEquals(EvaColor.getColorGradient(EvaColor.red, EvaColor.blue, 1), EvaColor.blue)
  }
}
