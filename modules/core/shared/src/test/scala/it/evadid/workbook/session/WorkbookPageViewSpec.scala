package it.evadid.workbook.session

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.session.WorkbookPageView.*
import it.evadid.workbook.session.user.{User, UserId}
import munit.FunSuite

/** Which view the workbook page builds its body and header from. */
class WorkbookPageViewSpec extends FunSuite {
  private val info = AllWorkbookInfo(Workbook(WorkbookId("TestWorkbook"),
    WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/workbook"), LanguageConfig(List(English))), Nil),
    WorkbookConfig(None), Map.empty)
  private val user = User("Alex Muster", UserId("alex"), "alex@example.invalid")

  test("a signed-in user works in the workbook; without one, the running automatic login holds back the login page") {
    assertEquals(of(None, Some(user), signingIn = true), Catalogue)
    assertEquals(of(Some(info), Some(user), signingIn = true), Working(info, user))
    assertEquals(of(Some(info), None, signingIn = true), SigningIn(info))
    assertEquals(of(Some(info), None, signingIn = false), Login(info))
  }
}
