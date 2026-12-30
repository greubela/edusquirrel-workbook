package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.UnreadableElement

/** An [[UnreadableElement]]: a note in the look of a to-do instruction that this part cannot be shown, with why and the
  * saved entry, folded away.
  */
object HtmlUnreadableElementRenderer extends LineBasedRenderingFactory[UnreadableElement] {
  private def label(fullInfo: FullInfo, key: String) = fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/" + key))

  override protected def createRendering(fullInfo: FullInfo, element: UnreadableElement): AtomarLineRendering =
    AtomarLineRendering.basicLine(fullInfo, element, List(
      h3(cls := "labeled_container_label", text <-- label(fullInfo, "unreadableTitle")),
      div(cls := "labeled_container_content",
        p(text <-- label(fullInfo, "unreadableText")),
        detailsTag(cls := "unreadable-element__details",
          summaryTag(text <-- label(fullInfo, "unreadableSaved")),
          p(cls := "unreadable-element__reason", SerializedException.messageOf(element.error)),
          pre(cls := "unreadable-element__saved", element.savedJson)))),
      "instruction-todo exercise-instruction unreadable-element")
}
