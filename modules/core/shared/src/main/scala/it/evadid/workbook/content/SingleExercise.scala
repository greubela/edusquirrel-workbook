package it.evadid.workbook.content

import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookId, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFlowInteraction, EvacuationSimulationInteraction}
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.session.AllWorkbookInfo

import java.time.LocalDate

/** Exercises that open on their own on the page of their editor ([[SiteEditor]]), so that a link can hand out a single
  * exercise: addressed by their editor's page, their workbook's name (its catalogue id, as in [[SiteRoute.Workbook]], or
  * [[ShapeOfTheDay.page]]) and their element id, which together stay valid once workbooks come from the server. This is
  * the one place that resolves such an address (from the catalogue's workbook factories and [[ShapeOfTheDay]] today,
  * from the server later) and decides which exercises offer one and on which page ([[Opened]]): those of the workbooks
  * in [[workbooks]], of the shape of the day only those due by today ([[ShapeOfTheDay.isDue]]). Every line asks
  * [[addressOf]] whether to offer the link.
  */
object SingleExercise {
  /** The names of the workbooks whose exercises open on their own. */
  val workbooks: Set[String] = Set("monks", "embroidery", "evacuation", ShapeOfTheDay.page)

  /** An exercise that opens on its own, by the editor that shows it: the one place that decides which exercises do and on
    * which page ([[editor]]). Pages show it by matching on its case.
    */
  enum Opened(val editor: SiteEditor) {
    /** A programming exercise that is edited (a read-only project is only shown). */
    case Programming(exercise: ProgrammingExercise) extends Opened(SiteEditor.Eva)
    case EvacuationFloor(exercise: EvacuationConstructFloorInteraction) extends Opened(SiteEditor.EvacuationGrid)
    case EvacuationSimulation(exercise: EvacuationSimulationInteraction) extends Opened(SiteEditor.EvacuationGrid)
    case EvacuationFlow(exercise: EvacuationFlowInteraction) extends Opened(SiteEditor.EvacuationFlow)

    def interaction: WorkbookInteractionElement[? <: InteractionFormat] = this match {
      case Programming(exercise) => exercise
      case EvacuationFloor(exercise) => exercise
      case EvacuationSimulation(exercise) => exercise
      case EvacuationFlow(exercise) => exercise
    }
  }

  object Opened {
    /** How `exercise` opens on its own, if it does. */
    def of(exercise: WorkbookInteractionElement[? <: InteractionFormat]): Option[Opened] = exercise match {
      case programming: ProgrammingExercise => Option.unless(programming.editorConfig.readOnly)(Programming(programming))
      case floor: EvacuationConstructFloorInteraction => Some(EvacuationFloor(floor))
      case simulation: EvacuationSimulationInteraction => Some(EvacuationSimulation(simulation))
      case flow: EvacuationFlowInteraction => Some(EvacuationFlow(flow))
      case _ => None
    }
  }

  /** The factory of the workbook named `name` holding `exerciseId`, and the page that leads back from that exercise: the
    * workbook's page, or the catalogue for the shape of the day, whose own page would only come back to today's
    * exercise. The shape of the day's workbook holds only that exercise ([[ShapeOfTheDay.workbookWith]]).
    */
  private def workbookNamed(name: String, exerciseId: ElementId): Option[(WorkbookFactory, SiteRoute)] =
    if name == ShapeOfTheDay.page then ShapeOfTheDay.workbookWith(exerciseId).map((_, SiteRoute.Catalogue))
    else SiteRoute.workbookFactory(name).map((_, SiteRoute.Workbook(name)))

  /** The name of the workbook whose own id is `workbookId`. */
  private def nameOf(workbookId: WorkbookId): Option[String] =
    if workbookId == ShapeOfTheDay.workbookId then Some(ShapeOfTheDay.page)
    else DigitalWorkbookCatalog.entryOf(workbookId).map(_.id)

  /** How `exercise` of the workbook `name` opens by `today`: an exercise of the shape of the day once it is due. */
  private def openedBy(name: String, exercise: WorkbookInteractionElement[? <: InteractionFormat], today: LocalDate): Option[Opened] =
    Opened.of(exercise).filter(_ => name != ShapeOfTheDay.page || ShapeOfTheDay.isDue(exercise.elementId, today))

  /** The page's query parameters naming the workbook and the exercise. */
  val WorkbookParameter = "workbook"
  val ExerciseParameter = "exercise"

  final case class Address(editor: SiteEditor, workbook: String, exerciseId: ElementId) {
    /** The editor's page query for this exercise; ids consist of letters, digits and `-`, so they need no escaping. */
    def query: String = s"?$WorkbookParameter=$workbook&$ExerciseParameter=${exerciseId.text}"

    /** The editor's page with this exercise, relative to the site's root: the one place that builds the link to it. */
    def href: String = SiteRoute.Editor(editor).href + query
  }

  object Address {
    /** The address the query of `editor`'s page names (`parameter` reads one of its parameters); none unless it names
      * both.
      */
    def fromQuery(editor: SiteEditor, parameter: String => Option[String]): Option[Address] =
      for {
        workbook <- parameter(WorkbookParameter).map(_.trim).filter(_.nonEmpty)
        exercise <- parameter(ExerciseParameter).map(_.trim).filter(_.nonEmpty)
      } yield Address(editor, workbook, ElementId(exercise))
  }

  /** An exercise found for an address: its workbook, the page leading back from it (`page`), and the section holding it. */
  final case class Found(workbook: AllWorkbookInfo, page: SiteRoute, section: WorkbookSection, exercise: Opened)

  /** The address of `exercise` in the workbook whose own id is `workbookId`, if it opens on its own by `today`. */
  def addressOf(workbookId: WorkbookId, exercise: WorkbookInteractionElement[? <: InteractionFormat], today: LocalDate): Option[Address] =
    nameOf(workbookId).filter(workbooks).flatMap(name => openedBy(name, exercise, today).map(opened => Address(opened.editor, name, exercise.elementId)))

  /** The exercise `address` names, if its workbook offers it on the address's page by `today`. */
  def find(address: Address, today: LocalDate): Option[Found] =
    if !workbooks(address.workbook) then None
    else workbookNamed(address.workbook, address.exerciseId).flatMap { (factory, page) =>
      val info = factory.createEverything
      exerciseIn(info.loadedWorkbook, address, today).map((section, exercise) => Found(info, page, section, exercise))
    }

  /** The exercise `address` names in `workbook`, the workbook it names, with its section, if it opens on the address's
    * page by `today`.
    */
  private[content] def exerciseIn(workbook: Workbook, address: Address, today: LocalDate): Option[(WorkbookSection, Opened)] =
    // An exercise of any level's variant opens on its own; a stage of a shared exercise is no exercise of its own.
    workbook.partsOfAllLevels.iterator.flatMap((section, part) => (part.element match {
      case exercise: WorkbookInteractionElement[?] if exercise.elementId == address.exerciseId => openedBy(address.workbook, exercise, today)
      case _ => None
    }).filter(_.editor == address.editor).map((section, _))).nextOption()

  /** What the page of `editor` shows for its query (`parameter` reads one of its parameters) by `today`: the exercise it
    * names (`Right`), or else whether it named one that was not found (`Left(Some(...))`).
    */
  def ofPage(editor: SiteEditor, parameter: String => Option[String], today: LocalDate): Either[Option[Address], Found] = {
    val address = Address.fromQuery(editor, parameter)
    address.flatMap(find(_, today)).toRight(address)
  }
}
