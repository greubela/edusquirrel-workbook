package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** Dragging items with pointer events, so mouse, touch and pen work alike (HTML5 drag and drop does not start on most
  * tablets). A press on a [[source]] becomes a drag once it moved past `threshold` pixels; the dragged element follows
  * the pointer (`pointer-drag--active`, moved by `--pointer-drag-x/y`) and lets it through to what lies below, so
  * [[under]] finds the drop target. Releasing calls `drop` with the dragged value and the release event; Escape or a
  * cancelled pointer abandons the drag. Bind [[documentBindings]] once on the element that owns the sources.
  */
final class PointerDrag[T](threshold: Double = PointerDrag.DefaultThreshold) {
  private case class Press(value: T, startX: Double, startY: Double, x: Double, y: Double, moved: Boolean)

  private val press = Var(Option.empty[Press])

  /** The value being dragged, once the press became a drag. */
  val dragged: Signal[Option[T]] = press.signal.map(_.filter(_.moved).map(_.value)).distinct

  /** The pointer in client coordinates while dragging. */
  val pointer: Signal[Option[(Double, Double)]] = press.signal.map(_.filter(_.moved).map(current => (current.x, current.y)))

  /** Makes the element a source dragging `value` while `enabled`; it follows the pointer while dragged. */
  def source(value: T, enabled: Signal[Boolean] = Val(true)): Modifier[HtmlElement] = Seq(
    cls("pointer-drag-source") <-- enabled,
    cls("pointer-drag--active") <-- press.signal.map(_.exists(current => current.moved && current.value == value)),
    styleProp("--pointer-drag-x") <-- offset(value).map((x, _) => s"${x}px"),
    styleProp("--pointer-drag-y") <-- offset(value).map((_, y) => s"${y}px"),
    onPointerDown.filter(event => event.button == 0 && !PointerDrag.startsInControl(event)).compose(_.withCurrentValueOf(enabled).collect { case (event, true) => event }) --> { event =>
      press.set(Some(Press(value, event.clientX, event.clientY, event.clientX, event.clientY, moved = false)))
    })

  private def offset(value: T): Signal[(Double, Double)] = press.signal.map {
    case Some(current) if current.moved && current.value == value => (current.x - current.startX, current.y - current.startY)
    case _ => (0.0, 0.0)
  }.distinct

  /** Follows the press anywhere in the document and calls `drop` on release after a drag. */
  def documentBindings(drop: (T, dom.PointerEvent) => Unit): Modifier[HtmlElement] = Seq(
    documentEvents(_.onPointerMove) --> { event =>
      press.update(_.map { current =>
        val moved = current.moved || math.hypot(event.clientX - current.startX, event.clientY - current.startY) > threshold
        current.copy(x = event.clientX, y = event.clientY, moved = moved)
      })
    },
    // Captured, since an enlarged content frame keeps the release from bubbling to the document (ContentFrame).
    documentEvents(_.onPointerUp.useCapture) --> { event =>
      val released = press.now()
      press.set(None)
      released.filter(_.moved).foreach(current => drop(current.value, event))
    },
    documentEvents(_.onPointerCancel) --> (_ => press.set(None)),
    documentEvents(_.onKeyDown).filter(_.key == "Escape") --> (_ => press.set(None)))
}

object PointerDrag {
  val DefaultThreshold = 6.0

  /** A press on a control inside a source (a text field, a button) uses the control and drags nothing. */
  private def startsInControl(event: dom.PointerEvent): Boolean = event.target match {
    case element: dom.Element => element.closest("input, textarea, select, button, [contenteditable]:not([contenteditable=\"false\"])") != null
    case _ => false
  }

  /** The innermost element matching `selector` under the client point (`x`, `y`). */
  def under(x: Double, y: Double, selector: String): Option[dom.Element] =
    Option(dom.document.elementFromPoint(x, y)).flatMap(element => Option(element.closest(selector)))

  /** The insertion point among `items` (vertical list) for the client height `y`: before the first item whose middle
    * lies below it, else after the last.
    */
  def insertionIndex(items: Seq[dom.Element], y: Double): Int =
    items.indexWhere { item =>
      val rect = item.getBoundingClientRect()
      y < rect.top + rect.height / 2
    } match {
      case -1 => items.size
      case index => index
    }

  /** The insertion point among `items` laid out in wrapping rows (left to right, then top to bottom) for the client
    * point (`x`, `y`): before the first item in a lower row, or in the point's row with its middle right of `x`, else
    * after the last. A vertical list uses [[insertionIndex]]: its items span the width, so only the height decides.
    */
  def insertionIndexInRows(items: Seq[dom.Element], x: Double, y: Double): Int =
    items.indexWhere { item =>
      val rect = item.getBoundingClientRect()
      y < rect.top || (y <= rect.bottom && x < rect.left + rect.width / 2)
    } match {
      case -1 => items.size
      case index => index
    }
}
