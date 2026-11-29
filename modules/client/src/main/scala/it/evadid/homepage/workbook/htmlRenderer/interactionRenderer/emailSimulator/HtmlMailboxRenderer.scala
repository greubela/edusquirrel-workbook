package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.emailSimulator

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.mailbox.MailboxEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel.InteractionInfoSidebar
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.emailSimulator.*
import it.evadid.workbook.sync.UpdateImportance

/** A folder summary of the mailbox and the button opening it fullscreen, beside the shared feedback panel. */
case object HtmlMailboxRenderer extends LineBasedRenderingFactory[MailboxInteraction] {
  override protected def createRendering(fullInfo: FullInfo, element: MailboxInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    val reporter = fullInfo.reporters.reportersFor(element).grading
    // Messages that a failed check found in a wrong folder are marked until the answer changes.
    val misplaced = reporter.checks.map(_.wrongParts.flatMap(element.mails.lift).map(_.id)).distinct
    AtomarLineRendering.editorCardLine(fullInfo, element, ElementCard(fullInfo, MailboxLabel("title"), preview(fullInfo, state)),
      () => MailboxFullscreen(MailboxEditor(fullInfo, element, state, misplaced), InteractionInfoSidebar(fullInfo, element, reporter)))
  }

  private def preview(fullInfo: FullInfo, state: Var[MailboxState]): Element = {
    val helper = LaminarRenderHelper(fullInfo)
    div(cls := "mail-preview",
      p(text <-- helper.plaintextStringSignal(MailboxLabel("simulation"))),
      ul(MailFolder.values.toSeq.map(f => li(span(text <-- helper.plaintextStringSignal(f.label)), " · ",
        span(text <-- state.signal.map(_.mailsIn(f).size.toString))))))
  }

  /** The mailbox with the interaction's feedback beside it. */
  private case class MailboxFullscreen(editor: MailboxEditor, feedback: InteractionInfoSidebar[?]) extends HtmlAppElement {
    override def getDomElement(): Element = div(cls := "mailbox-fullscreen", editor.getDomElement(), feedback.getDomElement())
    override def dismissOnOutsideClick: Boolean = false
  }
}
