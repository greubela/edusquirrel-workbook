package it.evadid.homepage.webElements

import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js

/** A clipboard for tests in place of the browser's: it keeps what is written (`content`, the last entry is read back)
  * or, unless `accepts`, refuses every write and read.
  */
object ClipboardStub {
  def apply[T](accepts: Boolean, content: js.Array[String] = js.Array())(body: js.Array[String] => Future[T])(using ExecutionContext): Future[T] = {
    val navigator = dom.window.navigator.asInstanceOf[js.Dynamic]
    val previous = js.Dynamic.global.Object.getOwnPropertyDescriptor(navigator, "clipboard")
    val clipboard = js.Dynamic.literal(
      writeText = (text: String) => if accepts then { content.push(text); js.Promise.resolve[Unit](()) } else js.Promise.reject("denied"),
      readText = () => if accepts then js.Promise.resolve[String](content.lastOption.getOrElse("")) else js.Promise.reject("denied"))
    js.Dynamic.global.Object.defineProperty(navigator, "clipboard", js.Dynamic.literal(value = clipboard, configurable = true))
    body(content).transform { result =>
      if js.isUndefined(previous) then js.special.delete(navigator, "clipboard")
      else js.Dynamic.global.Object.defineProperty(navigator, "clipboard", previous)
      result
    }
  }

  /** Completes after `millis`, for the confirmations that time out. */
  def waited(millis: Double): Future[Unit] = {
    val done = Promise[Unit]()
    js.timers.setTimeout(millis)(done.success(()))
    done.future
  }
}
