package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.vm.analysis.SourceWarning
import it.evadid.vm.conversion.UnsupportedReason
import munit.FunSuite
import scala.scalajs.js

class SourceWarningLabelsSpec extends FunSuite {
  private def map(language: String): Map[String, String] = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
      .readFileSync(s"resources/languageMaps/eva/interactionEditor/map-$language.json", "utf8").asInstanceOf[String]).obj
    .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap

  private def reasonKey(reason: UnsupportedReason) = "sourcewarning-reason-" + reason.id.toLowerCase

  test("an unsupported warning names its reason: translated where the maps translate it, else as stated, else the general one") {
    val english = InteractionEditorTexts.english
    val texts = SourceWarningLabels.Texts(Map(SourceWarning.Kind.Unsupported -> english("sourcewarning-unsupported")),
      UnsupportedReason.values.map(reason => reason -> english(reasonKey(reason))).toMap, english("sourcewarning-reason-unknown"))

    def message(reason: Option[String]) = texts.message(SourceWarning(SourceWarning.Kind.Unsupported, "class B(A):", 1, 1, 1, 12, reason))

    def expected(reason: String) = english("sourcewarning-unsupported").replace("{name}", "class B(A):").replace("{reason}", reason)

    assertEquals(message(Some(UnsupportedReason.Inheritance.english)), expected(english(reasonKey(UnsupportedReason.Inheritance))))
    assertEquals(message(Some("Text formatting has no shared form.")), expected("Text formatting has no shared form."))
    assertEquals(message(None), expected(english("sourcewarning-reason-unknown")))
  }

  test("every map that words unsupported warnings translates every reason") {
    Seq("de", "dk", "en", "fr").foreach { language =>
      val texts = map(language)
      (UnsupportedReason.values.map(reasonKey) :+ "sourcewarning-reason-unknown").foreach(key => assert(texts.contains(key), s"$key in $language"))
      assert(texts("sourcewarning-unsupported").contains("{reason}"), language)
    }
  }
}
