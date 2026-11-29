package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.DomApi
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageSelection}
import it.evadid.core.util.MarkdownToHtml
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.CodeView

/** A language map's content for the current languages: text in its declared format, code in a [[CodeView]]. */
object LanguageMapContentView {

  def apply(fullInfo: FullInfo, contentId: LanguageMapContentId): Element = {
    val content = fullInfo.signals.contentSignal(contentId)
    div(
      cls := "language-map-content",
      child <-- content.map(_.exists(_.isInstanceOf[LanguageMapContent.Code])).distinct.map {
        case true => CodeView(content.map {
          case Some(code: LanguageMapContent.Code) => CodeView.authored(code)
          case other => CodeView.Shown.Source(LanguageSelection.defaultProgramming, other.fold("")(_.asString))
        }, fullInfo.signals.currentLanguage)
        case false => div(child <-- content.map(value => text(value.getOrElse(LanguageMapContent.plain("")))))
      }
    )
  }

  private def text(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, TextFormat.Markdown) => html("instruction-content markdown-content", MarkdownToHtml.transform(text))
    case LanguageMapContent.Text(text, TextFormat.Html) => html("instruction-content", text)
    case other => div(cls := "instruction-content", other.asString)
  }

  private def html(classes: String, body: String): Element =
    foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<div class=\"$classes\">$body</div>"))
}
