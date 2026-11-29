package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement

/** Eva's settings beside the editor: those of the selected language editor ([[EvaConfigControls]]), such as
  * whether its class diagram is shown.
  */
final class EditorConfigSideTab(selectedEditor: Signal[Option[HtmlAppElement]], labels: EvaEditorLabels) extends HtmlTabElement[Any] {
  override val tabKey: String = "eva-config"
  override def caption(context: Any): Signal[String] = labels.configTab

  override def content(context: Any): HtmlAppElement = HtmlAppElement(div(cls := "eva-config",
    child <-- selectedEditor.map {
      case Some(editor: EvaConfigControls) => editor.configControls
      case _ => p(cls := "eva-config__empty", child.text <-- labels.noSettings)
    }))
}
