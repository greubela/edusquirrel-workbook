package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*

/** `content` in full screen as a modal dialog ([[ModalDialog]]) with a close button: the page's fullscreen element and
  * user pages, and an editor opened above the class overview. Escape and the button ask `close`; a click beside it only
  * with `dismissOnOutsideClick`.
  */
object FullscreenDialog {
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
