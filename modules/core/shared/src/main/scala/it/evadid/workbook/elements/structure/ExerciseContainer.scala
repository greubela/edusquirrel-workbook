package it.evadid.workbook.elements.structure

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.{ContentDisplay, LabeledWorkbookElement}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.TeacherLabel
import it.evadid.workbook.abstractions.WorkbookStructuringType.EXERCISE_CONTAINER
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookStructureElement, WorkbookStructuringType}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

object ExerciseContainer {

  /** The text `body` in a box of its own under the heading `title`; the box is `<textId>-box`. */
  def text(textId: ElementId, title: LanguageMapContentId, body: LanguageMapContentId): ExerciseContainer =
    ExerciseContainer(ElementId(s"${textId.text}-box"), title, Seq(ContentDisplay.text(textId, body)))

  /** A task box under the heading `title`: its parts, then the teacher edition's solution sketch `solution` under the
    * heading `solutionTitle`, which only teachers see; the sketch is `<id>-solution`.
    */
  def solved(elementId: ElementId, title: LanguageMapContentId, solutionTitle: LanguageMapContentId, solution: LanguageMapContentId,
      elements: Seq[WorkbookElement]): ExerciseContainer =
    ExerciseContainer(elementId, title,
      elements :+ LabeledWorkbookElement.text(ElementId(s"${elementId.text}-solution"), solutionTitle, solution, TeacherLabel))

  val factory: WorkbookElementFactory[ExerciseContainer] = new WorkbookElementFactory[ExerciseContainer] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "title", "content")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("content").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ExerciseContainer] =
      for {
        title <- element.getElementAs[LanguageMapContentId]("title")
        content <- element.getAndResolveWorkbookElements[WorkbookElement]("content", parsedElements)
      } yield ExerciseContainer(element.elementId, title, content)

    override def toSerializableElement(element: ExerciseContainer): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("title", element.containerTitle).withElementsAddedAs[WorkbookElementReference]("content", element.containerContent.map(_.asRef))
  }
}

case class ExerciseContainer(override val elementId: ElementId, containerTitle: LanguageMapContentId, containerContent: Seq[WorkbookElement]) extends WorkbookStructureElement[WorkbookElement] {
  override val associatedFactory = ExerciseContainer.factory

  override val groupElements: Seq[WorkbookElement] = containerContent

  override def shownContents: Seq[WorkbookContent] = Seq(WorkbookContent(containerTitle))

  override lazy val structureType: WorkbookStructuringType = EXERCISE_CONTAINER

}
