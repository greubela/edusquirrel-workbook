package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage, Python, Spanish}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId, LanguageSelection}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.homepage.control.model.{AllDisplayInfo, HomepageInfo}
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.session.user.{AllUserInfo, UserConfig}
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import munit.FunSuite

class HomepageControlSpec extends FunSuite {
  private val section = WorkbookSection(ElementId("section"), WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("spec/section")),
    Seq(TextInteraction(ElementId("answer"))))
  private val workbook = Workbook(WorkbookId("workbook"), Workbook.WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("spec/title"),
    LanguageConfig(Seq(English, German), availableProgrammingLanguages = Seq(Python))), Seq(section))
  private val open = HomepageInfo(LanguageSelection(English, Python), Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)),
    None, AllDisplayInfo(false, None), LanguageMapStorage.empty)

  private def user(name: String, preferred: Option[HumanLanguage]) =
    AllUserInfo.createNewUser(name, s"$name@school.example", UserConfig(Nil, preferredHumanLanguage = preferred))

  test("a user signing in to an open workbook reads in their preferred language where it offers it; the same user again keeps the selection") {
    val ada = user("Ada", Some(German))
    val signedIn = HomepageControl.withUser(Some(ada))(open)
    assertEquals(signedIn.languageSelection.human, German)
    val chosenAfterwards = signedIn.copy(languageSelection = signedIn.languageSelection.copy(human = English))
    assertEquals(HomepageControl.withUser(Some(ada))(chosenAfterwards).languageSelection.human, English, "a renewed login keeps the choice")
    assertEquals(HomepageControl.withUser(Some(user("Ben", Some(Spanish))))(open).languageSelection.human, English, "not offered")
    assertEquals(HomepageControl.withUser(Some(user("Cem", None)))(open).languageSelection.human, English, "no preference")
  }
}
