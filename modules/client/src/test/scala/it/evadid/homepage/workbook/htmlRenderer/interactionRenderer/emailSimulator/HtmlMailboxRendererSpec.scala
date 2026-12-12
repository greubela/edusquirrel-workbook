package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.emailSimulator

import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.workbook.content.wip.PhishingMailboxData
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.emailSimulator.*

import scala.concurrent.ExecutionContext

class HtmlMailboxRendererSpec extends UiDomSuite {
  private given ExecutionContext = ExecutionContext.global

  /** Opens a workbook holding `exercise` until the returned Future of `body` completes; grading needs it open. */
  private def whileOpen[T](exercise: MailboxInteraction)(body: => scala.concurrent.Future[T]): scala.concurrent.Future[T] = {
    val section = WorkbookSection("mailbox", WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("test/section")), Seq(exercise))
    val workbook = Workbook("mailbox", Workbook.WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/title"),
      LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val control = fullInfo.workbookNavigationControl
    control.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
    body.andThen(_ => control.changeWorkbook(None))
  }

  test("the fullscreen mailbox shows the shared feedback panel; its check marks the misplaced messages") {
    val exercise = PhishingMailboxData.mailbox("renderer-mailbox")
    val misplaced = exercise.mails.head
    whileOpen(exercise) {
      mountedAsync(HtmlMailboxRenderer.renderAppElement(fullInfo, exercise).getDomElement()) { line =>
        click(buttonNamed(line, loadingText("interactionEditor/Editor-OpenEditor")))
        val fullscreen = fullInfo.signals.display.now().fullscreenElement.get
        assert(!fullscreen.dismissOnOutsideClick)
        mountedAsync(fullscreen.getDomElement()) { root =>
          assertEquals(all(root, ".mail-simulator .feedback-panel").size, 0, "grading is not the mailbox's concern")
          assertEquals(all(root, ".feedback-panel .feedback-action--primary").size, 1, "one check request")
          // The first example is phishing: archiving it is wrong.
          click(all(root, ".mail-list-item").head)
          click(buttonNamed(one(root, ".mail-toolbar"), loadingText("interactionEditor/MailEditor-Archive")))
          assertEquals(fullInfo.interactions.currentValue(exercise).folderOf(misplaced.id), MailFolder.ARCHIVE)
          click(withText(one(root, ".mail-folders"), "button", loadingText(MailFolder.ARCHIVE.label.fullId)).head)
          click(one(root, ".feedback-panel .feedback-action--primary"))
          eventually(all(root, ".mail-list-item").exists(_.classList.contains("answer-part--wrong")), "the misplaced message is marked")
        }.andThen(_ => fullInfo.displayControl.closeFullscreen())
      }
    }
  }
}
