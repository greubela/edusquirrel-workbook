package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent
import upickle.default.*

/** How a grader judged an answer. A grader that could not judge it gives no verdict but fails
  * ([[it.evadid.workbook.abstractions.feedback.FeedbackOutcome.Failed]]).
  */
enum Verdict derives ReadWriter {
  case Correct, PartiallyCorrect, Incorrect

  def isCorrect: Boolean = this == Correct
}

/** A grader's judgement of an answer: its `verdict`, the `feedback` it shows and the grader's own `data`, e.g. the
  * conversation with the LLM.
  */
final case class Assessment[GA](verdict: Verdict, feedback: Option[WorkbookContent], data: Option[GA]) {
  def isCorrect: Boolean = verdict.isCorrect

  /** This assessment, taking from `other` the languages its feedback lacks. */
  def withTranslationsOf(other: Assessment[GA]): Assessment[GA] = (other.feedback, feedback) match {
    case (Some(old: WorkbookContent.LanguageMapBasedContent), Some(current: WorkbookContent.LanguageMapBasedContent)) =>
      copy(feedback = Some(WorkbookContent(current.languageMap.withFallback(old.languageMap))))
    case (previous, None) => copy(feedback = previous)
    case _ => this
  }
}

object Assessment {
  def apply[GA](verdict: Verdict): Assessment[GA] = Assessment(verdict, None, None)

  def apply[GA](verdict: Verdict, feedback: LanguageMap[HumanLanguage], data: Option[GA]): Assessment[GA] =
    Assessment(verdict, Some(WorkbookContent(feedback)), data)

  def apply[GA](verdict: Verdict, feedback: LanguageMapContentId, data: Option[GA]): Assessment[GA] =
    Assessment(verdict, Some(WorkbookContent(feedback)), data)

  given [GA: ReadWriter]: ReadWriter[Assessment[GA]] = macroRW
}
