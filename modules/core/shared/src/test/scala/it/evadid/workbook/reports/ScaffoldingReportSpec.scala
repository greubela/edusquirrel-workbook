package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.abstractions.scaffolding.ScaffoldingStatus.*
import java.time.Instant
import munit.FunSuite

class ScaffoldingReportSpec extends FunSuite {
  private def report(status: ScaffoldingStatus, entity: FeedbackEntity = FeedbackEntity.SystemEntity) =
    ScaffoldingReport(Some(ScaffoldingResult[String, Unit]("answer", status, entity, None, Instant.EPOCH)))

  test("missing, pending and failed hints expose status without presenting feedback") {
    val examples = Seq(
      ScaffoldingReport(None) -> ScaffoldingReport.Status.NotRequested,
      report(ScaffoldingRequestedButNotFinished()) -> ScaffoldingReport.Status.Pending,
      report(ScaffoldingError("connection failed")) -> ScaffoldingReport.Status.Error)
    examples.foreach { (current, expected) =>
      assertEquals(current.status, expected)
      assertEquals(current.feedback, None)
      assert(!current.isAiHint)
      assert(!current.isFallbackHint)
    }
    assert(!report(ScaffoldingError("failed"), FeedbackEntity.LlmEntity).isAiHint)
  }

  test("ready feedback preserves its language map and only LLM feedback is marked AI, all other as a fallback") {
    val feedback = LanguageMap.universalMap[HumanLanguage]("Try a loop")
    Seq(FeedbackEntity.LlmEntity, FeedbackEntity.TestEntity, FeedbackEntity.SystemEntity).foreach { entity =>
      val current = report(ScaffoldingFeedback(feedback), entity)
      assertEquals(current.status, ScaffoldingReport.Status.Ready)
      assertEquals(current.feedback.map(_.getInLanguage(English)), Some("Try a loop"))
      assertEquals(current.isAiHint, entity == FeedbackEntity.LlmEntity)
      assertEquals(current.isFallbackHint, entity != FeedbackEntity.LlmEntity)
    }
  }
}
