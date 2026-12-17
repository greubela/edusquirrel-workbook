package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.HtmlAppElement

/** Eva's settings beside the editor: those of the selected language editor ([[EvaConfigControls]]), such as the
  * class diagram's private members, as radio buttons. The Snap editor has none: it shows what editing the program needs.
  */
final class EditorConfigSideTab(selectedEditor: Signal[Option[HtmlAppElement]], labels: EvaEditorLabels) extends EvaSideTab {
  override val tabKey: String = "eva-config"

  override def caption(context: Any): Signal[String] = labels.configTab

  override def icon: UiIcon = UiIcon.Settings

  /** The form groups each setting's radio buttons by their name, apart from those of other forms on the page. */
  override protected def body: Modifier[HtmlElement] = child <-- selectedEditor.map {
    case Some(editor: EvaConfigControls) => form(cls := "eva-settings", onSubmit.preventDefault --> (_ => ()), editor.configControls)
    case _ => p(child.text <-- labels.noSettings)
  }
}
