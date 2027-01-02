package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.workbook.interactions.programming.forms.ShownCode
import com.raquo.laminar.DomApi
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId}
import it.evadid.workbook.elements.{ContentView, DrawingSource, WorkbookContent}
import it.evadid.core.util.text.MarkdownToHtml
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown

/** The one rendering of [[WorkbookContent]] for the current languages, wherever a block of content is shown (content
  * displays, choice options): text in its declared format (plain, Markdown, HTML), images in an [[HtmlImageElement]],
  * code in a [[CodeView]], derived content in its view ([[DerivedContentView]]) under its name. Everything but text lies
  * in a [[ContentFrame]], so it can be shown large. Renderers call this instead of
  * converting content themselves; items show it as a [[WorkbookContentPreview]].
  */
object WorkbookContentView {

  def apply(fullInfo: FullInfo, contentId: LanguageMapContentId): Element = apply(fullInfo, WorkbookContent(contentId))

  /** `content` as a block; with `inline`, text is one line ([[inlineText]]) in a span, so it fits inside an item or control. */
  def apply(fullInfo: FullInfo, content: WorkbookContent, inline: Boolean = false): Element = content match {
    case derived: WorkbookContent.DerivedContent =>
      val shownName = name(fullInfo, derived.label)
      div(cls := "workbook-content workbook-content--derived",
        div(cls := "workbook-content__label", child.text <-- shownName),
        ContentFrame(fullInfo, shownName, div(cls := s"workbook-content__${boxOf(derived.view)}",
          DerivedContentView(DerivedContentView.Sources(fullInfo), derived.view, shownName))))
    case other => languageMapContent(fullInfo, other, inline)
  }

  /** `content` as one step of a [[it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepsView]], whose
    * frame already offers to show it large: a board has a border of its own, other derived content gets the steps'.
    */
  def step(fullInfo: FullInfo, content: WorkbookContent): Element = content match {
    case derived: WorkbookContent.DerivedContent =>
      val view = DerivedContentView(DerivedContentView.Sources(fullInfo), derived.view, name(fullInfo, derived.label))
      if boxOf(derived.view) == "drawing" then view else div(cls := "step-panel__frame", view)
    case other => languageMapContent(fullInfo, other, inline = false)
  }

  /** The text of a derived content's name. */
  def name(fullInfo: FullInfo, label: WorkbookContent): Signal[String] = fullInfo.signals.textSignal(label).distinct

  /** How a view takes room: a board fills a box of fixed height, other views take what they need. */
  private[displayRenderer] def boxOf(view: ContentView): String = view match {
    case ContentView.Drawing(DrawingSource.Fixed(_) | DrawingSource.TargetOf(_, _) | DrawingSource.DrawnBy(_), _) => "drawing"
    case _ => "view"
  }

  /** Language-map content: text, code or an image. */
  private def languageMapContent(fullInfo: FullInfo, content: WorkbookContent, inline: Boolean): Element = {
    val current = fullInfo.signals.contentSignal(content)

    // Code and images can be shown large; inline content lies in an item, which frames it itself.
    def framed(element: Element): Element =
      if inline then element else ContentFrame(fullInfo, Val(""), element)

    (if inline then span(cls := "language-map-content") else div(cls := "language-map-content")).amend(
      child <-- current.map(Kind.of).distinct.map {
        case Kind.Code => framed(CodeView(current.map {
          case code: LanguageMapContent.Code => Some(ShownCode.authored(code))
          case _ => None
        }, fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, SnapCodeEditorConfig()))
        // Until the kind switch replaces this element, other content is read as an image source.
        case Kind.Image => framed(HtmlImageElement(fullInfo, current.map(LanguageMapContent.Image.of)).getDomElement())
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

  private def text(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, TextFormat.Markdown) => html("instruction-content markdown-content", MarkdownToHtml.transform(text))
    case LanguageMapContent.Text(text, TextFormat.Html) => html("instruction-content", text)
    // Plain text is marked, so a view can keep its line breaks (e.g. a hint, `.feedback-hint-text`).
    case other => div(cls := "instruction-content instruction-content--plain", other.asString)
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
