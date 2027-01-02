package it.evadid.workbook.interactions.pixel

import upickle.default.ReadWriter

/** What the learner did in one round of guessing a picture ([[PixelGuessingInteraction]]): the fields uncovered and the
  * pictures named, as indices into the offered ones, each in order.
  */
case class GuessingRound(opened: Seq[PixelPosition] = Nil, guesses: Seq[Int] = Nil) derives ReadWriter {
  /** With the field at `position` uncovered; unchanged where it is already, as for a picture named again. */
  def open(position: PixelPosition): GuessingRound = if opened.contains(position) then this else copy(opened = opened :+ position)

  def guess(picture: Int): GuessingRound = if guesses.contains(picture) then this else copy(guesses = guesses :+ picture)

  def solves(secret: Int): Boolean = guesses.contains(secret)

  /** How many fields the round took so far; a wrong picture counts as one. */
  def fields(secret: Int): Int = opened.size + guesses.count(_ != secret)
}

/** The rounds of a guessing game, one per secret picture. */
case class PixelGuessingAnswer(rounds: Seq[GuessingRound]) derives ReadWriter
