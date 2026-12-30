package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement

/** `content` in full screen as a modal dialog ([[ModalDialog]]) with a close button: the page's fullscreen element
  * ([[ofPage]]) and user pages. Escape and the button ask `close`; a click beside it only
  * with `dismissOnOutsideClick`.
  */
object FullscreenDialog {
  /** The page's fullscreen element ([[it.evadid.homepage.control.model.AllDisplayInfo.fullscreenElement]]) in the dialog,
    * mounted only while one is shown, on every page that opens editors in full screen (the workbook, the class overview).
    * A click beside it closes it only where the element allows ([[HtmlAppElement.dismissOnOutsideClick]]).
    */
  def ofPage(fullInfo: FullInfo): Modifier[HtmlElement] =
    child.maybe <-- fullInfo.signals.display.map(_.fullscreenElement).distinct.map(_.map(element =>
      FullscreenDialog(element.getDomElement(), () => fullInfo.displayControl.closeFullscreen(), element.dismissOnOutsideClick)))

  def apply(content: Element, close: () => Unit, dismissOnOutsideClick: Boolean = false): Element =
    dialogTag(
      cls := "fullscreen-overlay-dialog",
      ModalDialog.whileMounted(close, dismissOnOutsideClick),
      div(cls("fullscreen-content-container"), content),
      button(
        typ := "button",
        cls := "fullscreen-close-button",
        aria.label := "Exit full screen",
        title := "Exit full screen",
        UiIcon.Close.element,
        onClick --> (_ => close())
      )
    )
}
