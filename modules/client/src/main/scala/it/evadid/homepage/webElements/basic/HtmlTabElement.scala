package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement

/** One tab of an [[HtmlTabbedElement]]: a description, not retained content. The tabbed element supplies `C`
  * (for example the answer an editor tab edits) and creates the content of the selected tab only.
  */
trait HtmlTabElement[-C] {
  /** Distinguishes the tab within its tabbed element and names its DOM ids. */
  def tabKey: String

  /** The tab's accessible name, shown beside its icon; where the captions do not fit, only the selected tab shows
    * its caption.
    */
  def caption(context: C): Signal[String]

  /** Every tab has an icon from the workbook's icon files ([[UiIcon]]). */
  def icon: UiIcon

  /** What the tab shows of its content's state beside its caption, such as a count; nothing by default. */
  def mark: Modifier[HtmlElement] = emptyMod

  /** Creates the tab's content when the tab is selected; unselecting it unmounts and releases the content. */
  def content(context: C): HtmlAppElement
}

object HtmlTabElement {
  /** A tab that needs no context: `content` is created whenever the tab is selected. */
  def of(key: String, tabIcon: UiIcon, tabCaption: Signal[String], content: () => Element): HtmlTabElement[Any] = {
    val created = content
    new HtmlTabElement[Any] {
      override def tabKey: String = key
      override def caption(context: Any): Signal[String] = tabCaption
      override def icon: UiIcon = tabIcon
      override def content(context: Any): HtmlAppElement = HtmlAppElement(created())
    }
  }
}
