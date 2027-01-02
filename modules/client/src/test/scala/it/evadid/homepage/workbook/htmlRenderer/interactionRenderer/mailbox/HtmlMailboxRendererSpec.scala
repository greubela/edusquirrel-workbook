package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.mailbox

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.content.wip.PhishingMailboxData
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.mailbox.*

import scala.concurrent.{ExecutionContext, Future}

class HtmlMailboxRendererSpec extends UiDomSuite {
  private given ExecutionContext = ExecutionContext.global

  /** Opens a workbook holding `exercise` until the returned Future of `body` completes; grading needs it open. */
  private def whileOpen[T](exercise: MailboxInteraction)(body: => Future[T]): Future[T] = {
    val section = WorkbookSection(ElementId("mailbox"), WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("test/section")), Seq(exercise))
    val workbook = Workbook(WorkbookId("mailbox"), Workbook.WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/title"),
      LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val control = fullInfo.workbookNavigationControl
    control.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
    body.andThen(_ => control.changeWorkbook(None))
  }

  test("the fullscreen mailbox shows the shared Test tab; its check marks the misplaced messages") {
    val exercise = PhishingMailboxData.mailbox(ElementId("renderer-mailbox"))
    val misplaced = exercise.mails.head
    whileOpen(exercise) {
      mountedAsync(HtmlMailboxRenderer.renderAppElement(fullInfo, exercise).getDomElement()) { line =>
        click(buttonNamed(line, loadingText("interactionEditor/Editor-OpenEditor")))
        val fullscreen = fullInfo.signals.display.now().fullscreenElement.get
        assert(!fullscreen.dismissOnOutsideClick)
        mountedAsync(fullscreen.getDomElement()) { root =>
          assertEquals(all(root, ".mail-simulator .feedback-action--primary").size, 0, "grading is not the mailbox's concern")
          assertEquals(all(root, ".editor-side-panel .feedback-action--primary").size, 1, "one check request")
          // The first example is phishing: archiving it is wrong.
          click(all(root, ".mail-list-item").head)
          click(buttonNamed(one(root, ".mail-toolbar"), loadingText("interactionEditor/MailEditor-Archive")))
          assertEquals(fullInfo.interactions.currentValue(exercise).movedTo, Map(misplaced.id -> MailFolder.ARCHIVE))
          click(withText(one(root, ".mail-folders"), "button", loadingText(MailFolder.ARCHIVE.label.fullId)).head)
          click(one(root, ".editor-side-panel .feedback-action--primary"))
          pollUntil(all(root, ".mail-list-item").exists(_.classList.contains("answer-part--wrong")), "the misplaced message is marked")
        }.andThen(_ => fullInfo.displayControl.closeFullscreen())
      }
    }
  }

  test("the preview's folders switch what it shows; the editor opens in the chosen folder and hands back the last one") {
    val exercise = PhishingMailboxData.mailbox(ElementId("switched-mailbox"))
    whileOpen(exercise) {
      mountedAsync(HtmlMailboxRenderer.renderAppElement(fullInfo, exercise).getDomElement()) { line =>
        def folder(root: org.scalajs.dom.Element, which: MailFolder) =
          withText(one(root, ".mail-folders"), "button", loadingText(which.label.fullId)).head
        def shown(root: org.scalajs.dom.Element, which: MailFolder): Boolean = folder(root, which).getAttribute("aria-pressed") == "true"
        assert(shown(line, MailFolder.INBOX))
        click(folder(line, MailFolder.TRASH))
        assert(shown(line, MailFolder.TRASH))
        assertEquals(all(line, ".mail-list-item").size, 0, "the trash is empty")
        assert(fullInfo.signals.display.now().fullscreenElement.isEmpty, "switching folders does not open the editor")
        click(one(line, ".mail-list"))
        mountedAsync(fullInfo.signals.display.now().fullscreenElement.get.getDomElement()) { root =>
          assert(shown(root, MailFolder.TRASH))
          click(folder(root, MailFolder.ARCHIVE))
          Future.successful(assert(shown(line, MailFolder.ARCHIVE)))
        }.andThen(_ => fullInfo.displayControl.closeFullscreen())
      }
    }
  }
}
