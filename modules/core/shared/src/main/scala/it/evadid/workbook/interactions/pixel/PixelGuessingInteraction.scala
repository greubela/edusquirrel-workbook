package it.evadid.workbook.interactions.pixel

import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.PixelGuessingInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** Guessing which of `pictures` is meant: in each round one of them is covered, `secrets` naming it by its index, and the
  * learner uncovers fields until it is clear which one it is. A wrong picture costs as much as a field. The author
  * chooses the secrets, so a round stays the same whenever the workbook is opened.
  */
case class PixelGuessingInteraction(elementId: ElementId, pictures: Seq[PixelPreset], secrets: Seq[Int])
  extends WorkbookInteractionElement[PixelGuessingInteractionFormat.type] {

  require(pictures.nonEmpty && pictures.forall(_.image.sameDimensions(pictures.head.image)) && pictures.map(_.image).distinct.size == pictures.size,
    "The pictures must differ and have matching dimensions")
  require(secrets.nonEmpty && secrets.forall(pictures.indices.contains), "Every round needs one of the pictures")

  override lazy val childrenOfThisElement = Nil
  override val defaultValue: PixelGuessingAnswer = PixelGuessingAnswer(secrets.map(_ => GuessingRound()))
  override val gradingElements: Seq[PixelGuessingGrader] = Seq(PixelGuessingGrader(secrets))
  override val associatedFactory = PixelGuessingInteraction.factory

  override def validateState(answer: PixelGuessingAnswer): Unit =
    require(answer.rounds.size == secrets.size && answer.rounds.forall(round =>
      round.guesses.forall(pictures.indices.contains) && round.opened.forall(at => at.row < rows && at.column < columns)),
      "Stored rounds do not match the exercise")

  def rows: Int = pictures.head.image.rows

  def columns: Int = pictures.head.image.columns

  /** The picture covered in round `index`. */
  def secretImage(index: Int): BinaryPixelImage = pictures(secrets(index)).image

  /** Whether round `index` named its picture. */
  def solved(answer: PixelGuessingAnswer, index: Int): Boolean = answer.rounds(index).solves(secrets(index))

  /** What round `index` cost so far, in fields. */
  def fields(answer: PixelGuessingAnswer, index: Int): Int = answer.rounds(index).fields(secrets(index))

  /** The pictures that round `index` still leaves possible, as indices: only the secret one once it is named, else those
    * that agree with every uncovered field and were not named in vain.
    */
  def possible(answer: PixelGuessingAnswer, index: Int): Seq[Int] = {
    val round = answer.rounds(index)
    if solved(answer, index) then Seq(secrets(index))
    else pictures.indices.filter(picture => !round.guesses.contains(picture) &&
      round.opened.forall(at => pictures(picture).image.at(at) == secretImage(index).at(at)))
  }

  /** `answer` with round `index` changed by `change`; a solved round stays as it is. */
  def play(answer: PixelGuessingAnswer, index: Int, change: GuessingRound => GuessingRound): PixelGuessingAnswer =
    if solved(answer, index) then answer else PixelGuessingAnswer(answer.rounds.updated(index, change(answer.rounds(index))))
}

object PixelGuessingInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[PixelGuessingInteraction] {
    override protected val constructorFieldOrder = List("elementId", "pictures", "secrets")

    override def finishSerialization(base: WorkbookElementSerializable, e: PixelGuessingInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("pictures", e.pictures).withElementAddedAs("secrets", e.secrets)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, PixelGuessingInteraction] =
      for {
        pictures <- e.getElementAs[Seq[PixelPreset]]("pictures")
        secrets <- e.getElementAs[Seq[Int]]("secrets")
      } yield PixelGuessingInteraction(e.elementId, pictures, secrets)
  }
}
