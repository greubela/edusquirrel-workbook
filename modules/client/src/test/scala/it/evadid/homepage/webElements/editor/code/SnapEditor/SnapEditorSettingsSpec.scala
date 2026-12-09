package it.evadid.homepage.webElements.editor.code.SnapEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import org.scalajs.dom

/** Eva's Snap settings: one Shown/Hidden radio group per part of the IDE, writing Eva's Snap configuration. */
class SnapEditorSettingsSpec extends UiDomSuite {
  private val labels = SnapEditorSettings.Labels(part => Val(part.toString), Val("Shown"), Val("Hidden"))

  test("each part of the IDE is a radio group that shows its configured visibility and changes it") {
    val config = Var(SnapCodeEditorConfig.Testing.copy(parts = SnapEditorParts(stage = false)))
    mounted(SnapEditorSettings(config, labels).controls) { root =>
      val settings = all(root, "fieldset.choice-interaction")
      assertEquals(settings.map(one(_, "legend").textContent).toSet, SnapEditorSettings.Part.values.toSet.map(_.toString), "every part is configurable")
      def radio(part: String, caption: String) = settings.find(one(_, "legend").textContent == part).toList
        .flatMap(all(_, "label")).find(_.textContent == caption).map(one(_, "input").asInstanceOf[dom.html.Input]).get
      assert(radio("Stage", "Hidden").checked && radio("Headline", "Shown").checked)
      assert(!settings.exists(setting => Set("Palette", "LibraryCategories")(one(setting, "legend").textContent)),
        "the exercise defines the palette")
      val stage = radio("Stage", "Shown")
      stage.checked = true
      dispatch(stage, "change")
      val headline = radio("Headline", "Hidden")
      headline.checked = true
      dispatch(headline, "change")
      assertEquals(config.now().parts, SnapEditorParts(stage = true, headline = false))
    }
  }
}
