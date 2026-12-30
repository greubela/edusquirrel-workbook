package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, LanguageTexts}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.workbook.elements.display.ResourceLocation
import it.evadid.workbook.interactions.mailbox.{Mail, MailTexts}

/** One mail as the mail simulator reads it, and the status line under it: the mailbox's reading pane
  * ([[MailboxEditor]]) and a mail shown alone ([[it.evadid.workbook.elements.display.MailPreview]]). Pointing at a
  * link, following it and opening an attachment go to `controller`, which shows the link's target and the simulated
  * outcome.
  */
object MailViewer {

  /** The texts `mail` shows in the page's current languages ([[Mail.textsWith]]). */
  def texts(fullInfo: FullInfo, mail: Mail): Signal[MailTexts] = fullInfo.signals.texts.map(textsIn(_, mail)).distinct

  /** [[texts]] as they are now, e.g. for quoting `mail` in a reply. */
  def textsNow(fullInfo: FullInfo, mail: Mail): MailTexts = textsIn(fullInfo.signals.texts.now(), mail)

  private def textsIn(languageTexts: LanguageTexts, mail: Mail): MailTexts = mail.textsWith(languageTexts.content(_).asString)

  /** `mail`, addressed to `account` unless it names its recipients; its local images lie in `imageDirectory`. */
  def apply(fullInfo: FullInfo, controller: MailboxEditorController, mail: Mail, account: String,
      imageDirectory: Option[String]): Element = {
    def labelText(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)
    def imageUrl(src: String): Option[String] = imageDirectory.map(directory =>
      fullInfo.contentControl.fileFactory.resolve(ResourceLocation.WorkbookResources, directory + src).asUrlString)

    div(cls := "mail-viewer",
      children <-- texts(fullInfo, mail).map(shown => List(
        headerTag(h2(shown.subject), p(strong(shown.senderName), " <", mail.sender, ">"), p(mail.timestamp),
          p(text <-- labelText(MailboxEditor.Label.To), " ", (if (mail.recipients.isEmpty) List(account) else mail.recipients).mkString(", "))),
        MailBody.render(shown.body, mail.bodyHtml, imageUrl, controller.pointAtLink(mail, _), () => controller.leaveLink(),
          controller.followLink(mail, _)))),
      mail.attachment.map(a => button(typ := "button", cls := "mail-attachment", text <-- labelText(MailboxEditor.Label.Attachment), " ", a,
        onClick --> (_ => controller.openAttachment(mail, a)))).toList)
  }

  /** The target of the link pointed at and the notice of `controller`. */
  def statusLine(fullInfo: FullInfo, controller: MailboxEditorController): Element =
    footerTag(cls := "mail-status", role := "status", aria.live := "polite",
      span("🌐 ", text <-- controller.hoverUrl.signal),
      span(text <-- LabelSelection(controller.notice.signal, MailNotice.all, (n: MailNotice) => fullInfo.signals.textSignal(n.label))(Some(_))))
}
