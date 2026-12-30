package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python, Spanish}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId, LanguageSelection}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, UserConfig}
import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo, HomepageInfo}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.{defaultBrowserLatest, defaultDatabase}
import org.scalajs.dom

/** The settings page changes the user's configuration at once. */
class SettingsPageSpec extends EditorDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "localStorage"

  test("settings change the user's configuration; a preferred language applies where the workbook offers it") {
    val section = WorkbookSection(ElementId("section"), WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("spec/section")),
      Seq(TextInteraction(ElementId("answer"))))
    val workbook = Workbook(WorkbookId("workbook"), Workbook.WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("spec/title"),
      LanguageConfig(Seq(English, German), availableProgrammingLanguages = Seq(Python, Java))), Seq(section))
    val user = AllUserInfo.createNewUser("Ada", "ada@school.example", UserConfig(Nil))
    val info = FullInfo(HomepageInfo(LanguageSelection(English, Python), Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)),
      Map.empty)), Some(user), AllDisplayInfo(false, None), LanguageMapStorage.empty))
    val close = mount(SettingsPage(info).element)

    def config = info.current.userInfo.get.config

    def choice(name: String) = dom.document.querySelector(s".settings-page [aria-label='$name']").asInstanceOf[dom.html.Button]

    def sections = dom.document.querySelectorAll(".settings-page__section").toSeq

    def boxes(section: Int) = sections(section).querySelectorAll("input[type=checkbox]").toSeq.map(_.asInstanceOf[dom.html.Input])

    def warning = dom.document.querySelector(".settings-page__warning")

    try {
      choice("German").click()
      choice("Java").click()
      assertEquals((config.preferredHumanLanguage, config.preferredProgrammingLanguage), (Some(German), Some(Java)))
      assertEquals(info.homepageInfoNow().languageSelection, LanguageSelection(German, Java), "the workbook switches to offered preferences")
      choice("Spanish").click()
      assertEquals(config.preferredHumanLanguage, Some(Spanish))
      assertEquals(info.homepageInfoNow().languageSelection.human, German, "a language the workbook does not offer changes nothing")

      boxes(1).head.click()
      assert(!config.structureEditorConfig.showFlowchartGutter, "the editors' settings are the user's")
      boxes(3).head.click()
      assert(config.evacuationConfig.loop, "the simulators' settings are the user's")

      assert(warning != null, "without a destination the page warns that nothing is saved")
      val saving = boxes(4)
      assert(saving.filter(_.disabled).nonEmpty, "a local account cannot choose the server destinations")
      saving.filterNot(_.disabled).last.click()
      assert(config.syncsTo(defaultBrowserLatest) && !config.syncsTo(defaultDatabase))
      assert(warning == null)
    } finally close()
  }
}
