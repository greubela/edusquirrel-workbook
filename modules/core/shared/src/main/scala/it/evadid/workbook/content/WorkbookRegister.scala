package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.content.DigitalWorkbookCatalog.NativeWorkbook
import it.evadid.workbook.content.test.CreateTestWorkbook

/** Every workbook that has a page of its own ([[SiteRoute.Workbook]]), by the page's id: the catalogue's native workbooks
  * ([[DigitalWorkbookCatalog]], the one list of them) and the developers' design workbook, which the catalogue does not
  * list. The one place that turns a page's id or a workbook's own id into its workbook, for the pages, the single
  * exercise links ([[SingleExercise]]), the class overview ([[ClassOverviewAddress]]), session files and the review.
  * The shape of the day is not among them: it has a workbook for each exercise ([[ShapeOfTheDay]]).
  */
object WorkbookRegister {
  /** The design workbook's page id. */
  val Design = "design"

  /** The workbooks by their page's id, in the catalogue's order and the design workbook last. */
  val pages: Seq[(String, NativeWorkbook)] =
    DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(entry.id -> _)) :+
      (Design -> NativeWorkbook(() => CreateTestWorkbook(), turtle = true))

  /** The workbook of the page `id`. */
  def named(id: String): Option[NativeWorkbook] = pages.collectFirst { case (`id`, workbook) => workbook }

  /** The page id of the workbook whose own id is `workbookId`. */
  def idOf(workbookId: WorkbookId): Option[String] = byWorkbookId(workbookId).map(_._1)

  /** The factory of the workbook whose own id is `workbookId`, which gives its current definition. */
  def factory(workbookId: WorkbookId): Option[WorkbookFactory] = byWorkbookId(workbookId).map(_._2)

  private def byWorkbookId(workbookId: WorkbookId): Option[(String, WorkbookFactory)] =
    pages.iterator.map((id, workbook) => id -> workbook.factory()).find(_._2.workbookId == workbookId)
}
