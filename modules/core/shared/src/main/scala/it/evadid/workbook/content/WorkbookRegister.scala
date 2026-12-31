package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.content.test.CreateTestWorkbook

/** Every workbook that has a page of its own ([[SiteRoute.Workbook]]), by the page's id: the catalogue's native workbooks
  * ([[DigitalWorkbookCatalog]], the one list of them) and the developers' design workbook, which the catalogue does not
  * list. The one place that turns a page's id or a workbook's own id into its workbook, for the pages, the single
  * exercise links ([[SingleExercise]]), the class overview ([[ClassOverviewAddress]]), session files and the review.
  * The shape of the day is not among them: it has a workbook for each exercise ([[ShapeOfTheDay]]).
  */
object WorkbookRegister {
  /** The design workbook's page id. A constant, so that the catalogue and the routes, which name it while they are
    * initialised, do not initialise this object, which itself reads the catalogue (parallel tests would otherwise
    * deadlock on the cycle).
    */
  final val Design = "design"

  /** The workbooks' factories by their page's id, in the catalogue's order and the design workbook last. */
  val pages: Seq[(String, () => WorkbookFactory)] =
    DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(entry.id -> _)) :+ (Design -> (() => CreateTestWorkbook()))

  /** The factory of the workbook of the page `id`. */
  def named(id: String): Option[WorkbookFactory] = pages.collectFirst { case (`id`, factory) => factory() }

  /** The page id of the workbook whose own id is `workbookId`. */
  def idOf(workbookId: WorkbookId): Option[String] = byWorkbookId(workbookId).map(_._1)

  /** The factory of the workbook whose own id is `workbookId`, which gives its current definition. */
  def factory(workbookId: WorkbookId): Option[WorkbookFactory] = byWorkbookId(workbookId).map(_._2)

  private def byWorkbookId(workbookId: WorkbookId): Option[(String, WorkbookFactory)] =
    pages.iterator.map((id, factory) => id -> factory()).find(_._2.workbookId == workbookId)
}
