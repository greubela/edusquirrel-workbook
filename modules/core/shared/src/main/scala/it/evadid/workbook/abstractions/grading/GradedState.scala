package it.evadid.workbook.abstractions.grading

import it.evadid.core.util.collection.MapUtils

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

  def merge(other: GradedState[T, GA]): GradedState[T, GA] = {
    val merged = MapUtils.mergeMaps[WorkbookInteractionGrader[T, GA], GradingResult[T, GA]](graderResultMap, other.graderResultMap, (k, v1, v2) => v1.merge(v2))
    GradedState(state, merged)
  }

}

object GradedState {

  def apply[T, GA](state: T) = new GradedState[T, GA](state, Map())
}
