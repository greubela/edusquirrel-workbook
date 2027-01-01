package it.evadid.homepage.webElements.sitePage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.startup.SitePages
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.controlElements.{DropdownMenuControl, LanguageSelectionLine, SettingsSideTab, UserPageDialogs}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookContentLabel}
import it.evadid.workbook.content.{SiteEditor, SiteRoute}

/** The frame of the site's pages besides the catalogue and the workbooks ([[SitePages]]): the editor pages, the class
  * overview and the grading page. A thin bar (back link, title, what else the page names, user menu, page languages)
  * above the main area, which fills the window as a workbook's fullscreen editor does and scrolls a taller page. Styles:
  * `homepage/css/site-page.css`.
  */
object SitePage {
  /** A text of the site pages' own language map (`resources/languageMaps/eva/sitePage`). */
  def label(fullInfo: FullInfo, key: String): Signal[String] = fullInfo.signals.textSignal(WorkbookContentLabel.SitePage(key))

  /** The link at a page's start, which leads back to the page `to`. */
  final case class Back(to: SiteRoute, label: Signal[String])

  /** The link back to the catalogue. */
  def toCatalogue(fullInfo: FullInfo): Back = Back(SiteRoute.Catalogue, label(fullInfo, "back"))

  /** The page: `title` and `rest` follow the link `back`, if it has one; `main` fills the area below. `page`
    * is the page itself where it is one the user menu's navigation names ([[SiteRoute.navigation]]), which then leaves it out.
    */
  def apply(fullInfo: FullInfo, page: Option[SiteRoute], back: Option[Back], title: Signal[String], rest: Seq[Modifier[HtmlElement]],
      main: Element): HtmlElement =
    div(cls := "site-page",
      UserPageDialogs(fullInfo),
      headerTag(cls := "site-page__bar",
        back.map(link => a(cls := "site-page__back", href := SitePages.url(link.to.href), "← ", text <-- link.label)),
        h1(cls := "site-page__title", text <-- title),
        rest,
        div(cls := "site-page__end",
          // Without a workbook of its own on show, the menu has only the user's section ([[DropdownMenuControl]]).
          child <-- fullInfo.signals.user.map(user => DropdownMenuControl(fullInfo, page, None, user).getDomElement()),
          LanguageSelectionLine(fullInfo).getDomElement())),
      mainTag(cls := "site-page__main", main))

  /** The page of a free `editor` (`page`), titled by its page ([[SiteEditor.title]]), as no task: its shell has only the editor's own tabs and
    * the settings. Where the address named an exercise that was not found (`missing`), the bar says so.
    */
  def free(fullInfo: FullInfo, page: SiteEditor, missing: Boolean, editor: Editor[?]): HtmlElement =
    apply(fullInfo, Some(SiteRoute.Editor(page)), Some(toCatalogue(fullInfo)), fullInfo.signals.textSignal(page.title),
      Option.when(missing)(span(cls := "site-page__notice", role := "status", text <-- label(fullInfo, "exerciseNotFound"))).toSeq,
      EditorShell(editor, None, Nil, SettingsSideTab.of(fullInfo, editor), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")),
        None).getDomElement())
}
