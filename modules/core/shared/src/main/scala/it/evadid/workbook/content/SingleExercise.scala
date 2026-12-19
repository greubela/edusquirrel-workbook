package it.evadid.workbook.content

import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.session.AllWorkbookInfo

/** Programming exercises that open on their own on the Eva page (`homepage/evaEditor`), so that a link can hand out
  * a single exercise: addressed by their workbook's id and their element id, which together stay valid once workbooks
  * come from the server. This is the one place that resolves such an address (from the catalogue's workbook factories
  * today, from the server later) and decides which exercises offer one; only the workbooks in [[workbookIds]] do.
  */
object SingleExercise {
  /** The workbooks whose programming exercises open on their own. */
  val workbookIds: Set[String] = Set("MonksWorkbook", "EmbroideryWorkbook")

  /** The page's query parameters naming the workbook and the exercise. */
  val WorkbookParameter = "workbook"
  val ExerciseParameter = "exercise"

  final case class Address(workbookId: String, exerciseId: String) {
    /** The Eva page's query for this exercise; ids consist of letters, digits and `-`, so they need no escaping. */
    def query: String = s"?$WorkbookParameter=$workbookId&$ExerciseParameter=$exerciseId"

    /** The Eva page with this exercise, relative to `homepage/`: the one place that builds the link to it. */
    def path: String = "evaEditor/" + query
  }

  object Address {
    /** The address a page's query names (`parameter` reads one of its parameters); none unless it names both. */
    def fromQuery(parameter: String => Option[String]): Option[Address] =
      for {
        workbook <- parameter(WorkbookParameter).map(_.trim).filter(_.nonEmpty)
        exercise <- parameter(ExerciseParameter).map(_.trim).filter(_.nonEmpty)
      } yield Address(workbook, exercise)
  }

  /** An exercise found for an address: its workbook, opened as on its page (`page`, relative to `homepage/`), and the
    * section holding it.
    */
  final case class Found(workbook: AllWorkbookInfo, page: String, section: WorkbookSection, exercise: ProgrammingExercise)

  /** The address of `exercise` in the workbook `workbookId`, if it opens on its own. */
  def addressOf(workbookId: String, exercise: WorkbookInteractionElement[? <: InteractionFormat]): Option[Address] =
    exercise match {
      case programming: ProgrammingExercise if workbookIds(workbookId) => Some(Address(workbookId, programming.elementId))
      case _ => None
    }

  /** The exercise `address` names, if its workbook offers it. */
  def find(address: Address): Option[Found] =
    if !workbookIds(address.workbookId) then None
    else DigitalWorkbookCatalog.entries.flatMap(_.native).iterator.map(native => native -> native.factory())
      .find((_, factory) => factory.workbookId == address.workbookId)
      .flatMap { (native, factory) =>
        val info = factory.createEverything
        info.loadedWorkbook.interactionsInReadingOrder.collectFirst {
          case (section, exercise: ProgrammingExercise) if addressOf(address.workbookId, exercise).contains(address) =>
            Found(info, native.page, section, exercise)
        }
      }
}
