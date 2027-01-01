package it.evadid.workbook.interactions.imageMarks

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.ImageMarksInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** Learners mark places in the picture `image`, an image entry of a language map. With `question`, each mark has a line
  * of text that answers it ("What is suspicious?"); without, marks are places only. With `areas`, rectangles in fractions
  * of the picture as the marks' places, an [[ImageMarksGrader]] checks that exactly these are marked, so give them only
  * where they are the complete solution; without, the task is open and ungraded. Every language's picture shows the same
  * places.
  */
case class ImageMarksInteraction(override val elementId: ElementId, image: LanguageMapContentId,
    question: Option[LanguageMapContentId] = None, areas: Seq[Bounds[Double]] = Nil)
  extends WorkbookInteractionElement[ImageMarksInteractionFormat.type] {

  override val associatedFactory = ImageMarksInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil

  override def shownContents: Seq[WorkbookContent] = Seq(WorkbookContent(image))

  override val defaultValue: ImageMarksAnswer = ImageMarksAnswer()
  override val gradingElements = Option.when(areas.nonEmpty)(ImageMarksGrader(areas)).toSeq

  override def validateState(answer: ImageMarksAnswer): Unit = {
    require(answer.marks.forall(mark => ImageMarksInteraction.picture.contains(mark.place)), "Stored marks lie outside the picture")
    require(question.nonEmpty || answer.marks.forall(_.text.isEmpty), "Stored marks have texts the exercise does not ask for")
  }

  /** Indices of the marks outside all areas, as the grader judges them. */
  override def wrongParts(answer: ImageMarksAnswer): Set[Int] =
    if areas.isEmpty then Set.empty else ImageMarksGrader.wrongMarks(areas, answer)
}

object ImageMarksInteraction {
  /** The whole picture in the fractions marks and areas are given in. */
  private val picture: Bounds[Double] = Bounds.fromPoints(Point(0.0, 0.0), Point(1.0, 1.0))

  val factory: SimpleWorkbookElementFactory[ImageMarksInteraction] = new SimpleWorkbookElementFactory[ImageMarksInteraction] {
    override protected val constructorFieldOrder = List("elementId", "image", "question", "areas")

    override def finishSerialization(base: WorkbookElementSerializable, e: ImageMarksInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("image", e.image).withElementAddedAs("question", e.question).withElementAddedAs("areas", e.areas)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, ImageMarksInteraction] =
      for {
        image <- e.getElementAs[LanguageMapContentId]("image")
        question <- e.getElementAs[Option[LanguageMapContentId]]("question")
        areas <- e.getElementAs[Seq[Bounds[Double]]]("areas")
      } yield ImageMarksInteraction(e.elementId, image, question, areas)
  }
}
