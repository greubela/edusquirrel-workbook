package it.evadid.core.datastructures.state.observable

import it.evadid.core.datastructures.state.Subscription

import scala.concurrent.Future

/** An observable value that publishes what it computes through its own [[outObs]]: observers, waiting and the current
  * value are those of `outObs`.
  */
trait ForwardingObservableValue[T] extends ObservableValue[T] {

  protected def outObs: ObservableValueImpl[T]

  override def currentValueOrWaitForUpdate: Future[T] = outObs.currentValueOrWaitForUpdate

  override def addObserver(observer: Observer[T]): Subscription[T] = outObs.addObserver(observer)

  override private[state] def removeObserver(observer: Observer[T]): Unit = outObs.removeObserver(observer)

  override def addNextChangeObserver(observer: Observer[T]): Unit = outObs.addNextChangeObserver(observer)

  override def now(): Option[T] = outObs.now()
}
