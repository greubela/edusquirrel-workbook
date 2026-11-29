package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement

/** One tab of an [[HtmlTabbedElement]]: a description, not retained content. The tabbed element supplies `C`
  * (for example the answer an editor tab edits) and creates the content of the selected tab only.
  */
trait HtmlTabElement[-C] {
  /** Distinguishes the tab within its tabbed element and names its DOM ids. */
  def tabKey: String

  /** The tab's accessible name, shown beside its icon unless `showCaption` is false; narrow tab lists show it for
    * the selected tab only.
    */
  def caption(context: C): Signal[String]
  def showCaption: Boolean = true
  /** Every tab has an icon: an inline SVG from [[UiIcons]] or a language's logo shipped with the workbook. */
  def icon: UiIcons.Icon

  /** Creates the tab's content when the tab is selected; unselecting it unmounts and releases the content. */
  def content(context: C): HtmlAppElement
}
