package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId, LanguageSelection}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo, HomepageInfo}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.homepage.support.DesignDecision
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

class LanguageSelectionControlSpec extends EditorDomSuite {
  private def workbook(languages: LanguageConfig) = {
    val section = WorkbookSection("section", WorkbookSectionMetadata(LanguageMapContentId("fixture/section")), Nil)
    AllWorkbookInfo(Workbook("workbook", WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("fixture/title"), languages), Seq(section)),
      WorkbookConfig(Some(section)), Map.empty)
  }
  private val monks = workbook(LanguageConfig(Seq(German, English), Some(German), Seq(SnapLanguage, Python, Java), Some(Java)))
  private val page = HomepageInfo(LanguageSelection.default, None, None, AllDisplayInfo(false, None), LanguageMapStorage.empty)

  test("opening a workbook applies its language rule; closing it keeps the selection".tag(DesignDecision)) {
    val opened = HomepageControl.openingWorkbook(Some(monks))(page)
    assertEquals(opened.languageSelection, LanguageSelection(German, Java))
    assertEquals(HomepageControl.openingWorkbook(None)(opened).languageSelection, LanguageSelection(German, Java))
    assertEquals(HomepageControl.openingWorkbook(Some(workbook(LanguageConfig(Seq(German, English), availableProgrammingLanguages = Seq(Python)))))(opened)
      .languageSelection, LanguageSelection(German, Python), "the current human language is kept when offered")
  }

  test("choices change one language each and only workbooks with programming languages offer them") {
    val info = FullInfo(page)
    assertEquals(info.signals.availableProgrammingLanguages.now(), Nil)
    info.homepage.programmingLanguage.set(Java)
    info.displayControl.changeHumanLanguage(German)
    assertEquals(info.homepageInfoNow().languageSelection, LanguageSelection(German, Java))
    info.homepage.setWorkbook(Some(monks))
    assertEquals(info.signals.availableProgrammingLanguages.now(), Seq(SnapLanguage, Python, Java))
  }
}
