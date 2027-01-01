package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.mailbox.{MailViewer, MailboxEditorController}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.MailPreview
import it.evadid.workbook.interactions.mailbox.MailboxState

/** A [[MailPreview]]: the mail as the simulator reads it, small in a [[ContentFrame]] that enlarges it. It keeps no
  * answer: a mailbox of only this mail lends it the simulator's reading, and what it records is dropped with the view.
  */
object HtmlMailPreviewRenderer extends LineBasedRenderingFactory[MailPreview] {
  override protected def createRendering(fullInfo: FullInfo, preview: MailPreview): AtomarLineRendering = {
    val controller = new MailboxEditorController(Var(MailboxState.initial(Seq(preview.mail))), Seq(preview.mail), allowCompose = false)
    val name = MailViewer.texts(fullInfo, preview.mail).map(_.subject)
    val mail = div(cls := "mail-simulator mail-preview-card",
      MailViewer(fullInfo, controller, preview.mail, preview.account, preview.imageDirectory),
      MailViewer.statusLine(fullInfo, controller))
    AtomarLineRendering.basicLine(fullInfo, preview, ContentFrame(fullInfo, name, mail))
  }
}
