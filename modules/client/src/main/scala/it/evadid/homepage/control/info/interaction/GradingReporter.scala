package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.control.InteractionController

import com.raquo.laminar.api.L.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.reports.{GradedPart, InteractionReport}

import scala.concurrent.Future
import scala.util.Try

/** One shared report of a graded part ([[GradedPart]]: an interaction, or a stage of a shared exercise) per history
  * update, independent of the number of mounted views; `requestGrading` checks the part's current answer on its graders.
  */
final class GradingReporter private(
    val isGradingSupported: Boolean,
    val isScaffoldingSupported: Boolean,
    val report: Signal[InteractionReport[?]],
    val graders: Seq[WorkbookInteractionGrader[?, ?]],
    val requestGrading: () => Future[?]
) {
  val summary = report.map(_.grading)
  val scaffolding = report.map(_.scaffolding)
  val checks = report.map(_.checks)
}

object GradingReporter {
  /** Capture F here; views receive format-independent reports without casts. A history whose answer cannot be read
    * reports the default answer ([[InteractionReport.of]]), so that the page still renders.
    */
  def apply[F <: InteractionFormat](part: GradedPart[F], interactions: InteractionController): GradingReporter = {
    val interaction = part.interaction
    val report = interactions.historySignal(interaction).map { history =>
      val report = part.report(Try(history))
      report.unreadable.foreach(error =>
        interactions.logger.logExceptionWarn(s"Reported the default answer of ${interaction.keyForSerialization}: its history cannot be read", error))
      report: InteractionReport[?]
    }
    // A stage shows no hints: the history keeps one hint per answer, not one per stage (docs/architecture/programming-exercise-stages.md).
    new GradingReporter(part.graders.nonEmpty, interaction.scaffoldingElement.nonEmpty && (part.element eq interaction),
      report, part.graders, () => interactions.requestGrading(interaction, part.graders))
  }
}
