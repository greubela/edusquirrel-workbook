package it.evadid.homepage.webElements.editorPage

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.startup.SitePages
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.controlElements.{DropdownMenuControl, LanguageSelectionLine, SettingsSideTab, UserPageDialogs}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.content.{SiteEditor, SiteRoute}

/** The frame of a page that shows one editor on its own (`homepage/editor/…`, [[SitePages]]): a thin bar (back link,
  * title, what else the page names, user menu, page languages) above the editor, which fills the window as a workbook's fullscreen
  * editor does. Styles: `homepage/css/editor-page.css`.
  */
object EditorPage {
  /** A text of the editor pages' own language map (`resources/languageMaps/eva/editorPage`). */
  def label(fullInfo: FullInfo, key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId("editorPage/" + key))

  /** The page: `back` leads to the address `backHref` (relative to the site's root); `title` and `rest` follow it. `page`
    * is the page itself where it is one the user menu's navigation names ([[SiteRoute.navigation]]), which then leaves it out.
    */
  def apply(fullInfo: FullInfo, page: Option[SiteRoute], backHref: String, back: Signal[String], title: Signal[String], rest: Seq[Modifier[HtmlElement]],
      editor: Element): HtmlElement =
    div(cls := "editor-page",
      UserPageDialogs(fullInfo),
      headerTag(cls := "editor-page__bar",
        a(cls := "editor-page__back", href := SitePages.url(backHref), "← ", text <-- back),
        h1(cls := "editor-page__title", text <-- title),
        rest,
        div(cls := "editor-page__end",
          // Without a workbook of its own on show, the menu has only the user's section ([[DropdownMenuControl]]).
          child <-- fullInfo.signals.user.map(user => DropdownMenuControl(fullInfo, page, None, user).getDomElement()),
          LanguageSelectionLine(fullInfo).getDomElement())),
      mainTag(cls := "editor-page__editor", editor))

  /** The page of a free `editor` (`page`), titled by the label `title`, as no task: its shell has only the editor's own tabs and
    * the settings. Where the address named an exercise that was not found (`missing`), the bar says so.
    */
  def free(fullInfo: FullInfo, page: SiteEditor, title: String, missing: Boolean, editor: Editor[?]): HtmlElement =
    apply(fullInfo, Some(SiteRoute.Editor(page)), SiteRoute.Catalogue.href, label(fullInfo, "back"), label(fullInfo, title),
      Option.when(missing)(span(cls := "editor-page__notice", role := "status", text <-- label(fullInfo, "exerciseNotFound"))).toSeq,
      EditorShell(editor, None, Nil, SettingsSideTab.of(fullInfo, editor), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")),
        None).getDomElement())
}
