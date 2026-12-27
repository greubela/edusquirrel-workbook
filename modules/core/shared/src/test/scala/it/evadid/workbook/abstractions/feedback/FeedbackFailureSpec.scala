package it.evadid.workbook.abstractions.feedback

import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.core.util.io.JsonText
import munit.FunSuite

/** A failure keeps the cause stated where it arose through the wrappers and serializations that pass it on. */
class FeedbackFailureSpec extends FunSuite {
  private val arose = SerializedException.failed(FailureCause.Unreachable, "Pyodide could not be loaded", Some(Exception("Failed to fetch")))

  test("the cause stated where a failure arose survives wrappers and serialization, with that place's message") {
    val passedOn = SerializedException("all handlers failed", SerializedException(JsonText.read[SerializedException](JsonText.write(arose))))
    assertEquals(FeedbackFailure.of(passedOn), FeedbackFailure(FailureCause.Unreachable, "Pyodide could not be loaded: Failed to fetch"))
  }

  test("a failure that states no cause is internal and keeps its whole message") {
    assertEquals(FeedbackFailure.of(SerializedException("wrapped", Exception("broken"))), FeedbackFailure(FailureCause.Internal, "wrapped: broken"))
  }

  test("trying again helps when the producer was not reached or did not answer in time") {
    assertEquals(FailureCause.values.filter(_.retryHelps).toSet, Set(FailureCause.Unreachable, FailureCause.TimedOut))
  }

  test("a failure read back is the failure written") {
    val failure = FeedbackFailure.of(arose)
    assertEquals(JsonText.read[FeedbackFailure](JsonText.write(failure)), failure)
    assertEquals(FeedbackFailure.of(failure.exception), failure)
  }
}
