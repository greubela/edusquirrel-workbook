package it.evadid.core.util

/** Results that a test knows to be present: a test whose input does not give one fails where it reads it. */
object TestResults {
  extension [E, A](result: Either[E, A])
    def orFail: A = result.fold(problem => throw AssertionError(s"Expected a result, got: $problem"), identity)

  extension [A](result: Option[A])
    def orFail: A = result.getOrElse(throw AssertionError("Expected a result, got none"))
}
