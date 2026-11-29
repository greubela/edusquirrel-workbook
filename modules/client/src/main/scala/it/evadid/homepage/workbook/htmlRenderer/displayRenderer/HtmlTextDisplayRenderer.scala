package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.DomApi
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.util.MarkdownToHtml
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.elements.display.TextDisplay

/** Shows a [[TextDisplay]] in the format of the current language's entry. */
object HtmlTextDisplayRenderer extends LineBasedRenderingFactory[TextDisplay] {

  override protected def createRendering(fullInfo: FullInfo, workbookElement: TextDisplay): AtomarLineRendering =
    AtomarLineRendering.basicLine(fullInfo, workbookElement,
      fullInfo.signals.contentSignal(workbookElement.content).map(content => List(element(content.getOrElse(LanguageMapContent.plain(""))))))

  /** One language-map content as instruction text. */
  def element(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, TextFormat.Markdown) => html("instruction-content markdown-content", MarkdownToHtml.transform(text))
    case LanguageMapContent.Text(text, TextFormat.Html) => html("instruction-content", text)
    case other => div(cls := "instruction-content", other.asString)
  }

  private def html(classes: String, body: String): Element =
    foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<div class=\"$classes\">$body</div>"))
}
