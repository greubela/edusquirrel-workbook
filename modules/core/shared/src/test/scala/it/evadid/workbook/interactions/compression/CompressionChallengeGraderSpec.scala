package it.evadid.workbook.interactions.compression

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.support.OfflineController
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class CompressionChallengeGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val rle = CompressionExperimentInteraction(ElementId("rle"), LanguageMapContentId("test/rle"), RunLengthText(),
    List(CompressionChallenge.RunLengthSave50, CompressionChallenge.RunLengthLongRun))

  test("a challenge stays reached once the history reached it, whatever the learner types afterwards") {
    val answers = OfflineController.of(rle)
    val List(save50, longRun) = rle.gradingElements.toList: @unchecked

    def edit(text: String): Future[(Option[Verdict], Option[Verdict])] = {
      answers.setStateFromUserInteraction(rle, RunLengthText(text), MAJOR)
      answers.feedback(rle).getOrCalculateGrading().map(r => (r.graderResultMap(save50).verdict, r.graderResultMap(longRun).verdict))
    }

    for {
      start <- edit("ABCDE")
      reached <- edit("A" * 12)
      after <- edit("ABCDE")
    } yield assertEquals(Seq(start, reached, after), Seq((Some(Verdict.Incorrect), Some(Verdict.Incorrect)),
      (Some(Verdict.Correct), Some(Verdict.Correct)), (Some(Verdict.Correct), Some(Verdict.Correct))))
  }

  test("an experiment without challenges has no graders") {
    assertEquals(CompressionExperimentInteraction(ElementId("text"), LanguageMapContentId("test/text"), RunLengthText()).gradingElements, Nil)
  }
}
