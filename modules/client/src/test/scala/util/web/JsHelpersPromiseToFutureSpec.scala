package util.web

import it.evadid.util.JsHelpers
import munit.FunSuite
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.{Failure, Success}

final class JsHelpersPromiseToFutureSpec extends FunSuite {

  test("promiseToFuture maps rejected Promise to failed Future with JavaScriptException") {
    val rejectedValue = js.Dynamic.literal(message = "boom")
    val future = JsHelpers.promiseToFuture(js.Promise.reject(rejectedValue))

    future.transform {
      case Success(_) =>
        Failure(new AssertionError("Expected rejected Promise to produce failed Future"))
      case Failure(err: js.JavaScriptException) =>
        assertEquals(err.exception.asInstanceOf[js.Dynamic].message.toString, "boom")
        Success(())
      case Failure(other) =>
        Failure(new AssertionError(s"Expected JavaScriptException, got ${other.getClass.getName}"))
    }
  }
}
