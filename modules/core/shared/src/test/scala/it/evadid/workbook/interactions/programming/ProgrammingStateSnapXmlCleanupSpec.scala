package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.SnapGeneratedImages
import munit.FunSuite

/** Removing images Snap regenerates ([[SnapGeneratedImages]]) from project XML before it becomes a state. */
class ProgrammingStateSnapXmlCleanupSpec extends FunSuite {
  test("remove generated images across scenes while preserving exact program XML") {
    val scripts = """<scripts><script x="70" y="80"><block s="forward"><l>10</l></block></script></scripts>"""
    val expected = s"<project><notes>keep</notes><scenes><scene><stage>$scripts</stage></scene><scene><stage></stage></scene></scenes></project>"
    val bloated = s"<project><thumbnail>data:image/png;base64,preview</thumbnail><notes>keep</notes><scenes><scene><stage><pentrails>data:image/png;base64,trails</pentrails>$scripts</stage></scene><scene><stage><pentrails id=\"2\">other</pentrails></stage></scene></scenes></project>"
    assertEquals(SnapGeneratedImages.remove(bloated), expected)
  }

  test("remove self-closing, nested and legacy singular image nodes") {
    val xml = "<project><thumbnail/><stage><pentrails><thumbnail>nested</thumbnail></pentrails><pentrail id=\"legacy\"/></stage><thumbnail-extra>keep</thumbnail-extra></project>"
    assertEquals(SnapGeneratedImages.remove(xml), "<project><stage></stage><thumbnail-extra>keep</thumbnail-extra></project>")
  }

  test("cleaning is idempotent") {
    val clean = SnapGeneratedImages.remove("<project><thumbnail>image</thumbnail><scripts/></project>")
    assertEquals(clean, "<project><scripts/></project>")
    assertEquals(SnapGeneratedImages.remove(clean), clean)
  }

  test("preserve authored costumes, sound assets, data URLs in literals and escaped text") {
    val xml = """<project><costumes><costume name="Turtle" image="data:image/png;base64,authored"/></costumes><sounds><sound sound="data:audio/wav;base64,authored"/></sounds><scripts><l>data:image/png;base64,literal &lt;thumbnail&gt;text&lt;/thumbnail&gt;</l></scripts></project>"""
    assertEquals(SnapGeneratedImages.remove(xml), xml)
  }

  test("image-like markup inside comments, CDATA and processing instructions remains text") {
    val text = """<?note <thumbnail>keep</thumbnail> ?><!-- <pentrails>keep</pentrails> --><l><![CDATA[<thumbnail>literal</thumbnail>]]></l>"""
    assertEquals(SnapGeneratedImages.remove(s"<project>$text<thumbnail>remove</thumbnail></project>"), s"<project>$text</project>")
  }

  test("empty and incomplete XML are handled without truncating the remaining source") {
    for (xml <- List("", "<project>", "<project><thumbnail>incomplete", "<project><!-- <thumbnail>literal"))
      assertEquals(SnapGeneratedImages.remove(xml), xml)
  }

  test("large regenerated image payloads are excluded from the serialized state") {
    val payload = "A" * (1024 * 1024)
    val clean = ProgrammingStateSnapStructured.fromRaw(
      SnapGeneratedImages.remove(s"<project><thumbnail>$payload</thumbnail><stage><pentrails>$payload</pentrails><scripts/></stage></project>"))
    assertEquals(clean.toSnapXml, "<project><stage><scripts/></stage></project>")
    val serialized = ProgrammingState.serializer.serialize(clean)
    assert(serialized.length < 1000, serialized)
    assertEquals(ProgrammingState.serializer.deserialize(serialized), clean)
  }

  test("canonical Snap projects retain custom definitions and canvas layout byte for byte") {
    val original = ProgrammingStateSnapStructured.mini.toSnapXml
    val cleaned = SnapGeneratedImages.remove(original.replace("</project>", "<thumbnail>preview</thumbnail></project>"))
    assertEquals(cleaned, original)
    assertEquals(ProgrammingState.fromRaw(cleaned, AppLanguage.SnapLanguage).toPythonCode,
      ProgrammingStateSnapStructured.mini.toPythonCode)
  }
}
