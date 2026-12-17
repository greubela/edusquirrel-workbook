package it.evadid.core.datastructures.state.observable

import scala.util.{Failure, Success, Try}

case class CombinedSequenceObservableValue[A](observables: List[ObservableValue[A]]) extends ForwardingObservableValue[List[A]] {

  private var lastValues: List[Option[Try[A]]] = observables.map(_ => None)

  protected val outObs: ObservableValueImpl[List[A]] = ObservableValueImpl[List[A]](if (observables.isEmpty) Some(Nil) else None)

  private[state] def onUpdatedAtIndex(index: Int, newValue: Try[A]): Unit = syncLock.synchronized {
    if (index < 0 || index >= lastValues.size) throw new IndexOutOfBoundsException(s"Observable index $index outside ${lastValues.size} inputs")
    lastValues = lastValues.updated(index, Some(newValue))
    onValueChanged()
  }

  private[state] def onValueChanged(): Unit = syncLock.synchronized {
    combinedResult(lastValues).foreach(outObs.onNewValueArrived)
  }

  private def combinedResult(values: List[Option[Try[A]]]): Option[Try[List[A]]] =
    if values.exists(_.isEmpty) then None
    else {
      val results = values.flatten
      val failures = results.zipWithIndex.collect { case (Failure(error), index) => error -> index }
      Some(failures match {
        case (firstError, firstIndex) :: _ =>
          val positions = failures.map(_._2).mkString("(", ", ", ")")
          Failure(new IllegalStateException(s"Observable at positions $positions contain failures (cause reflects $firstIndex)", firstError))
        case Nil => Success(results.collect { case Success(value) => value })
      })
    }
}
