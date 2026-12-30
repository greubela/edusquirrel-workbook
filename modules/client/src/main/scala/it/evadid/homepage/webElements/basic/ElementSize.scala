package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.js

/** Observing elements' sizes, the browser's `ResizeObserver` bound to an owner. */
object ElementSize {

  /** Calls `onResize` whenever one of `elements` changes size, until `owner` is killed; a browser without
    * `ResizeObserver` never calls it.
    */
  def observe(owner: Owner, elements: dom.Element*)(onResize: () => Unit): Unit = {
    val stop = observing(elements*)(onResize)
    new Subscription(owner, stop)
  }

  /** Calls `onResize` whenever one of `elements` changes size, until the returned function is called: for owners that
    * connect and disconnect outside Laminar's lifecycle (the Snap canvas). A browser without `ResizeObserver` never
    * calls it.
    */
  def observing(elements: dom.Element*)(onResize: () => Unit): () => Unit =
    if js.typeOf(js.Dynamic.global.ResizeObserver) == "function" then {
      val observer = new dom.ResizeObserver((_, _) => onResize())
      elements.foreach(observer.observe)
      () => observer.disconnect()
    } else () => ()

  /** `element`'s width inside its padding. */
  def contentWidth(element: dom.Element): Double = {
    val style = dom.window.getComputedStyle(element)
    def pixels(length: String): Double = length.stripSuffix("px").toDoubleOption.getOrElse(0.0)
    element.clientWidth - pixels(style.paddingLeft) - pixels(style.paddingRight)
  }
}
