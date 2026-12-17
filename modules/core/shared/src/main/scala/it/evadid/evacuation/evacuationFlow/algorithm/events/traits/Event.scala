package it.evadid.evacuation.evacuationFlow.algorithm.events.traits

trait Event {
  val timestampInMs: Long = System.currentTimeMillis()
}
