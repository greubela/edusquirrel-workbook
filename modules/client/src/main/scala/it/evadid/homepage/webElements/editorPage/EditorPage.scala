package it.evadid.homepage.webElements.editorPage

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.startup.SitePages
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine

/** The frame of a page that shows one editor on its own (`homepage/editor/…`, [[SitePages]]): a thin bar (back link,
  * title, what else the page names, page languages) above the editor, which fills the window as a workbook's fullscreen
  * editor does. Styles: `homepage/css/editor-page.css`.
  */
object EditorPage {
  /** A text of the editor pages' own language map (`resources/languageMaps/eva/editorPage`). */
  def label(fullInfo: FullInfo, key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId("editorPage/" + key))

  /** The page: `back` leads to the address `backHref` (relative to the site's root); `title` and `rest` follow it. */
  def apply(fullInfo: FullInfo, backHref: String, back: Signal[String], title: Signal[String], rest: Seq[Modifier[HtmlElement]],
      editor: Element): HtmlElement =
    div(cls := "editor-page",
      headerTag(cls := "editor-page__bar",
        a(cls := "editor-page__back", href := SitePages.url(backHref), "← ", text <-- back),
        h1(cls := "editor-page__title", text <-- title),
        rest,
        LanguageSelectionLine(fullInfo).getDomElement()),
      mainTag(cls := "editor-page__editor", editor))
}
