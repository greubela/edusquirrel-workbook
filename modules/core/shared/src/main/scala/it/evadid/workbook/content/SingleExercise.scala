package it.evadid.workbook.content

import it.evadid.core.datastructures.language.MessageText
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookId, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFlowInteraction, EvacuationSimulationInteraction}
import it.evadid.workbook.interactions.network.NetworkTrainingInteraction
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.session.AllWorkbookInfo

/** Exercises that open on their own on the page of their editor ([[SiteEditor]]), so that a link can hand out a single
  * exercise: addressed by their editor's page, their workbook's page id ([[SiteRoute.Workbook]]) and their element id,
  * which together stay valid once workbooks come from the server. This is the one place that resolves such an address
  * (from [[WorkbookRegister]] today, from the server later) and decides which exercises offer one and on which page
  * ([[Opened]]): those of every workbook with a page of its own. Every line asks [[addressOf]] whether to offer the link.
  */
object SingleExercise {
  /** An exercise that opens on its own, by the editor that shows it: the one place that decides which exercises do and on
    * which page ([[editor]]). Pages show it by matching on its case.
    */
  enum Opened(val editor: SiteEditor, val interaction: WorkbookInteractionElement[? <: InteractionFormat]) {
    /** A programming exercise that is edited (a read-only project is only shown). */
    case Programming(exercise: ProgrammingExercise) extends Opened(SiteEditor.Eva, exercise)
    case EvacuationFloor(exercise: EvacuationConstructFloorInteraction) extends Opened(SiteEditor.EvacuationGrid, exercise)
    case EvacuationSimulation(exercise: EvacuationSimulationInteraction) extends Opened(SiteEditor.EvacuationGrid, exercise)
    case EvacuationFlow(exercise: EvacuationFlowInteraction) extends Opened(SiteEditor.EvacuationFlow, exercise)
    case NetworkTraining(exercise: NetworkTrainingInteraction) extends Opened(SiteEditor.NetworkTrainer, exercise)
  }

  object Opened {
    /** How `exercise` opens on its own, if it does. */
    def of(exercise: WorkbookInteractionElement[? <: InteractionFormat]): Option[Opened] = exercise match {
      case programming: ProgrammingExercise => Option.unless(programming.editorConfig.readOnly)(Programming(programming))
      case floor: EvacuationConstructFloorInteraction => Some(EvacuationFloor(floor))
      case simulation: EvacuationSimulationInteraction => Some(EvacuationSimulation(simulation))
      case flow: EvacuationFlowInteraction => Some(EvacuationFlow(flow))
      case training: NetworkTrainingInteraction => Some(NetworkTraining(training))
      case _ => None
    }
  }

  /** The page's query parameters naming the workbook and the exercise. */
  val WorkbookParameter = "workbook"
  val ExerciseParameter = "exercise"

  /** The query parameter that hides the link back to the workbook with the value `false`. */
  val ShowsWorkbookParameter = "showsWorkbook"

  /** Where an exercise opens on its own; its page leads back to its workbook if it `showsWorkbook`. */
  final case class Address(editor: SiteEditor, workbook: String, exerciseId: ElementId, showsWorkbook: Boolean = true) {
    /** The editor's page query for this exercise; ids consist of letters, digits and `-`, so they need no escaping. */
    def query: String = s"?$WorkbookParameter=$workbook&$ExerciseParameter=${exerciseId.text}" +
      (if showsWorkbook then "" else s"&$ShowsWorkbookParameter=false")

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
      } yield Address(editor, workbook, ElementId(exercise), !parameter(ShowsWorkbookParameter).contains("false"))
  }

  /** The exercise found for `address`: its workbook and what names it there (`title`): the title of its card in a
    * selection (`ExerciseSelection`), else of the section holding it.
    */
  final case class Found(address: Address, workbook: AllWorkbookInfo, title: MessageText, exercise: Opened) {
    /** The page leading back from the exercise, if it leads back: its workbook's. */
    def page: Option[SiteRoute] = Option.when(address.showsWorkbook)(SiteRoute.Workbook(address.workbook))
  }

  /** The address of `exercise` in the workbook whose own id is `workbookId`, if it opens on its own. */
  def addressOf(workbookId: WorkbookId, exercise: WorkbookInteractionElement[? <: InteractionFormat]): Option[Address] =
    WorkbookRegister.idOf(workbookId).flatMap(name => Opened.of(exercise).map(opened => Address(opened.editor, name, exercise.elementId)))

  /** The exercise `address` names, if its workbook offers it on the address's page. */
  def find(address: Address): Option[Found] =
    WorkbookRegister.named(address.workbook).flatMap { factory =>
      val info = factory.createEverything
      exerciseIn(info.loadedWorkbook, address).map { (section, exercise) =>
        Found(address, info, section.choiceOf(exercise.interaction).fold(MessageText.Entry(section.metadata.sectionTitle))(_._2.title), exercise)
      }
    }

  /** The exercise `address` names in `workbook`, the workbook it names, with its section, if it opens on the address's
    * page.
    */
  private[content] def exerciseIn(workbook: Workbook, address: Address): Option[(WorkbookSection, Opened)] =
    // An exercise of any level's variant opens on its own; a stage of a shared exercise is no exercise of its own, its
    // line links to the whole shared exercise, found in the section of its first stage.
    workbook.partsOfAllLevels.iterator.filter(_._2.interaction.elementId == address.exerciseId)
      .flatMap((section, part) => Opened.of(part.interaction).filter(_.editor == address.editor).map((section, _)))
      .nextOption()

  /** What the page of `editor` shows for its query (`parameter` reads one of its parameters): the exercise it names
    * (`Right`), or else whether it named one that was not found (`Left(Some(...))`).
    */
  def ofPage(editor: SiteEditor, parameter: String => Option[String]): Either[Option[Address], Found] = {
    val address = Address.fromQuery(editor, parameter)
    address.flatMap(find).toRight(address)
  }
}
