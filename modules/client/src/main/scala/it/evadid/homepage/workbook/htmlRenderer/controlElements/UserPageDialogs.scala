package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo}
import it.evadid.homepage.webElements.basic.FullscreenDialog

/** The user's own pages as dialogs, opened from the user menu ([[DropdownMenuControl]]) or an editor: the settings page
  * ([[SettingsPage]]) and the account page ([[AccountPage]]), each in a [[FullscreenDialog]] above a fullscreen
  * element. Every page that can open them (workbook pages, [[it.evadid.homepage.webElements.editorPage.EditorPage]])
  * mounts them once.
  */
object UserPageDialogs {
  def apply(fullInfo: FullInfo): Seq[Modifier[HtmlElement]] = Seq(
    dialog(fullInfo, _.settingsShown, SettingsPage(fullInfo).element, fullInfo.displayControl.showSettings(false)),
    dialog(fullInfo, _.accountShown, AccountPage(fullInfo).element, fullInfo.displayControl.showAccount(false)))

  private def dialog(fullInfo: FullInfo, shown: AllDisplayInfo => Boolean, page: => Element, close: => Unit): Modifier[HtmlElement] =
    child.maybe <-- fullInfo.signals.display.map(shown).distinct.map(open => Option.when(open)(FullscreenDialog(page, () => close)))
}
