package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.DomApi
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap, LanguageMapContent, LanguageMapContentId, WorkbookContent}
import it.evadid.core.util.MarkdownToHtml
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlImageElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleDrawingGrading, TurtleJsxGraphRenderer}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The one rendering of [[WorkbookContent]] for the current languages, wherever a block of content is shown (content
  * displays, choice options): text in its declared format (plain, Markdown, HTML), images in an [[HtmlImageElement]],
  * code in a [[CodeView]], programs in the selected programming language and turtle drawings on a board, each under its
  * name. Renderers call this instead of converting content themselves; items show it as a [[WorkbookContentPreview]].
  */
object WorkbookContentView {

  def apply(fullInfo: FullInfo, contentId: LanguageMapContentId): Element = apply(fullInfo, WorkbookContent(contentId))

  /** `content` as a block; with `inline`, text is one line ([[inlineText]]) in a span, so it fits inside an item or control. */
  def apply(fullInfo: FullInfo, content: WorkbookContent, inline: Boolean = false): Element = content match {
    case WorkbookContent.ProgramContent(label, state) =>
      div(cls := "workbook-content workbook-content--program",
        div(cls := "workbook-content__label", child.text <-- name(fullInfo, label)), program(fullInfo, state))
    case drawingContent@WorkbookContent.DrawingContent(label, _) =>
      val shownName = name(fullInfo, label)
      div(cls := "workbook-content workbook-content--drawing",
        div(cls := "workbook-content__label", child.text <-- shownName), drawing(drawingContent, shownName, "workbook-content__drawing"))
    case other => languageMapContent(fullInfo, other, inline)
  }

  /** The text of a program's or drawing's name. */
  def name(fullInfo: FullInfo, label: WorkbookContent): Signal[String] = fullInfo.signals.textSignal(label).distinct

  /** A read-only program in the selected programming language. */
  def program(fullInfo: FullInfo, state: ProgrammingState): Element =
    CodeView.selectedProgram(Val(state), fullInfo.homepage.programmingLanguage,
      fullInfo.homepage.programmingLanguage.signal.map(language => Seq(language)),
      fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage)

  /** A drawing's board in a container of class `css`, redrawn when its `name` changes. */
  def drawing(content: WorkbookContent.DrawingContent, name: Signal[String], css: String): Element =
    div(cls := css,
      child <-- name.map(text => TurtleJsxGraphRenderer.render(TurtleDrawingGrading.targetScene(content.graphic), text)))

  /** Language-map content: text, code or an image. */
  private def languageMapContent(fullInfo: FullInfo, content: WorkbookContent, inline: Boolean): Element = {
    val current = fullInfo.signals.contentSignal(content)
    (if inline then span(cls := "language-map-content") else div(cls := "language-map-content")).amend(
      child <-- current.map(Kind.of).distinct.map {
        case Kind.Code => CodeView(current.map {
          case code: LanguageMapContent.Code => Some(CodeView.authored(code))
          case _ => None
        }, codeLanguages(fullInfo, content), fullInfo.homepage.programmingLanguage,
          fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage, SnapCodeEditorConfig())
        // Until the kind switch replaces this element, other content is read as an image source.
        case Kind.Image => HtmlImageElement.content(fullInfo, current.map {
          case image: LanguageMapContent.Image => image
          case other => LanguageMapContent.Image(other.asString)
        }).getDomElement()
        case Kind.Text if inline => span(child <-- current.map(inlineText))
        case Kind.Text => div(child <-- current.map(text))
      }
    )
  }

  /** Content switching its kind is shown by a new element. */
  private enum Kind {
    case Text, Image, Code
  }

  private object Kind {
    def of(content: LanguageMapContent): Kind = content match {
      case _: LanguageMapContent.Text => Text
      case _: LanguageMapContent.Image => Image
      case _: LanguageMapContent.Code => Code
    }
  }

  /** The programming languages `content` has code for, in display order. */
  private def codeLanguages(fullInfo: FullInfo, content: WorkbookContent): Signal[Seq[ProgrammingLanguage]] = content match {
    case WorkbookContent.IdBasedContent(id) => fullInfo.signals.languageMapSignal(id).map(codeLanguages)
    case WorkbookContent.LanguageMapBasedContent(map) => Val(codeLanguages(map))
    case WorkbookContent.HardcodedContent(_) => Val(Nil)
    case WorkbookContent.CombinedContent(_) | _: WorkbookContent.NamedContent => Val(Nil)
  }

  private def codeLanguages(map: LanguageMap[?]): Seq[ProgrammingLanguage] = {
    val written = map.entries.collect { case LanguageMap.Entry(_, code: LanguageMapContent.Code) => code.programmingLanguage }.toSet
    AppLanguage.programmingLanguages.filter(written)
  }

  private def text(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, TextFormat.Markdown) => html("instruction-content markdown-content", MarkdownToHtml.transform(text))
    case LanguageMapContent.Text(text, TextFormat.Html) => html("instruction-content", text)
    case other => div(cls := "instruction-content", other.asString)
  }

  /** Text in one line in its declared format: Markdown without its block structure, HTML as authored, other text
    * literally.
    */
  def inlineText(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, TextFormat.Markdown) => InlineMarkdown.element(Val(text))
    case LanguageMapContent.Text(text, TextFormat.Html) => foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<span>$text</span>"))
    case other => span(other.asString)
  }

  private def html(classes: String, body: String): Element =
    foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<div class=\"$classes\">$body</div>"))
}
