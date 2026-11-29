package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.DomApi
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.{AppLanguage, HumanAndProgrammingLanguage, LanguageMap, LanguageMapContent, LanguageMapContentId}
import it.evadid.core.util.MarkdownToHtml
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig

/** A language map's content for the current languages: text in its declared format, code in a [[CodeView]]. */
object LanguageMapContentView {

  def apply(fullInfo: FullInfo, contentId: LanguageMapContentId): Element = {
    val content = fullInfo.signals.contentSignal(contentId)
    div(
      cls := "language-map-content",
      child <-- content.map(_.isInstanceOf[LanguageMapContent.Code]).distinct.map {
        case true => CodeView(content.map {
          case code: LanguageMapContent.Code => Some(CodeView.authored(code))
          case _ => None
        }, fullInfo.signals.languageMapSignal(contentId).map(codeLanguages), fullInfo.homepage.programmingLanguage,
          fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage, SnapCodeEditorConfig())
        case false => div(child <-- content.map(text))
      }
    )
  }

  /** The programming languages `map` has code for, in display order. */
  private def codeLanguages(map: LanguageMap[HumanAndProgrammingLanguage]): Seq[ProgrammingLanguage] = {
    val written = map.entries.collect { case LanguageMap.Entry(_, code: LanguageMapContent.Code) => code.programmingLanguage }.toSet
    AppLanguage.programmingLanguages.filter(written)
  }

  private def text(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, TextFormat.Markdown) => html("instruction-content markdown-content", MarkdownToHtml.transform(text))
    case LanguageMapContent.Text(text, TextFormat.Html) => html("instruction-content", text)
    case other => div(cls := "instruction-content", other.asString)
  }

  private def html(classes: String, body: String): Element =
    foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<div class=\"$classes\">$body</div>"))
}
