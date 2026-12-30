package it.evadid.workbook.interactions.pixel

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.interactions.pixel.*
import upickle.default.*

import it.evadid.workbook.abstractions.InteractionFormat.*

/** Unit-weight threshold detector over explicitly selected pixels; no training is implied. */
case class PixelThresholdProbe(label: LanguageMapContentId, cells: Seq[PixelPosition], threshold: Int) derives ReadWriter {
  require(cells.nonEmpty && cells.distinct == cells, "Probe pixels must be nonempty and distinct")
  require(threshold >= 0 && threshold <= cells.size, "Probe threshold must be between zero and the number of pixels")

  def activeCount(image: BinaryPixelImage): Int = cells.count(image.at)

  def activates(image: BinaryPixelImage): Boolean = activeCount(image) >= threshold
}

case class PixelPreset(label: LanguageMapContentId, image: BinaryPixelImage) derives ReadWriter

case class BinaryPixelInteraction(elementId: ElementId, title: LanguageMapContentId, initial: BinaryPixelImage,
    expected: Option[BinaryPixelImage] = None, probes: Seq[PixelThresholdProbe] = Nil, presets: Seq[PixelPreset] = Nil)
  extends WorkbookInteractionElement[BinaryPixelInteractionFormat.type] {

  require(expected.forall(initial.sameDimensions) && presets.forall(p => initial.sameDimensions(p.image)),
    "Targets and presets must match the canvas dimensions")
  probes.foreach(_.cells.foreach(initial.index))
  override lazy val childrenOfThisElement = Nil
  override val defaultValue = initial

  override def validateState(value: BinaryPixelImage): Unit = {
    checked(value);
    ()
  }

  private def checked(image: BinaryPixelImage): BinaryPixelImage = {
    require(initial.sameDimensions(image), "Stored pixel dimensions do not match the exercise")
    image
  }

  override val associatedFactory = BinaryPixelInteraction.factory

  /** With a target, the image is checked against it on every change; without one the canvas is ungraded. */
  override val gradingElements: Seq[PixelTargetGrader] = expected.map(PixelTargetGrader(_)).toList

  def toggle(image: BinaryPixelImage, position: PixelPosition): BinaryPixelImage = checked(image).toggle(position)

  def matchingPixels(image: BinaryPixelImage): Option[Int] = {
    val valid = checked(image)
    expected.map(valid.matchingPixels)
  }

  def outputs(image: BinaryPixelImage): Seq[Boolean] = {
    val valid = checked(image)
    probes.map(_.activates(valid))
  }
}

object BinaryPixelInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[BinaryPixelInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial", "expected", "probes", "presets")

    override def finishSerialization(base: WorkbookElementSerializable, e: BinaryPixelInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial)
        .withElementAddedAs("expected", e.expected).withElementAddedAs("probes", e.probes).withElementAddedAs("presets", e.presets)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, BinaryPixelInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        initial <- e.getElementAs[BinaryPixelImage]("initial")
        expected <- e.getElementAs[Option[BinaryPixelImage]]("expected")
        probes <- e.getElementAs[Seq[PixelThresholdProbe]]("probes")
        presets <- e.getElementAs[Seq[PixelPreset]]("presets")
      } yield BinaryPixelInteraction(e.elementId, title, initial, expected, probes, presets)
  }
}
