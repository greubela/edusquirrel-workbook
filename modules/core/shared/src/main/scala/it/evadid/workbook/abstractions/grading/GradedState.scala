package it.evadid.workbook.abstractions.grading

import it.evadid.workbook.reports.GradingSummary

/** The results of an answer's graders; computed by the feedback control. */
case class GradedState[T, GA]
(
    state: T,
    graderResultMap: Map[WorkbookInteractionGrader[T, GA], GradingResult[T, GA]]
) {

  lazy val testsWithResults: Set[GradingResult[T, GA]] = graderResultMap.values.toSet

  /** The aggregate of the results ([[GradingSummary.status]]). */
  def totalEvaluation(): GradingSummary.Status =
    GradingSummary(graderResultMap.keys.toSeq, this).status

  /** These results with `gradingElements` that have none as not requested. */
  def withNotRequested(gradingElements: Seq[WorkbookInteractionGrader[T, GA]]): GradedState[T, GA] =
    GradedState[T, GA](state, gradingElements.map(grader => grader -> graderResultMap.getOrElse(grader, GradingResult.notRequested(grader, state))).toMap)

}

object GradedState {

  def apply[T, GA](state: T) = new GradedState[T, GA](state, Map())
}
