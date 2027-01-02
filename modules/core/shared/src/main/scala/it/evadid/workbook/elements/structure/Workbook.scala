package it.evadid.workbook.elements.structure

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.workbook.abstractions.WorkbookStructuringType.WORKBOOK
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.*
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import ujson.Value
import upickle.default
import upickle.default.*

case class Workbook(
    elementId: WorkbookId,
    metadata: WorkbookMetadata,
    sections: Seq[WorkbookSection],
) extends WorkbookStructureElement[WorkbookSection] {

  val workbookId: WorkbookId = elementId

  override val groupElements: Seq[WorkbookSection] = sections

  override lazy val structureType: WorkbookStructuringType = WORKBOOK

  lazy val allContainedInteractionsById: Map[ElementId, WorkbookInteractionElement[? <: InteractionFormat]] =
    allInteractionsInThisInstance.map(interaction => interaction.elementId -> interaction).toMap

  /** Every graded part (an interaction, or a stage of a shared exercise) with its section, in reading order across all
    * sections.
    */
  /** The graded parts of every level's variants, each once, in reading order: those that exist whatever is chosen. */
  lazy val partsOfAllLevels: Seq[(WorkbookSection, GradedPart[? <: InteractionFormat])] =
    (metadata.levels.available :+ WorkbookLevel.default).distinct.flatMap(partsInReadingOrder).distinctBy(_._2.element.elementId)

  def partsInReadingOrder(level: WorkbookLevel): Seq[(WorkbookSection, GradedPart[? <: InteractionFormat])] =
    sections.flatMap(section => GradedPart.in(section, level).map(section -> _))

  /** The ids of the tasks that continue a program: another task before them works on the same exercise
    * ([[ProgrammingExerciseStage]]).
    */
  lazy val continuingTasks: Set[ElementId] = (metadata.levels.available :+ WorkbookLevel.default).distinct.flatMap { level =>
    partsInReadingOrder(level).map(_._2).groupBy(_.interaction.elementId).values.flatMap(_.tail.map(_.element.elementId))
  }.toSet

  /** The number the section menu and the page show for each section, by section id: its place in reading order,
    * counted from 0.
    */
  lazy val sectionNumbers: Map[ElementId, Int] = sections.zipWithIndex.map((section, index) => section.sectionId -> index).toMap

  /** The number of each numbered task, by its container's, selection's or level variants' element id: "N.M", N its
    * section's number, M counting the containers, selections and level variants among its section's [[WorkbookSection.tasks]] from 1. Containers without
    * interactions and interactions outside containers have none, so each number names exactly one task point of the
    * section menu. Each variant of a task per level has its task's number.
    */
  lazy val taskNumbers: Map[ElementId, String] = sections.flatMap { section =>
    section.tasks.filter {
      case _: ExerciseContainer | _: ExerciseSelection | _: LevelVariants => true
      case _ => false
    }.zipWithIndex.flatMap { (task, index) =>
      val number = s"${sectionNumbers(section.sectionId)}.${index + 1}"
      // Each level's variant carries its task's number, as it shows it.
      val variants = task match {
        case levels: LevelVariants => levels.variants.map(_.element.elementId)
        case _ => Nil
      }
      (task.elementId +: variants).map(_ -> number)
    }
  }.toMap

  /** The study mode's questions on each numbered task, by the element id of its box: a container, a selection, or each
    * level's variant of a task per level.
    */
  lazy val taskSurveys: Map[ElementId, TaskSurvey] = sections.flatMap(_.tasks).flatMap {
    case levels: LevelVariants => levels.variants.map(_.element)
    case task => Seq(task)
  }.collect { case box: (ExerciseContainer | ExerciseSelection) => box.elementId -> TaskSurvey.on(box.elementId) }.toMap

  /** Every interaction whose answers are kept for this workbook: its own and those of its [[taskSurveys]]. */
  lazy val interactionsWithAnswers: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    allContainedInteractionsById.values.toSeq ++ taskSurveys.values.flatMap(_.interactions)

  override val associatedFactory: WorkbookElementFactory[? <: WorkbookElement] = Workbook.factory

  /** Every task offered per level has one variant for each level the workbook offers, and only such a workbook has any. */
  private lazy val levelProblems: Seq[String] = allChildrenFullSubtree.collect { case variants: LevelVariants
    if variants.levels.toSet != metadata.levels.available.toSet =>
    s"${variants.elementId} offers the levels ${variants.levels.mkString(", ")}, the workbook ${metadata.levels.available.mkString(", ")}"
  }
  require(levelProblems.isEmpty, s"Workbook $elementId has level variants that do not match its levels: ${levelProblems.mkString("; ")}")

  /** The graded part whose solution enables `download`: the part of the element it names. */
  def partEnabling(download: SketchDownload): Option[GradedPart[? <: InteractionFormat]] =
    allChildrenFullSubtree.find(_.elementId == download.source.solvedBy).toSeq.flatMap(GradedPart.in(_, WorkbookLevel.default)) match {
      case Seq(part) => Some(part)
      case _ => None
    }

  /** Every sketch download names one graded part of the workbook, its own program a stage. */
  private lazy val downloadProblems: Seq[String] = allChildrenFullSubtree.collect { case download: SketchDownload =>
    download -> partEnabling(download)
  }.collect {
    case (download, None) => s"${download.elementId} names ${download.source.solvedBy}, which is not one graded part"
    case (download, Some(part)) if download.source.isInstanceOf[SketchDownload.Source.OwnProgram] && !part.element.isInstanceOf[ProgrammingExerciseStage] =>
      s"${download.elementId} downloads the program of ${download.source.solvedBy}, which is no stage"
  }
  require(downloadProblems.isEmpty, s"Workbook $elementId has sketch downloads it cannot resolve: ${downloadProblems.mkString("; ")}")

  /** What the workbook's derived content refers to; every reference holds. */
  lazy val contentReferences: ContentReferences = ContentReferences(allChildrenFullSubtree)
  require(contentReferences.problems.isEmpty, s"Workbook $elementId shows content it cannot resolve: ${contentReferences.problems.mkString("; ")}")

  /** The language maps of the workbook's own texts: its title's and those its elements' content names, such as the
    * map of exercises several workbooks share. Labels that renderers and editors name in code are not among them.
    */
  lazy val languageMapIds: Set[String] = allChildrenFullSubtree.flatMap(_.shownContents).flatMap(WorkbookContent.flattened)
    .collect { case WorkbookContent.IdBasedContent(id) => id.languageMapId }.toSet + metadata.workbookTitle.languageMapId


}


