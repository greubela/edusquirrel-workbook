package it.evadid.workbook.interactions.evacuation

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.Spreadsheet.Cell
import it.evadid.core.util.text.NumberText
import it.evadid.core.util.time.InfoUtil
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks

/** A flow run as a table ([[it.evadid.core.util.io.Spreadsheet]]) to download: one row per moment of the run's
  * [[EvacuationFlowSimulation.occupancy]], with the time in milliseconds, the people at each router of the graph in its
  * order and the people on their way. Routers have no names, so a column names its router's position. Times are whole
  * milliseconds, as a decimal point is no number to spreadsheets in German locales.
  */
object EvacuationFlowRunSheet {

  /** Language-map ids of the sheet's labels, in the simulators' part of `digitalWorkbooks`. */
  object Labels {
    val Time: LanguageMapContentId = DigitalWorkbooks("evacuationFlowSheetTime")
    /** A template of the router's x and y. */
    val Router: LanguageMapContentId = DigitalWorkbooks("evacuationFlowSheetRouter")
    /** A template of the exit's x and y. */
    val Exit: LanguageMapContentId = DigitalWorkbooks("evacuationFlowSheetExit")
    val OnTheWay: LanguageMapContentId = DigitalWorkbooks("evacuationFlowSheetOnTheWay")
    /** The file name's subject, before the strategy. */
    val File: LanguageMapContentId = DigitalWorkbooks("evacuationFlowSheetFile")
  }

  def rows(graph: EvaGraphModel, run: EvacuationFlowSimulation,
      text: (LanguageMapContentId, Seq[String]) => String): Vector[Vector[Cell]] = {
    val routers = graph.nodesList.toVector
    val header = Cell.Text(text(Labels.Time, Nil)) +: routers.map(router =>
      Cell.Text(text(if router.isExit then Labels.Exit else Labels.Router, Seq(NumberText(router.pos.x), NumberText(router.pos.y))))) :+
      Cell.Text(text(Labels.OnTheWay, Nil))
    header +: run.occupancy.map(moment =>
      Cell.Number(moment.timeInMs.toDouble) +: routers.map(router => Cell.Number(moment.at(router))) :+ Cell.Number(moment.onTheWay))
  }

  /** The download's name without extension: the time, the subject and the strategy. */
  def fileName(strategy: EvacuationFlowStrategy, text: (LanguageMapContentId, Seq[String]) => String): String =
    InfoUtil.downloadName(text(Labels.File, Nil) + " " + text(DigitalWorkbooks(strategy.textKey), Nil))
}
