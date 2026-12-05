package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** A native `<dialog>` shown modally while it is mounted: opened on mount, closed on unmount, the page's scrolling
  * locked meanwhile ([[PageScrollLock]]). Escape (the dialog's `cancel` event) does not close it natively but asks
  * `close`, the owner's transition that unmounts it.
  */
object ModalDialog {
  def whileMounted(close: () => Unit): Modifier[HtmlElement] = Seq(
    new EventProp[dom.Event]("cancel") --> { event =>
      event.preventDefault()
      event.stopPropagation()
      close()
    },
    onMountCallback(context => context.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
    onUnmountCallback(node => node.ref.asInstanceOf[dom.html.Dialog].close()),
    PageScrollLock.whileMounted)
}
