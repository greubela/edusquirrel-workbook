package it.evadid.workbook.session

import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.abstractions.ElementId

case class AllWorkbookInfo(
    loadedWorkbook: Workbook,
    config: WorkbookConfig,
    estimatedDurations: Map[String, Double]) derives upickle.default.ReadWriter {

  override def toString: String = s"AllWorkbookInfo(loadedWorkbook: ${loadedWorkbook.metadata.workbookTitle}, config: $config, estimatedDurations: $estimatedDurations)"

  /** A saved session continued in this definition: its open section (`activeSection`, by id) where this definition
    * still has it, and its saved `durations`.
    */
  def continuing(activeSection: Option[ElementId], durations: Map[String, Double]): AllWorkbookInfo =
    AllWorkbookInfo(loadedWorkbook, WorkbookConfig(activeSection.flatMap(id => loadedWorkbook.sections.find(_.elementId == id))), durations)

}
