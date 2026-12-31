package it.evadid.workbook.interactions.slideshow

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.workbook.abstractions.InteractionFormat.SlideshowFormat
import it.evadid.workbook.abstractions.grading.{GradingEvidence, WorkbookInteractionGrader}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookDisplayElement, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

case class Slideshow(
    override val elementId: ElementId,
    private val panels: Seq[WorkbookDisplayElement]
) extends WorkbookInteractionElement[SlideshowFormat.type] {

  require(panels.nonEmpty, s"The slideshow $elementId has no slides")

  val panelSize: Int = panels.length

  def indexOf(element: WorkbookElement): Option[Int] = {
    indexOf(element.asRef)
  }

  def getPanel(index: Int): Option[WorkbookElement] = if (index < panels.length && index >= 0) Some(panels(index)) else None

  def indexOf(element: WorkbookElementReference): Option[Int] = {
    panels.zipWithIndex.filter(_._1.asRef.referencedId == element.referencedId).map(_._2).headOption
  }

  override val associatedFactory = Slideshow.factory

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = panels

  /** The answer showing the slide at `index`; `None` outside the slideshow. */
  def showing(index: Int): Option[SlideshowState] = panels.lift(index).map(panel => SlideshowState(panel.asRef))

  /** The index of the furthest slide `history` shows the learner reached: the highest one an answer they gave showed,
    * read as the grader reads them ([[GradingEvidence.of]]); none before their first answer.
    */
  def furthestShown(history: InteractionHistory[SlideshowFormat.type]): Option[Int] =
    GradingEvidence.of(history).answers.flatMap(answer => indexOf(answer.value.shownPanel)).maxOption

  /** The first slide. */
  override val defaultValue: SlideshowState = SlideshowState(panels.head.asRef)

  override def validateState(state: SlideshowState): Unit =
    require(indexOf(state.shownPanel).nonEmpty, "The slideshow shows a slide it does not hold")

  private val allSeenGrader = SlideshowGrader(panels.map(_.asRef), isRequired = true)

  override val gradingElements: Seq[WorkbookInteractionGrader[InteractionStateType, GradingInfoType]] = List(allSeenGrader)

}

object Slideshow {

  val factory: WorkbookElementFactory[Slideshow] = new WorkbookElementFactory[Slideshow] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "panels")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("panels").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, Slideshow] =
      element.getAndResolveWorkbookElements[WorkbookDisplayElement]("panels", parsedElements).map(Slideshow(element.elementId, _))

    override def toSerializableElement(element: Slideshow): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementsAddedAs[WorkbookElementReference]("panels", element.panels.map(_.asRef))
  }
}
