package it.evadid.workbook.elements.structure

import it.evadid.core.util.error.SerializedException

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookStructuringType.SECTION
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement, WorkbookStructureElement, WorkbookStructuringType}
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import upickle.default.*

case class WorkbookSection
(
    elementId: ElementId,
    metadata: WorkbookSectionMetadata,
    sectionContent: Seq[WorkbookElement],
) extends WorkbookStructureElement[WorkbookElement] {

  override val associatedFactory = WorkbookSection.factory

  override val groupElements: Seq[WorkbookElement] = sectionContent

  override lazy val structureType: WorkbookStructuringType = SECTION

  val sectionId: ElementId = elementId

  /** The section's exercise containers in reading order, nested ones after their parent. */
  lazy val exerciseContainers: Seq[ExerciseContainer] = WorkbookSection.containersIn(sectionContent)

  /** The section's tasks in reading order, as the section menu shows them: each outermost exercise container
    * holding interactions, each exercise selection, each task offered per level ([[LevelVariants]] holding
    * interactions; one of content alone, such as a download per level, is none) and each
    * interaction or programming exercise stage outside any container. A task's progress is that of its interactions
    * (`InteractionProgress.of`), of a task per level that of the chosen level's variant.
    */
  lazy val tasks: Seq[WorkbookElement] = WorkbookSection.tasksIn(sectionContent)

  /** The tasks a learner has to solve for the section to be finished: all but optional selections. */
  lazy val requiredTasks: Seq[WorkbookElement] = tasks.filter {
    case selection: ExerciseSelection => !selection.optional
    case _ => true
  }

  /** The exercise selection offering `interaction`, if any, also as a level's variant, with the card offering it. */
  def choiceOf(interaction: WorkbookElement): Option[(ExerciseSelection, ExerciseSelection.Choice)] =
    allChildrenFullSubtree.iterator.collect { case selection: ExerciseSelection => selection }
      .flatMap(selection => selection.choices.find(_.exercise eq interaction).map((selection, _))).nextOption()

  /** The exercise selection offering `interaction`, if any, also as a level's variant. */
  def selectionOf(interaction: WorkbookElement): Option[ExerciseSelection] = choiceOf(interaction).map(_._1)

  /** The innermost exercise container holding `element`, if any. */
  def containerOf(element: WorkbookElement): Option[ExerciseContainer] =
    exerciseContainers.findLast(_.allChildrenFullSubtree.exists(_ eq element))

}

object WorkbookSection {

  /** The section `elementId` under the heading `title`. */
  def titled(elementId: ElementId, title: LanguageMapContentId, elements: Seq[WorkbookElement]): WorkbookSection =
    WorkbookSection(elementId, WorkbookSectionMetadata(title), elements)
  private def tasksIn(elements: Seq[WorkbookElement]): Seq[WorkbookElement] = elements.flatMap {
    case container: ExerciseContainer => Seq(container).filter(_.allInteractionsInThisInstance.nonEmpty)
    case selection: ExerciseSelection => Seq(selection)
    case variants: LevelVariants => Seq(variants).filter(_.allInteractionsInThisInstance.nonEmpty)
    case stage: ProgrammingExerciseStage => Seq(stage)
    case interaction: WorkbookInteractionElement[?] => Seq(interaction)
    case other => tasksIn(other.childrenOfThisElement)
  }

  private def containersIn(elements: Seq[WorkbookElement]): Seq[ExerciseContainer] = elements.flatMap {
    case container: ExerciseContainer => container +: containersIn(container.childrenOfThisElement)
    case other => containersIn(other.childrenOfThisElement)
  }

  given ReadWriter[WorkbookSection] = WorkbookElement.subtypeCodec

  val factory: WorkbookElementFactory[WorkbookSection] = new WorkbookElementFactory[WorkbookSection] {
    override lazy val elementMapAndOrderForConstructorLike =
      constructorLayout("elementId", "metadata", "requiredBefore", "recommendedBefore", "content")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      WorkbookElementSerializable.all(List("content", "requiredBefore", "recommendedBefore").map(element.getElementsAs[WorkbookElementReference]))
        .map(_.flatten.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, WorkbookSection] =
      for {
        metadata <- element.getElementAs[SectionTitle]("metadata")
        requiredBefore <- element.getAndResolveWorkbookElements[WorkbookSection]("requiredBefore", parsedElements)
        recommendedBefore <- element.getAndResolveWorkbookElements[WorkbookSection]("recommendedBefore", parsedElements)
        content <- element.getAndResolveWorkbookElements[WorkbookElement]("content", parsedElements)
      } yield WorkbookSection(element.elementId, WorkbookSectionMetadata(metadata.sectionTitle, requiredBefore, recommendedBefore), content)

    override def toSerializableElement(element: WorkbookSection): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementAddedAs("metadata", element.metadata)
        .withElementsAddedAs("requiredBefore", element.metadata.sectionsRequiredBefore.map(_.asRef))
        .withElementsAddedAs("recommendedBefore", element.metadata.sectionsRecommendedBefore.map(_.asRef))
        .withElementsAddedAs[WorkbookElementReference]("content", element.sectionContent.map(_.asRef))
  }

  /** The title among a saved section's metadata; its dependencies are read as references beside it. */
  private final case class SectionTitle(sectionTitle: LanguageMapContentId) derives Reader

  given ReadWriter[WorkbookSectionMetadata] = readwriter[ujson.Value].bimap[WorkbookSectionMetadata](
    obj => ujson.Obj(
      "sectionTitle" -> writeJs(obj.sectionTitle),
      "requiredBefore" -> writeJs(obj.sectionsRequiredBefore.map(_.asRef)),
      "recommendedBefore" -> writeJs(obj.sectionsRecommendedBefore.map(_.asRef))
    ),
    value => {
      val json = value
      val required = JsonText.read[Seq[WorkbookElementReference]](json("requiredBefore"))
      val recommended = JsonText.read[Seq[WorkbookElementReference]](json("recommendedBefore"))
      require(required.isEmpty && recommended.isEmpty,
        "Section dependencies require WorkbookElementFactory's element registry")
      WorkbookSectionMetadata(JsonText.read[LanguageMapContentId](json("sectionTitle")))
    }
  )

  case class WorkbookSectionMetadata
  (
      sectionTitle: LanguageMapContentId,
      sectionsRequiredBefore: Seq[WorkbookSection] = List(),
      sectionsRecommendedBefore: Seq[WorkbookSection] = List()
  ) // todo: sections as ref

}
