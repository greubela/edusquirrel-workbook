package it.evadid.homepage.webElements.basic

import com.raquo.airstream.ownership.{Owner, Subscription}
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.concurrent.{Future, Promise}
import scala.scalajs.js

/** Turns for drawing previews (turtle images and boards, Snap images, shown code), so that a section full of them
  * neither blocks the page nor waits for previews far below
  * ([design](../../../../../../../../../docs/architecture/deferred-previews.md)): one preview draws per browser task,
  * those in sight first, the others in idle time afterwards, so that the page ends up complete for printing and the
  * browser's find. Work that only improves a preview already drawn (a turtle image becoming its board) takes idle turns
  * while the preview is in sight ([[idleTurnFor]]).
  *
  * A preview is in sight when it is near the visible area and no open dialog covers it. Nearness comes from one shared
  * `IntersectionObserver`, which also reports each preview's size, so that drawing needs no layout of its own. Without
  * one (e.g. in jsdom) every preview counts as near.
  */
object PreviewTurns {

  /** A preview's size in CSS pixels when its turn came; 0 where it is not laid out. */
  final case class Size(width: Double, height: Double)

  /** `improving`: the preview is drawn already; it waits for an idle turn while in sight ([[idleTurnFor]]). */
  private final class Waiting(val element: dom.Element, val turn: Promise[Size], val improving: Boolean)

  /** `observed`: the elements the observer reports on, released once no turn waits for them ([[schedule]]). */
  private final case class Queue(waiting: Vector[Waiting] = Vector.empty, near: Set[dom.Element] = Set.empty,
      sizes: Map[dom.Element, Size] = Map.empty, observed: Set[dom.Element] = Set.empty, scheduled: Boolean = false)

  private val queue = Var(Queue())

  /** How far beyond the visible area a preview counts as near: one viewport height above and below. */
  private val nearMargin = "100% 0px 100% 0px"

  private val observer: Option[dom.IntersectionObserver] =
    Option.when(js.typeOf(js.Dynamic.global.IntersectionObserver) == "function") {
      new dom.IntersectionObserver((entries, _) => {
        queue.update(current => entries.foldLeft(current) { (state, entry) =>
          val size = Size(entry.boundingClientRect.width, entry.boundingClientRect.height)
          state.copy(near = if entry.isIntersecting then state.near + entry.target else state.near - entry.target,
            sizes = state.sizes.updated(entry.target, size))
        })
        schedule()
      }, js.Dynamic.literal(rootMargin = nearMargin).asInstanceOf[dom.IntersectionObserverInit])
    }

  /** Schedules when a dialog closes, which uncovers the page behind it (`close` does not bubble, so it is caught on its
    * way down). It starts with the first turn asked for, not with this object: in tests that turn may come after the
    * page's document is gone, and an object that fails to start is kept without its listener.
    */
  private lazy val scheduleOnClose: Unit =
    dom.document.addEventListener("close", (_: dom.Event) => schedule(), useCapture = true)

  /** Completes with `element`'s size when it may draw; never while `owner` is killed first (e.g. it unmounted). */
  def turnFor(element: dom.Element, owner: Owner): Future[Size] = enqueue(element, owner, improving = false)

  /** Completes with `element`'s size in idle time while it is in sight, for work that improves a preview already drawn;
    * never while `owner` is killed first.
    */
  def idleTurnFor(element: dom.Element, owner: Owner): Future[Size] = enqueue(element, owner, improving = true)

  private def enqueue(element: dom.Element, owner: Owner, improving: Boolean): Future[Size] = {
    scheduleOnClose
    val waiting = Waiting(element, Promise[Size](), improving)
    queue.update(state => state.copy(waiting = state.waiting :+ waiting, observed = state.observed + element))
    observer.foreach(_.observe(element))
    new Subscription(owner, () => if !waiting.turn.isCompleted then leave(waiting))
    // A mount runs inside an Airstream transaction, which applies the update above only when it ends.
    js.timers.setTimeout(0)(schedule())
    waiting.turn.future
  }

  /** Removes `waiting`; its element keeps its nearness and size while it waits for another turn (its image drawn, its
    * board next). The observer lets it go in the next [[schedule]], which runs outside Airstream transactions.
    */
  private def leave(waiting: Waiting): Unit =
    queue.update { state =>
      val rest = state.waiting.filterNot(_ eq waiting)
      if rest.exists(_.element eq waiting.element) then state.copy(waiting = rest)
      else state.copy(waiting = rest, near = state.near - waiting.element, sizes = state.sizes - waiting.element)
    }

  /** Grants the next turn in a later task: a preview in sight in the next one, else one in idle time. Runs only in
    * browser callbacks, outside Airstream transactions, so that the queue it reads is current. With only improvements
    * out of sight waiting, nothing is scheduled until one comes into sight.
    */
  private def schedule(): Unit = {
    val released = queue.now().observed -- queue.now().waiting.map(_.element)
    if released.nonEmpty then {
      observer.foreach(observing => released.foreach(observing.unobserve))
      queue.update(state => state.copy(observed = state.observed -- released))
    }
    val state = queue.now()
    if !state.scheduled then
      if next(state, idle = false).isDefined then {
        queue.update(_.copy(scheduled = true))
        js.timers.setTimeout(0)(grant(idle = false))
      } else if next(state, idle = true).isDefined then {
        queue.update(_.copy(scheduled = true))
        IdleTask(() => grant(idle = true))
      }
  }

  /** Who draws next: a preview in sight; in idle time also an improvement in sight, then a preview out of sight. One the
    * observer has not reported on yet waits for its report, which schedules again: its size is not known before.
    */
  private def next(state: Queue, idle: Boolean): Option[Waiting] = {
    val (improving, drawing) = state.waiting.partition(_.improving)
    val inSight = (waiting: Waiting) => (observer.isEmpty || state.near(waiting.element)) && !covered(waiting.element)
    val measured = (waiting: Waiting) => observer.isEmpty || state.sizes.contains(waiting.element)
    drawing.find(inSight).orElse(Option.when(idle)(improving.find(inSight).orElse(drawing.find(measured))).flatten)
  }

  /** Whether an open dialog of `element`'s document covers it: the app opens its dialogs modally (`ModalDialog`), hiding
    * the page behind them. Read from the element's own document, which a turn can outlive in tests.
    */
  private def covered(element: dom.Element): Boolean =
    element.ownerDocument.querySelectorAll("dialog[open]").exists(dialog => !dialog.contains(element))

  private def grant(idle: Boolean): Unit = {
    val state = queue.now()
    queue.update(_.copy(scheduled = false))
    next(state, idle).foreach { waiting =>
      val size = state.sizes.getOrElse(waiting.element, Size(0, 0))
      leave(waiting)
      waiting.turn.trySuccess(size)
    }
    schedule()
  }
}
