package it.evadid.workbook.interactions.pixel

import it.evadid.workbook.abstractions.grading.{ImmediateVerdictGrader, WorkbookInteractionGrader}
import upickle.default.ReadWriter

/** The drawn image equals the `expected` target pixel for pixel. */
final case class PixelTargetGrader(expected: BinaryPixelImage) extends ImmediateVerdictGrader[BinaryPixelImage] derives ReadWriter {
  def persistedType: String = PixelTargetGrader.codec.persistedType

  def isCorrect(image: BinaryPixelImage): Boolean = image == expected
}

object PixelTargetGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[PixelTargetGrader] = WorkbookInteractionGrader.codec("PixelTargetGrader")
}
