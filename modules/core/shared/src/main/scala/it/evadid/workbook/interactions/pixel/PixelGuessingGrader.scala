package it.evadid.workbook.interactions.pixel

import it.evadid.workbook.abstractions.grading.{ImmediateVerdictGrader, WorkbookInteractionGrader}
import upickle.default.ReadWriter

/** Every round named its picture of `secrets`, after however many fields. */
final case class PixelGuessingGrader(secrets: Seq[Int]) extends ImmediateVerdictGrader[PixelGuessingAnswer] derives ReadWriter {
  def persistedName: String = PixelGuessingGrader.codec.persistedName

  def isCorrect(answer: PixelGuessingAnswer): Boolean = answer.rounds.corresponds(secrets)(_.solves(_))
}

object PixelGuessingGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[PixelGuessingGrader] = WorkbookInteractionGrader.codec("PixelGuessingGrader")
}
