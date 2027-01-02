package it.evadid.core.datastructures.player

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** How a player moves by itself through the positions 0 to `last` of what it shows: whether it starts playing when it is
  * shown (`autoplay`), whether it starts over after the last position (`loop`), and how long it stays at each
  * (`interval`). What the person can change of it is up to the view.
  */
final case class PlayerConfig(autoplay: Boolean = false, loop: Boolean = false, interval: FiniteDuration = 800.millis) {
  /** The position playing goes to from `position`; none where it ends. */
  def next(position: Int, last: Int): Option[Int] =
    if position < last then Some(position + 1) else Option.when(loop && last > 0)(0)
}

/** A move the person makes through a player's positions. */
enum PlayerMove {
  case First, Previous, Next, Last
  case To(position: Int)

  /** Where the move leads from `position`, within 0 to `last`. */
  def target(position: Int, last: Int): Int = (this match {
    case First => 0
    case Previous => position - 1
    case Next => position + 1
    case Last => last
    case To(chosen) => chosen
  }).min(last).max(0)
}
