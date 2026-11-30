package it.evadid.homepage.webElements.editor.abstractions

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement

trait SimpleWebEditor[T, C <: WebEditorConfig] extends HtmlAppElement {

  def underlyingVar: Var[T]

  def config: Var[C]

  def editorId: String = this.getClass.getSimpleName.toLowerCase

  /** Tabs this editor adds to its side panel, such as Eva's settings and console; none by default. */
  def sideTabs: Seq[HtmlTabElement[Any]] = Nil

  /** Keys of side tabs ([[HtmlTabElement.tabKey]]) the editor asks its side panel to show, e.g. after a user action. */
  def sideTabRequests: EventStream[String] = EventStream.empty

}
