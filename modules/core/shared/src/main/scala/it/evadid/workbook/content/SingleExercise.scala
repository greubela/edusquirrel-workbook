package it.evadid.workbook.content

import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookId, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.session.AllWorkbookInfo

import java.time.LocalDate

/** Programming exercises that open on their own on the Eva page ([[SiteEditor.Eva]]), so that a link can hand out a
  * single exercise: addressed by their workbook's name (its catalogue id, as in [[SiteRoute.Workbook]], or
  * [[ShapeOfTheDay.page]]) and their element id, which together stay valid once workbooks come from the server. This is
  * the one place that resolves such an address (from the catalogue's workbook factories and [[ShapeOfTheDay]] today,
  * from the server later) and decides which exercises offer one: the programming exercises with an editor
  * ([[opensOnItsOwn]]) of the workbooks in [[workbooks]], of the shape of the day only those due by today
  * ([[ShapeOfTheDay.isDue]]). Every line asks [[addressOf]] whether to offer the link.
  */
object SingleExercise {
  /** The names of the workbooks whose programming exercises open on their own. */
  val workbooks: Set[String] = Set("monks", "embroidery", ShapeOfTheDay.page)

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

  /** Whether `exercise` of the workbook `name` may open by `today`: an exercise of the shape of the day once it is due. */
  private def isOpen(name: String, exercise: ProgrammingExercise, today: LocalDate): Boolean =
    opensOnItsOwn(exercise) && (name != ShapeOfTheDay.page || ShapeOfTheDay.isDue(exercise.elementId, today))

  /** The page's query parameters naming the workbook and the exercise. */
  val WorkbookParameter = "workbook"
  val ExerciseParameter = "exercise"

  final case class Address(workbook: String, exerciseId: ElementId) {
    /** The Eva page's query for this exercise; ids consist of letters, digits and `-`, so they need no escaping. */
    def query: String = s"?$WorkbookParameter=$workbook&$ExerciseParameter=${exerciseId.text}"

    /** The Eva page with this exercise, relative to the site's root: the one place that builds the link to it. */
    def href: String = SiteRoute.Editor(SiteEditor.Eva).href + query
  }

  object Address {
    /** The address a page's query names (`parameter` reads one of its parameters); none unless it names both. */
    def fromQuery(parameter: String => Option[String]): Option[Address] =
      for {
        workbook <- parameter(WorkbookParameter).map(_.trim).filter(_.nonEmpty)
        exercise <- parameter(ExerciseParameter).map(_.trim).filter(_.nonEmpty)
      } yield Address(workbook, ElementId(exercise))
  }

  /** An exercise found for an address: its workbook, the page leading back from it (`page`), and the section holding it. */
  final case class Found(workbook: AllWorkbookInfo, page: SiteRoute, section: WorkbookSection, exercise: ProgrammingExercise)

  /** Whether `exercise` opens on its own: a programming exercise that is edited (a read-only project is only shown). */
  private def opensOnItsOwn(exercise: ProgrammingExercise): Boolean = !exercise.editorConfig.readOnly

  /** The address of `exercise` in the workbook whose own id is `workbookId`, if it opens on its own by `today`. */
  def addressOf(workbookId: WorkbookId, exercise: WorkbookInteractionElement[? <: InteractionFormat], today: LocalDate): Option[Address] =
    exercise match {
      case programming: ProgrammingExercise =>
        nameOf(workbookId).filter(workbooks).filter(isOpen(_, programming, today)).map(Address(_, programming.elementId))
      case _ => None
    }

  /** The exercise `address` names, if its workbook offers it by `today`. */
  def find(address: Address, today: LocalDate): Option[Found] =
    if !workbooks(address.workbook) then None
    else workbookNamed(address.workbook, address.exerciseId).flatMap { (factory, page) =>
      val info = factory.createEverything
      exerciseIn(info.loadedWorkbook, address, today).map((section, exercise) => Found(info, page, section, exercise))
    }

  /** The exercise `address` names in `workbook`, the workbook it names, with its section, if it opens by `today`. */
  private[content] def exerciseIn(workbook: Workbook, address: Address, today: LocalDate): Option[(WorkbookSection, ProgrammingExercise)] =
    // An exercise of any level's variant opens on its own.
    workbook.partsOfAllLevels.collectFirst {
      case (section, GradedPart(exercise: ProgrammingExercise, _, _))
        if exercise.elementId == address.exerciseId && isOpen(address.workbook, exercise, today) => (section, exercise)
    }
}
