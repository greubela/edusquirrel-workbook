package it.evadid.workbook.interactions.slideshow

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.FeedbackEntity.TestEntity
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
import it.evadid.workbook.abstractions.grading.GradingImportance.{OPTIONAL_TEST, REQUIRED_TEST}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.serialization.WorkbookElementReference
import upickle.default.*

/** Whether every slide of `panels` was shown: for each slide, an answer in the history shows it. */
case class SlideshowGrader(panels: Seq[WorkbookElementReference], isRequired: Boolean) extends AnswersInHistoryGrader[SlideshowState]
  derives ReadWriter {
  def persistedName: String = SlideshowGrader.codec.persistedName

  override def runningBehavior: FeedbackRunningBehavior = RUN_ON_AT_LEAST_MINOR

  override def importance: GradingImportance = if (isRequired) REQUIRED_TEST else OPTIONAL_TEST

  override def gradingEntity: FeedbackEntity = TestEntity

  override protected def conditions: Seq[SlideshowState => Boolean] = panels.map(panel => (state: SlideshowState) => state.shownPanel.referencedId == panel.referencedId)

  override protected def feedback(met: Int, total: Int): Option[WorkbookContent] = Some(WorkbookContent(LanguageMap.mapBasedLanguageMap(
    if met == total then Map[AppLanguage.HumanLanguage, String](AppLanguage.English -> "All slides viewed.", AppLanguage.German -> "Alle Folien angesehen.",
      AppLanguage.Danish -> "Alle dias er set.", AppLanguage.French -> "Toutes les diapositives ont été vues.")
    else Map[AppLanguage.HumanLanguage, String](AppLanguage.English -> s"${total - met} slides remain.", AppLanguage.German -> s"${total - met} Folien fehlen noch.",
      AppLanguage.Danish -> s"${total - met} dias mangler.", AppLanguage.French -> s"Il reste ${total - met} diapositives."))))
}

object SlideshowGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[SlideshowGrader] = WorkbookInteractionGrader.codec("SlideshowGrader")
}
