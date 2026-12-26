package it.evadid.homepage.webElements.basic

import com.raquo.airstream.ownership.{Owner, Subscription}
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.concurrent.{Future, Promise}
import scala.scalajs.js

/** Turns for drawing previews (turtle boards, Snap images), so that a section full of them neither blocks the page
  * nor waits for previews far below ([design](../../../../../../../../../docs/architecture/deferred-previews.md)): one preview draws
  * per browser task, those near the visible area first, the others in idle time afterwards, so that the page ends up
  * complete for printing and the browser's find.
  *
  * Nearness comes from one shared `IntersectionObserver`, which also reports each preview's size, so that drawing
  * needs no layout of its own. Without one (e.g. in jsdom) every preview counts as near.
  */
object PreviewTurns {

  /** A preview's size in CSS pixels when its turn came; 0 where it is not laid out. */
  final case class Size(width: Double, height: Double)

  private final class Waiting(val element: dom.Element, val turn: Promise[Size])

  private final case class Queue(waiting: Vector[Waiting] = Vector.empty, near: Set[dom.Element] = Set.empty,
      sizes: Map[dom.Element, Size] = Map.empty, scheduled: Boolean = false)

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

  /** Completes with `element`'s size when it may draw; never while `owner` is killed first (e.g. it unmounted). */
  def turnFor(element: dom.Element, owner: Owner): Future[Size] = {
    val waiting = Waiting(element, Promise[Size]())
    queue.update(state => state.copy(waiting = state.waiting :+ waiting))
    observer.foreach(_.observe(element))
    new Subscription(owner, () => if !waiting.turn.isCompleted then leave(waiting))
    // A mount runs inside an Airstream transaction, which applies the update above only when it ends.
    js.timers.setTimeout(0)(schedule())
    waiting.turn.future
  }

  private def leave(waiting: Waiting): Unit = {
    observer.foreach(_.unobserve(waiting.element))
    queue.update(state => state.copy(waiting = state.waiting.filterNot(_ eq waiting), near = state.near - waiting.element,
      sizes = state.sizes - waiting.element))
  }

  /** Grants the next turn in a later task: a near preview in the next one, else one in idle time. Runs only in
    * browser callbacks, outside Airstream transactions, so that the queue it reads is current.
    */
  private def schedule(): Unit = {
    val state = queue.now()
    if !state.scheduled && state.waiting.nonEmpty then {
      queue.update(_.copy(scheduled = true))
      if nearOne(state).isDefined then js.timers.setTimeout(0)(grant())
      else idle(() => grant())
    }
  }

  private def nearOne(state: Queue): Option[Waiting] =
    if observer.isEmpty then state.waiting.headOption else state.waiting.find(waiting => state.near(waiting.element))

  private def grant(): Unit = {
    val state = queue.now()
    queue.update(_.copy(scheduled = false))
    nearOne(state).orElse(state.waiting.headOption).foreach { waiting =>
      val size = state.sizes.getOrElse(waiting.element, Size(0, 0))
      leave(waiting)
      waiting.turn.trySuccess(size)
    }
    schedule()
  }

  private def idle(run: () => Unit): Unit =
    if js.typeOf(js.Dynamic.global.requestIdleCallback) == "function" then
      js.Dynamic.global.requestIdleCallback((() => run()): js.Function0[Unit])
    else js.timers.setTimeout(50)(run())
}
