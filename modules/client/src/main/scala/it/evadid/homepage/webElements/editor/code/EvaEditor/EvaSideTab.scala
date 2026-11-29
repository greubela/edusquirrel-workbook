package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement
import it.evadid.homepage.webElements.editor.code.EditorAppearance

/** A side tab Eva adds beside itself. Its content shares Eva's appearance (shell, colors, light or dark theme), so
  * settings and console look like part of the editor.
  */
trait EvaSideTab extends HtmlTabElement[Any] {
  def appearance: EditorAppearance

  /** The tab's controls, placed in Eva's shell. */
  protected def body: Modifier[HtmlElement]

  final override def content(context: Any): HtmlAppElement =
    HtmlAppElement(div(cls := "eva-side-tab editor-appearance", dataAttr("editor-theme") <-- appearance.theme, body))
}
