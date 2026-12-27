package it.evadid.workbook.content

import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.session.AllWorkbookInfo

/** Programming exercises that open on their own on the Eva page ([[SiteEditor.Eva]]), so that a link can hand out a
  * single exercise: addressed by their workbook's page (its catalogue id, as in [[SiteRoute.Workbook]]) and their element
  * id, which together stay valid once workbooks come from the server. This is the one place that resolves such an address
  * (from the catalogue's workbook factories today, from the server later) and decides which exercises offer one: the
  * programming exercises with an editor ([[opensOnItsOwn]]) of the workbooks in [[workbooks]]. Every line asks
  * [[addressOf]] whether to offer the link.
  */
object SingleExercise {
  /** The catalogue ids of the workbooks whose programming exercises open on their own. */
  val workbooks: Set[String] = Set("monks", "embroidery")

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

  /** An exercise found for an address: its workbook, opened as on its page (`page`), and the section holding it. */
  final case class Found(workbook: AllWorkbookInfo, page: SiteRoute, section: WorkbookSection, exercise: ProgrammingExercise)

  /** Whether `exercise` opens on its own: a programming exercise that is edited (a read-only project is only shown). */
  private def opensOnItsOwn(exercise: ProgrammingExercise): Boolean = !exercise.editorConfig.readOnly

  /** The address of `exercise` in the workbook whose own id is `workbookId`, if it opens on its own. */
  def addressOf(workbookId: ElementId, exercise: WorkbookInteractionElement[? <: InteractionFormat]): Option[Address] =
    exercise match {
      case programming: ProgrammingExercise if opensOnItsOwn(programming) =>
        DigitalWorkbookCatalog.entryOf(workbookId).map(_.id).filter(workbooks).map(Address(_, programming.elementId))
      case _ => None
    }

  /** The exercise `address` names, if its workbook offers it. */
  def find(address: Address): Option[Found] =
    if !workbooks(address.workbook) then None
    else SiteRoute.workbookFactory(address.workbook).flatMap { factory =>
      val info = factory.createEverything
      info.loadedWorkbook.partsInReadingOrder.collectFirst {
        case (section, GradedPart(exercise: ProgrammingExercise, _, _)) if exercise.elementId == address.exerciseId && opensOnItsOwn(exercise) =>
          Found(info, SiteRoute.Workbook(address.workbook), section, exercise)
      }
    }
}
