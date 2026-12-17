package it.evadid.core.datastructures.state.observable

import scala.util.*


private case class CombinedObservableValue[A, B](baseA: ObservableValue[A], baseB: ObservableValue[B]) extends ForwardingObservableValue[(A, B)] {

  private var lastA: Option[Try[A]] = None
  private var lastB: Option[Try[B]] = None

  protected val outObs: ObservableValueImpl[(A, B)] = ObservableValueImpl[(A, B)](None)

  private[state] def onUpdatedA(newValue: Try[A]): Unit = syncLock.synchronized {
    lastA = Some(newValue)
    onValueChanged()
  }

  private[state] def onUpdatedB(newValue: Try[B]): Unit = syncLock.synchronized {
    lastB = Some(newValue)
    onValueChanged()
  }

  private def onValueChanged(): Unit = syncLock.synchronized {
    lastA.zip(lastB).foreach((a, b) => outObs.onNewValueArrived(combineResults(a, b)))
  }

  private def combineResults(a: Try[A], b: Try[B]): Try[(A, B)] = (a, b) match {
    case (Success(valueA), Success(valueB)) => Success(valueA -> valueB)
    case (Failure(error), Failure(_)) =>
      Failure(new IllegalStateException("Combined Observable Value failed because of invalid A and B (cause reflects A)", error))
    case (Failure(error), _) =>
      Failure(new IllegalStateException("Combined Observable Value failed because of invalid A", error))
    case (_, Failure(error)) =>
      Failure(new IllegalStateException("Combined Observable Value failed because of invalid B", error))
  }
}