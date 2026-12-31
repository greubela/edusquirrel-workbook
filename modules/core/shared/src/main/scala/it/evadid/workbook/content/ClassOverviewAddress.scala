package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId

/** The class overview's page ([[SiteTool.ClassOverview]]): a teacher's overview of the answers their class shared for
  * one workbook, named by the query's `workbook` parameter as on the single exercise pages ([[SingleExercise]]).
  */
object ClassOverviewAddress {
  /** The page for the workbook whose own id is `workbookId`, relative to the site's root; none for a workbook without a
    * page of its own ([[WorkbookRegister]]).
    */
  def href(workbookId: WorkbookId): Option[String] = WorkbookRegister.idOf(workbookId).map(id =>
    s"${SiteRoute.Tool(SiteTool.ClassOverview).href}?${SingleExercise.WorkbookParameter}=$id")

  /** The workbook the page's query names (`parameter` reads one of its parameters): its page id and factory. */
  def workbook(parameter: String => Option[String]): Option[(String, WorkbookFactory)] =
    parameter(SingleExercise.WorkbookParameter).map(_.trim).filter(_.nonEmpty).flatMap(id => WorkbookRegister.named(id).map(id -> _.factory()))
}
