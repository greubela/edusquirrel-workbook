package it.evadid.homepage.webElements

import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner

import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import org.scalajs.dom
import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import scala.util.Try

/** DOM queries and user actions for editor suites: elements are found by what a learner sees and driven by real events. */
trait UiDomSuite extends EditorDomSuite {
  /** Fixed tabs that are selected by a click, the first one initially, as an owner keeps them. */
  def selectableTabs[C, T <: basic.HtmlTabElement[C]](tabs: Seq[T], context: C, label: Signal[String]): basic.HtmlTabbedElement[C, T] =
    selectableTabs(Val(tabs), context, label)

  /** Tabs that are selected by a click, as an owner keeps them; the first one while the chosen one is not among them. */
  def selectableTabs[C, T <: basic.HtmlTabElement[C]](tabs: Signal[Seq[T]], context: C, label: Signal[String]): basic.HtmlTabbedElement[C, T] = {
    val chosen = Var(Option.empty[T])
    basic.HtmlTabbedElement(tabs, context, chosen.signal.combineWith(tabs).map((choice, all) => choice.filter(all.contains).orElse(all.headOption)),
      tab => chosen.set(Some(tab)), label)
  }

  /** What `signal` holds now, observed once. */
  def current[A](signal: Signal[A]): A = {
    val owner = new ManualOwner
    val value = signal.observe(using owner).now()
    owner.killSubscriptions()
    value
  }

  override protected def jsdomGlobals: List[String] = super.jsdomGlobals ++ List("HTMLElement", "HTMLCanvasElement",
    "HTMLImageElement", "HTMLAnchorElement", "SVGElement", "Text", "Event", "MouseEvent", "KeyboardEvent", "DragEvent",
    "DOMParser", "XMLSerializer", "localStorage", "getComputedStyle")

  /** Mounts `element`, runs `body` with its DOM node and always unmounts afterwards. */
  protected def mounted[T](element: Element)(body: dom.Element => T): T = {
    val unmount = mount(element)
    try body(element.ref) finally unmount()
  }

  /** Mounts `element` until `body`'s future completes. */
  protected def mountedAsync[T](element: Element)(body: dom.Element => Future[T]): Future[T] = {
    val unmount = mount(element)
    val result = Try(body(element.ref)).fold(Future.failed, identity)
    result.transform { outcome => unmount(); outcome }(using ExecutionContext.global)
  }

  protected def all(root: dom.Element, selector: String): List[dom.Element] =
    root.querySelectorAll(selector).toList

  protected def one(root: dom.Element, selector: String): dom.Element =
    Option(root.querySelector(selector)).getOrElse(fail(s"no element matches $selector"))

  /** Elements matching `selector` whose visible text contains `text`. */
  protected def withText(root: dom.Element, selector: String, text: String): List[dom.Element] =
    all(root, selector).filter(_.textContent.contains(text))

  protected def buttonNamed(root: dom.Element, text: String): dom.html.Button =
    withText(root, "button", text).headOption.getOrElse(fail(s"no button shows '$text' in: ${root.textContent.take(400)}"))
      .asInstanceOf[dom.html.Button]

  /** Clicks like a user; SVG shapes have no click() and receive a dispatched click event. */
  protected def click(element: dom.Element): Unit =
    if js.typeOf(element.asInstanceOf[js.Dynamic].click) == "function" then element.asInstanceOf[dom.html.Element].click()
    else dispatch(element, "click")

  protected def dispatch(element: dom.Element, kind: String): Unit =
    element.dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.Event)(kind, js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])

  /** Types `value` into an input or text area, as a single input event. */
  protected def typeInto(element: dom.Element, value: String): Unit = {
    element.asInstanceOf[js.Dynamic].value = value
    dispatch(element, "input")
  }

  /** Chooses `value` in a select element. */
  protected def choose(element: dom.Element, value: String): Unit = {
    element.asInstanceOf[js.Dynamic].value = value
    dispatch(element, "change")
  }

  protected def valueOf(element: dom.Element): String = element.asInstanceOf[js.Dynamic].value.asInstanceOf[String]

  protected def isDisabled(element: dom.Element): Boolean = element.asInstanceOf[js.Dynamic].disabled.asInstanceOf[Boolean]

  /** Text of a language-map label that has not been loaded in the test page: its (normalized) id is shown. */
  protected def loadingText(id: String): String = s"${id.toLowerCase}]"


}
