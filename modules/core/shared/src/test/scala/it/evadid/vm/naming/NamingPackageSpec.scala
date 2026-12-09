package it.evadid.vm.naming

import it.evadid.core.datastructures.language.AppLanguage.*
import munit.FunSuite
import upickle.default.*

class NamingPackageSpec extends FunSuite {
  test("all naming styles handle empty names") {
    List(NamingStyle.CamelCase, NamingStyle.SnakeCase, NamingStyle.AllcapsSchool).foreach { style =>
      assertEquals(style.applyStyle(Nil), "")
      assertEquals(style.stringToParts(""), Nil)
    }
  }
  test("styles convert words and mixed notation consistently") {
    val words = List("draw", "circle", "size")
    assertEquals(NamingStyle.CamelCase.applyStyle(words), "drawCircleSize")
    assertEquals(NamingStyle.SnakeCase.applyStyle(words), "draw_circle_size")
    assertEquals(NamingStyle.AllcapsSchool.applyStyle(words), "DRAW_CIRCLE_SIZE")
    assertEquals(NamingStyle.fromAnyNotationToParts("  drawCircle__size  "), words)
  }
  test("parts-based names adapt to language and style while literals remain literal") {
    val name = BeEntityName.fromMapInCodeNotation(Map(English -> "draw_circle", German -> "zeichne_kreis"))
    assertEquals(name.getNameIn(German, NamingStyle.CamelCase), "zeichneKreis")
    assertEquals(name.universalInterpretation(), "draw_circle")
    assertEquals(BeEntityName.fromLiteral("Keep THIS").getNameIn(German, NamingStyle.SnakeCase), "Keep THIS")
    assertEquals(BeEntityName.fromCodeString("drawCircle").universalInterpretation(), "draw_circle")
    assertEquals(BeEntityName.fromUniversalNameInParts("draw_circle").asLanguageMap(NamingStyle.CamelCase).getInLanguage(German), "drawCircle")
  }
  test("a constant's spelling stays in every style") {
    List("DEFAULT", "MAX_SIZE", "A", "N2").foreach { constant =>
      List(NamingStyle.CamelCase, NamingStyle.SnakeCase, NamingStyle.AllcapsSchool).foreach(style =>
        assertEquals(BeEntityName.fromCodeString(constant).getNameIn(English, style), constant))
    }
    assertEquals(BeEntityName.fromCodeString("Default").getNameIn(English, NamingStyle.SnakeCase), "default")
    assertEquals(BeEntityName.fromCodeString("maxSize").getNameIn(English, NamingStyle.SnakeCase), "max_size")
  }
}