object Workbook {
  given ReadWriter[Workbook] = WorkbookElement.subtypeCodec


  case class WorkbookMetadata(
      author: Set[User],
      contributors: Set[User],
      workbookTitle: LanguageMapContentId,
      languages: LanguageConfig,
      levels: LevelConfig = LevelConfig.none
  ) derives ReadWriter {
    /** The named authors as the workbook's title bar and the workbook editor show them, separated by commas. */
    def authorNames: String = author.map(_.name).filter(_.nonEmpty).toSeq.sorted.mkString(", ")
  }


  lazy val factory: WorkbookElementFactory[Workbook] = new WorkbookElementFactory[Workbook]() {
    /** Only the single-element text formats embed the referenced elements; a saved workbook lists them beside it. */
    override def serializedElementKeysThatContainOtherSerializations(element: WorkbookElementSerializable): Set[String] =
      Set("serializedElements").filter(element.allConstructorFields.contains)

    def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("sections").map(_.map(_.referencedId).toSet)

    def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, Workbook] =
      for {
        sections <- element.getAndResolveWorkbookElements[WorkbookSection]("sections", parsedElements)
        metadata <- element.getElementAs[WorkbookMetadata]("metadata")
      } yield Workbook(WorkbookId.of(element.elementId), metadata, sections)

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[ConstructorLikeSerializer.VariableDisplayConfig]] = {
      Map(
        0 -> List(VariableDisplayConfig("elementId", true)),
        1 -> List(VariableDisplayConfig("metadata", true)),
        2 -> List(VariableDisplayConfig("sections", false)),
        3 -> List(VariableDisplayConfig("serializedElements", false))
      )
    }

    override def toSerializableElement(workbook: Workbook): WorkbookElementSerializable =
      toFactoryBase(workbook).withElementAddedAs("metadata", workbook.metadata)
        .withElementsAddedAs[WorkbookElementReference]("sections", workbook.sections.map(_.asRef))

    override def addElementsToSerialization(element: Workbook): Map[String, Value] = {
      val allRequiredIds = element.sections.map(_.elementId).toSet ++ element.allChildrenFullSubtree.flatMap { child =>
        child.associatedFactory.idsRequiredForDeserialization(child.toSerialized).fold(error => throw error, identity)
      }
      val requiredToSerialize = element.allChildrenFullSubtree.filter(child => allRequiredIds.contains(child.elementId))
      Map(
        "serializedElements" -> writeJs(requiredToSerialize.map(_.toSerialized))
      )
    }
  }
}
