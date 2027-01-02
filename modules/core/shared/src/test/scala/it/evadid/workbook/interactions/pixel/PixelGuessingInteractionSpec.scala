package it.evadid.workbook.interactions.pixel

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.ElementId
import munit.FunSuite

class PixelGuessingInteractionSpec extends FunSuite {
  private val game = PixelGuessingInteraction(ElementId("guess"), Seq("100", "110", "011").map(row =>
    PixelPreset(LanguageMapContentId(s"spec/$row"), BinaryPixelImage.fromRows(Seq(row)))), secrets = Seq(1, 2))

  test("a stored game reads back") {
    val text = """{"rounds":[{"opened":[{"row":0,"column":2}],"guesses":[0,1]},{}]}"""
    val answer = PixelGuessingAnswer(Seq(GuessingRound(Seq(PixelPosition(0, 2)), Seq(0, 1)), GuessingRound(Nil, Nil)))
    assertEquals(JsonText.read[PixelGuessingAnswer](text), answer)
    assertEquals(JsonText.write(answer), text)
  }

  test("open fields and wrong guesses rule pictures out, and the right guess ends the round") {
    val first = game.play(game.defaultValue, 0, _.open(PixelPosition(0, 0)))
    assertEquals((game.possible(game.defaultValue, 0), game.possible(first, 0), game.possible(first, 1)), (Seq(0, 1, 2), Seq(0, 1), Seq(0, 1, 2)))
    val wrong = game.play(first, 0, _.guess(0))
    assertEquals((game.possible(wrong, 0), wrong.rounds.head.fields(1)), (Seq(1), 2))
    val solved = game.play(wrong, 0, _.guess(1))
    assertEquals((game.possible(solved, 0), solved.rounds.head.fields(1)), (Seq(1), 2))
    assertEquals(game.play(solved, 0, _.open(PixelPosition(0, 2))), solved)
    val grader = game.gradingElements.head
    assertEquals(Seq(solved, game.play(solved, 1, _.guess(2))).map(grader.isCorrect), Seq(false, true))
  }

  test("an answer with other rounds or places outside the pictures is refused") {
    Seq(PixelGuessingAnswer(Nil), PixelGuessingAnswer(Seq(GuessingRound(), GuessingRound(guesses = Seq(3)))),
      PixelGuessingAnswer(Seq(GuessingRound(Seq(PixelPosition(1, 0))), GuessingRound()))).foreach(answer =>
      intercept[IllegalArgumentException](game.validateState(answer)))
  }
}
