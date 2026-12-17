package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.info.interaction.InteractionProgress
import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig, LanguageMapContentId}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}

class SectionSelectionLineSpec extends UiDomSuite {
  private val sections = Seq("intro", "tower").map(id => WorkbookSection(id, WorkbookSectionMetadata(LanguageMapContentId(s"ui/$id")), Seq.empty))
  private val workbook = AllWorkbookInfo(Workbook("ui/sections", WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("ui/title"),
    LanguageConfig(Seq(AppLanguage.English))), sections), WorkbookConfig(sections.headOption), Map.empty)

  test("each section is a button named by its number and title; clicking one makes it the current section") {
    val control = fullInfo.workbookNavigationControl
    control.changeWorkbook(Some(workbook))
    try mounted(SectionSelectionLine(fullInfo, workbook).getDomElement()) { root =>
      val buttons = all(root, "button")
      buttons.zip(Seq("ui/intro", "ui/tower")).zipWithIndex.foreach { case ((button, title), nr) =>
        val name = button.getAttribute("aria-label")
        assert(name.startsWith(s"$nr ") && name.contains(loadingText(title)), name)
      }

      def current = buttons.map(_.getAttribute("aria-current"))

      assertEquals(current, List("step", "false"))
      click(buttons(1))
      assertEquals(fullInfo.homepageInfoNow().workbookInfo.flatMap(_.config.activeSection).map(_.sectionId), Some("tower"))
      assertEquals(current, List("false", "step"))
    }
    finally control.changeWorkbook(None)
  }

  test("a section shows the least progress of its interactions: none without them, correct only when all are") {
    import InteractionProgress.*
    assertEquals(least(Seq.empty), NotInteracted)
    assertEquals(least(Seq(Correct, NotInteracted, Interacted)), NotInteracted)
    assertEquals(least(Seq(Correct, Interacted, CorrectByAi)), Interacted)
    assertEquals(least(Seq(Correct, CorrectByAi)), CorrectByAi)
    assertEquals(least(Seq(Correct, Correct)), Correct)
  }
}
