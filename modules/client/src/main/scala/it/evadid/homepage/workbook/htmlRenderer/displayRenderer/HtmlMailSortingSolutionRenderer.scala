package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.mailbox.MailViewer
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.MailSortingSolution

/** A [[MailSortingSolution]]: each folder by the name the mailbox gives it, with the subjects of its mails as the
  * mailbox shows them, in the page's language; nothing where the loaded workbook has no such mailbox.
  */
object HtmlMailSortingSolutionRenderer extends LineBasedRenderingFactory[MailSortingSolution] {
  override protected def createRendering(fullInfo: FullInfo, solution: MailSortingSolution): AtomarLineRendering = {
    val answer = fullInfo.signals.workbook.now().flatMap(info => solution.mailboxIn(info.loadedWorkbook)).toSeq.flatMap(_.solution)
    val folders = div(cls := "mail-sorting-solution", answer.map((folder, mails) =>
      div(
        strong(text <-- fullInfo.signals.textSignal(folder.label)),
        ul(mails.map(mail => li(text <-- MailViewer.texts(fullInfo, mail).map(_.subject)))))))
    AtomarLineRendering.basicLine(fullInfo, solution, folders)
  }
}
