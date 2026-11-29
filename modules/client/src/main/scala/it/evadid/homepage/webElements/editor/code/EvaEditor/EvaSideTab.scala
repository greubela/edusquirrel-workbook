package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement

/** A side tab Eva adds beside itself; its controls stack in one `eva-side-tab` layout. The side panel supplies the
  * editor's appearance and theme.
  */
trait EvaSideTab extends HtmlTabElement[Any] {
  /** The tab's controls. */
  protected def body: Modifier[HtmlElement]

  final override def content(context: Any): HtmlAppElement = HtmlAppElement(div(cls := "eva-side-tab", body))
}
