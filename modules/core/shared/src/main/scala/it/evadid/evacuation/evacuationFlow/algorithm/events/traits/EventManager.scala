package it.evadid.evacuation.evacuationFlow.algorithm.events.traits

trait EventManager[T <: Event] {

  def addListener(listener: T => Any): Unit

  def removeListener(listener: T => Any): Unit

}
