package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveSvgElement
import it.evadid.homepage.webElements.HtmlAppElement
import org.scalajs.dom.SVGSVGElement

/** One tab of an [[HtmlTabbedElement]]: a description, not retained content. The tabbed element supplies `C`
  * (for example the answer an editor tab edits) and creates the content of the selected tab only.
  */
trait HtmlTabElement[-C] {
  /** Distinguishes the tab within its tabbed element and names its DOM ids. */
  def tabKey: String

  /** The tab's accessible name, also shown unless `showCaption` is false (an icon then stands for it). */
  def caption(context: C): Signal[String]
  def showCaption: Boolean = true
  def icon: Option[ReactiveSvgElement[SVGSVGElement]] = None

  /** Creates the tab's content when the tab is selected; unselecting it unmounts and releases the content. */
  def content(context: C): HtmlAppElement
}
