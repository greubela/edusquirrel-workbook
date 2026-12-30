package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import it.evadid.workbook.abstractions.{WorkbookId, WorkbookLabel}

import scala.concurrent.ExecutionContext

/** Shares the open workbook with a teacher, by mail address or user ID, opened from the user menu
  * ([[DropdownMenuControl]]) of a signed-in online account. The account page lists and revokes the shares
  * ([[AccountPage]]).
  */
private[controlElements] final case class WorkbookShareDialog(fullInfo: FullInfo, workbookId: WorkbookId, close: () => Unit) {
  private given ExecutionContext = ExecutionContext.global

  private def text(key: String): Signal[String] = fullInfo.signals.textSignal(WorkbookLabel.Share(key))

  def element: Element = {
    val teacher = Var("")
    val action = new LoginActionState
    val controls = LoginFormControls(fullInfo)
    dialogTag(cls := "modal-dialog", aria.label <-- text("Title"),
      ModalDialog.whileMounted(close),
      div(cls := "modal-dialog__head",
        h2(cls := "modal-dialog__title", child.text <-- text("Title")),
        button(typ := "button", cls := "modal-dialog__close", UiIcon.Close.element,
          title <-- text("Close"), aria.label <-- text("Close"), onClick --> (_ => close()))),
      p(cls := "settings-page__text", child.text <-- text("Hint")),
      controls.textInput(teacher, WorkbookLabel.Share("Teacher").fullId, teacher.set),
      controls.actionButton(WorkbookLabel.Share("Button").fullId, action) {
        action.run(fullInfo.workbookShares.share(workbookId, teacher.now()), WorkbookLabel.Share("Done").fullId,
          WorkbookLabel.Share("Failed").fullId)
      },
      controls.actionStatus(action))
  }
}
