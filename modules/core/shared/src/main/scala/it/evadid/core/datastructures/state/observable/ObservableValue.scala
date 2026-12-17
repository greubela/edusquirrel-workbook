package it.evadid.core.datastructures.state.observable

import it.evadid.core.datastructures.state.*
import it.evadid.core.datastructures.state.async.AsyncDataState.AsyncDataSuccess
import it.evadid.core.datastructures.state.async.{AsyncData, AsyncState}

import scala.concurrent.Future
import scala.util.*

trait ObservableValue[T] {

  private[state] val syncLock: ObservableValue[T] = this

  def currentValueOrWaitForUpdate: Future[T]

  def addObserver(observer: Observer[T]): Subscription[T]

  def addObserver(handleOnUpdate: T => Any, handleOnError: Throwable => Any = _ => {}, informObserverWith: ExecutionMethod = ExecutionMethod.executeSync, observerPriority: Int = 0): Subscription[T] = syncLock.synchronized {
    addObserver(Observer(ObservableValue.handling(handleOnUpdate, handleOnError), informObserverWith, observerPriority))
  }

  def now(): Option[T]

  def toAsync: AsyncData[Nothing, T] = AsyncState(this.deriveValue(AsyncDataSuccess(_)))

  def addNextChangeObserver(observer: Observer[T]): Unit

  def addNextChangeObserver(handleOnUpdate: T => Any, handleOnError: Throwable => Any = _ => {}, informObserverWith: ExecutionMethod = ExecutionMethod.executeSync, observerPriority: Int = 0): Unit = syncLock.synchronized {
    addNextChangeObserver(Observer(ObservableValue.handling(handleOnUpdate, handleOnError), informObserverWith, observerPriority))
  }

  /** Calls `handleOnUpdate` with every value that arrives after this call, but not with the current one. */
  def addChangeObserver(handleOnUpdate: T => Any): Unit = addNextChangeObserver(value => {
    addChangeObserver(handleOnUpdate)
    handleOnUpdate(value)
  })

  private[state] def removeObserver(observer: Observer[T]): Unit

  /** Derive sequentially; queued inputs follow deriveLogic until the current Future completes. */
  def deriveAsync[O](withFunc: T => Future[O], executeFunctionWith: ExecutionMethod = ExecutionMethod.executeSync, deriveLogic: ObserverDerivationLogic = ObserverDerivationLogic.DeriveAllValues): ObservableValue[O] = {
    val res = DerivedObservableValue[T, O](Right(withFunc), executeFunctionWith, deriveLogic)
    addObserver(Observer(res.handleOnNewBaseValue, ExecutionMethod.executeSync, ObservableValue.DerivationPriority))
    res
  }

  /** None retains the last accepted value; failures propagate like deriveValue. */
  def deriveSome[O](withFunc: T => Option[O], executeFunctionWith: ExecutionMethod = ExecutionMethod.executeSync, deriveLogic: ObserverDerivationLogic = ObserverDerivationLogic.DeriveAllValues): ObservableValue[O] = {
    val res = ObservableValueImpl[O](None)
    deriveValue(withFunc, executeFunctionWith, deriveLogic).addObserver(Observer[Option[O]]({
      case Success(Some(value)) => res.onNewValueArrived(Success(value))
      case Success(None) => ()
      case Failure(error) => res.onNewValueArrived(Failure(error))
    }, ExecutionMethod.executeSync, ObservableValue.DerivationPriority))
    res
  }

  def deriveValue[O](withFunc: T => O, executeFunctionWith: ExecutionMethod = ExecutionMethod.executeSync, deriveLogic: ObserverDerivationLogic = ObserverDerivationLogic.DeriveOnlyLastValues): ObservableValue[O] = syncLock.synchronized {
    val res = DerivedObservableValue[T, O](Left(withFunc), executeFunctionWith, deriveLogic)
    addObserver(Observer(res.handleOnNewBaseValue, ExecutionMethod.executeSync, ObservableValue.DerivationPriority))
    res
  }

  def combineWith[O](other: ObservableValue[O]): ObservableValue[(T, O)] = syncLock.synchronized {
    val res = CombinedObservableValue(this, other)

    val obsOther = Observer[O](res.onUpdatedB, ExecutionMethod.executeSync, ObservableValue.DerivationPriority)
    other.addObserver(obsOther)

    val obsThis = Observer[T](res.onUpdatedA, ExecutionMethod.executeSync, ObservableValue.DerivationPriority)
    this.addObserver(obsThis)

    res
  }

  def combineWith[O1, O2](other1: ObservableValue[O1], other2: ObservableValue[O2]): ObservableValue[(T, O1, O2)] = {
    combineWith(other1).combineWith(other2).deriveValue(tup => (tup._1._1, tup._1._2, tup._2))
  }

  def combineWith[O1, O2, O3](other1: ObservableValue[O1], other2: ObservableValue[O2], other3: ObservableValue[O3]): ObservableValue[(T, O1, O2, O3)] = {
    this.combineWith(other1).combineWith(other2.combineWith(other3)).deriveValue(tup => (tup._1._1, tup._1._2, tup._2._1, tup._2._2))
  }


}

object ObservableValue {

  /** The priority of the observers through which derived and combined values follow their bases: they run before
    * other observers of the base.
    */
  private[observable] val DerivationPriority = 10000

  private def handling[T](handleOnUpdate: T => Any, handleOnError: Throwable => Any): Try[T] => Any = {
    case Success(newValue) => handleOnUpdate(newValue)
    case Failure(error) => handleOnError(error)
  }

  def fromList[A](list: List[ObservableValue[A]]): ObservableValue[List[A]] = {
    val res = CombinedSequenceObservableValue(list)

    list.zipWithIndex.foreach(tup => {
      val newObs = Observer[A](newValue => res.onUpdatedAtIndex(tup._2, newValue), ExecutionMethod.executeSync, ObservableValue.DerivationPriority)
      tup._1.addObserver(newObs)
    })

    res

  }


}