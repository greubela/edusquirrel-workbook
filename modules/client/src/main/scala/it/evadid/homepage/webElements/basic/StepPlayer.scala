package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.player.{PlayerConfig, PlayerMove}

/** The player of anything shown position by position, from 0 to `last`: a program's steps, an evacuation, a slideshow.
  * It says how the position changes, by the person's moves ([[move]], [[toggle]]) and by playing as `config` says
  * ([[PlayerConfig]], timed by [[Playback]]). The position belongs to the caller, which changes it on `go`; one without an
  * owner of its own is [[StepPlayer.keepingPosition]]. A move and a `last` set anew, which is something else to show,
  * pause playing. The player has no look: the shared bar is
  * [[it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepNavigator]], and a view may have buttons of
  * its own. It works while [[binder]] is mounted, once. See `docs/architecture/editor-building-blocks.md`.
  */
final class StepPlayer private(owned: Signal[Int], val last: Signal[Int], go: Observer[Int], config: Signal[PlayerConfig], opening: Option[Int]) {
  /** The position shown, within 0 to `last`. */
  val position: Signal[Int] = owned.combineWith(last).map(PlayerMove.To(_).target(0, _)).distinct

  private val playback = Playback[(Int, Int, PlayerConfig)](position.combineWith(last, config), config.map(_.interval).distinct, { (current, end, config) =>
    val next = config.next(current, end)
    next.foreach(go.onNext)
    next.flatMap(config.next(_, end)).isDefined
  })

  private val moves = EventBus[PlayerMove]()
  private val toggles = EventBus[Unit]()

  val playing: Signal[Boolean] = playback.playing
  val atStart: Signal[Boolean] = position.map(_ <= 0).distinct
  val atEnd: Signal[Boolean] = position.combineWith(last).map(_ >= _).distinct

  /** Takes the person's moves. */
  val move: Observer[PlayerMove] = moves.writer

  /** Plays or pauses; from the last position, playing starts over. */
  val toggle: Observer[Unit] = toggles.writer

  /** Stops playing where it is, when something else changes the position, such as a reset. */
  def pause(): Unit = playback.pause()

  /** What moves and plays; mount it on the element that shows the position. */
  def binder: Seq[Modifier[HtmlElement]] = playback.binder ++ Seq(
    last.changes --> { _ =>
      playback.pause()
      opening.foreach(go.onNext)
    },
    last.combineWith(config.map(_.autoplay).distinct) --> ((end, starts) => if starts && end > 0 then playback.play()),
    moves.events.withCurrentValueOf(position, last) --> { (move, current, end) =>
      playback.pause()
      go.onNext(move.target(current, end))
    },
    toggles.events.sample(playing, position, last) --> { (isPlaying, current, end) =>
      if isPlaying then playback.pause()
      else {
        if current >= end then go.onNext(0)
        playback.play()
      }
    })
}

object StepPlayer {
  /** A player of the `position` its caller owns. */
  def apply(position: Signal[Int], last: Signal[Int], go: Observer[Int], config: Signal[PlayerConfig] = Val(PlayerConfig())): StepPlayer =
    new StepPlayer(position, last, go, config, None)

  /** A player that keeps its position itself: it opens at the first one, or `atEnd` at the last, and does so again
    * whenever `last` is set anew.
    */
  def keepingPosition(last: Signal[Int], config: Signal[PlayerConfig] = Val(PlayerConfig()), atEnd: Boolean = false): StepPlayer = {
    val opening = if atEnd then Int.MaxValue else 0
    val chosen = Var(opening)
    new StepPlayer(chosen.signal, last, chosen.writer, config, Some(opening))
  }
}
