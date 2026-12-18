package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.vm.analysis.SourceWarning
import it.evadid.vm.conversion.UnsupportedReason
import munit.FunSuite
import scala.scalajs.js

class SourceWarningLabelsSpec extends FunSuite {
  private def map(language: String): Map[String, String] = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
      .readFileSync(s"resources/languageMaps/eva/interactionEditor/map-$language.json", "utf8").asInstanceOf[String]).obj
    .toMap.flatMap((key, value) => LanguageMapContent.readAuthored(value).map(key.toLowerCase -> _.asString))

  private def reasonKey(reason: UnsupportedReason) = "message-reason" + reason.id.toLowerCase

  test("an unsupported warning names its reason: translated where the maps translate it, else as stated, else the general one") {
    val english = InteractionEditorTexts.english
    val texts = SourceWarningLabels.Texts(Map(SourceWarning.Kind.Unsupported -> english("sourcewarning-unsupported")),
      InteractionEditorTexts.messagesIn(English), english("sourcewarning-reasonunknown"))

    def message(reason: Option[String]) = texts.message(SourceWarning(SourceWarning.Kind.Unsupported, "class B(A):", 1, 1, 1, 12, reason))

    def expected(reason: String) = english("sourcewarning-unsupported").filledIn(Seq("class B(A):", reason))

    assertEquals(message(Some(UnsupportedReason.Inheritance.english)), expected(english(reasonKey(UnsupportedReason.Inheritance))))
    assertEquals(message(Some("Text formatting has no shared form.")), expected("Text formatting has no shared form."))
    assertEquals(message(None), expected(english("sourcewarning-reasonunknown")))
  }

  test("every map that words unsupported warnings translates every reason") {
    Seq("de", "dk", "en", "fr").foreach { language =>
      val texts = map(language)
      (UnsupportedReason.values.map(reasonKey) :+ "sourcewarning-reasonunknown").foreach(key => assert(texts.contains(key), s"$key in $language"))
      assertEquals(LanguageMapContent.places(texts("sourcewarning-unsupported")), 2, language)
    }
  }
}
