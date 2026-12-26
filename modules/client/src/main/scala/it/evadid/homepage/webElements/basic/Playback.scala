package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*

import scala.concurrent.duration.FiniteDuration

/** Play and pause for anything that advances in steps (a step navigator, a dictionary coding, a transfer, an
  * evacuation). While playing and mounted ([[binder]]), every `interval` it calls `step` with the current `state`;
  * `step` advances its owner and answers whether there is more, and playing pauses at the end. It also pauses on
  * unmount and whenever `locked` turns true, and does not tick while locked. Speed is the `interval` signal. See
  * `docs/architecture/editor-building-blocks.md`.
  */
final class Playback[S](state: Signal[S], interval: Signal[FiniteDuration], step: S => Boolean,
    locked: Signal[Boolean] = Val(false)) {
  private val running = Var(false)

  val playing: Signal[Boolean] = running.signal

  def play(): Unit = running.set(true)

  def pause(): Unit = running.set(false)

  def toggle(): Unit = running.update(!_)

  /** Ticks while playing; mount it on the element that shows what is played. */
  def binder: Seq[Modifier[HtmlElement]] = Seq(
    onUnmountCallback(_ => pause()),
    locked --> (isLocked => if isLocked then pause()),
    running.signal.combineWith(locked, interval).flatMapSwitch((on, isLocked, every) =>
        if on && !isLocked then EventStream.periodic(every.toMillis.toInt, resetOnStop = true).drop(1) else EventStream.empty)
      .sample(state) --> (current => if !step(current) then pause()))
}
