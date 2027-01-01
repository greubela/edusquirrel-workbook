package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.InteractionEditorLabel
import org.scalajs.dom

/** A preview that opens its fullscreen editor when clicked; hovering it says so. The preview's own controls (enlarging
  * it) act as they are. It is a shortcut for the pointer: a button beside it opens the editor by keyboard.
  */
object ClickToEdit {
  /** `preview`, opening what `editor` creates then. */
  def apply(fullInfo: FullInfo, preview: Modifier[HtmlElement], editor: () => HtmlAppElement): Element =
    div(cls := "click-to-edit", preview,
      span(cls := "click-to-edit__overlay", aria.hidden := true,
        span(cls := "click-to-edit__label", UiIcon.Edit.element,
          span(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.Editor("ClickToEdit"))))),
      onClick.filter(event => Option(event.target.asInstanceOf[dom.Element].closest("button, a, [role=button]")).isEmpty) -->
        (_ => fullInfo.displayControl.setFullscreen(editor())))
}
