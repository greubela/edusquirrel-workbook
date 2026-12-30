package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.webElements.editor.abstractions.{Editor, EditorSettings}

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.workbook.abstractions.WorkbookLabel

/** The last tab beside a fullscreen editor ([[it.evadid.homepage.webElements.editor.EditorShell]]): the editor's
  * `settings` from the user's settings page ([[SettingsPage.sectionsOf]]), the same rows changing the same settings.
  */
final class SettingsSideTab(fullInfo: FullInfo, settings: EditorSettings) extends HtmlTabElement[Any] {
  override def tabKey: String = SettingsSideTab.key

  override def caption(context: Any): Signal[String] = fullInfo.signals.textSignal(WorkbookLabel.UserMenu("Settings"))

  override def icon: UiIcon = UiIcon.Settings

  override def content(context: Any): HtmlAppElement = HtmlAppElement(SettingsPage(fullInfo).sectionsOf(settings))
}

object SettingsSideTab {
  val key: String = "editor-settings"

  /** The Settings tab of `editor`; none for an editor without settings. */
  def of(fullInfo: FullInfo, editor: Editor[?]): Option[SettingsSideTab] = editor.settings.map(SettingsSideTab(fullInfo, _))
}
