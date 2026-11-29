package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcons
import it.evadid.homepage.webElements.HtmlAppElement

/** Eva's settings beside the editor: those of the selected language editor ([[EvaConfigControls]]), such as
  * whether its class diagram is shown.
  */
final class EditorConfigSideTab(selectedEditor: Signal[Option[HtmlAppElement]], labels: EvaEditorLabels) extends EvaSideTab {
  override val tabKey: String = "eva-config"
  override def caption(context: Any): Signal[String] = labels.configTab
  override def icon: UiIcons.Icon = UiIcons.settings

  override protected def body: Modifier[HtmlElement] = child <-- selectedEditor.map {
    case Some(editor: EvaConfigControls) => editor.configControls
    case _ => p(child.text <-- labels.noSettings)
  }
}
