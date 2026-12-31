package it.evadid.workbook.interactions

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import upickle.default.ReadWriter

/** What an exercise says about one of its items (a choice's option, an assignment's item): `wrongFeedback` while the
  * learner has it wrong, and `explanation`, why its answer is right, once the whole exercise is right.
  */
case class ItemFeedback(wrongFeedback: Option[LanguageMapContentId] = None, explanation: Option[LanguageMapContentId] = None) derives ReadWriter

object ItemFeedback {
  /** The wrong feedback of the items `wrong` (indices into `items`), in item order. */
  def ofWrong(items: Seq[ItemFeedback], wrong: Set[Int]): Seq[LanguageMapContentId] =
    items.indices.filter(wrong).flatMap(items(_).wrongFeedback)

  /** Feedback texts of several items as a grader shows them: together, none where there are none. */
  def shown(texts: Seq[LanguageMapContentId]): Option[WorkbookContent] =
    Option.when(texts.nonEmpty)(WorkbookContent.CombinedContent(texts.map(WorkbookContent(_))))
}
