package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** A native `<dialog>` shown modally while it is mounted: opened on mount, closed on unmount, the page's scrolling
  * locked meanwhile ([[PageScrollLock]]). Escape (the dialog's `cancel` event) does not close it natively but asks
  * `close`, the owner's transition that unmounts it, in every dialog. A click beside the dialog (on its backdrop) asks
  * `close` only where the owner opts in with `dismissOnOutsideClick`, never for a dialog with input. See
  * `docs/architecture/editor-building-blocks.md` (E3).
  */
object ModalDialog {
  def whileMounted(close: () => Unit, dismissOnOutsideClick: Boolean = false): Modifier[HtmlElement] = Seq(
    new EventProp[dom.Event]("cancel") --> { event =>
      event.preventDefault()
      event.stopPropagation()
      close()
    },
    onClick --> { (event: dom.MouseEvent) =>
      if dismissOnOutsideClick && outside(event) then close()
    },
    onMountCallback(context => context.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
    onUnmountCallback { node =>
      node.ref.asInstanceOf[dom.html.Dialog].close()
      PreviewTurns.dialogCloses()
    },
    PageScrollLock.whileMounted)

  /** Whether a click on the dialog landed beside its box, on the backdrop. */
  private def outside(event: dom.MouseEvent): Boolean = {
    val rect = event.currentTarget.asInstanceOf[dom.html.Element].getBoundingClientRect()
    event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom
  }
}
