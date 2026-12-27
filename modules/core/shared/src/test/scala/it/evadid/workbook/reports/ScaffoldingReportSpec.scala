package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.scaffolding.Hint
import java.time.Instant
import munit.FunSuite

class ScaffoldingReportSpec extends FunSuite {
  private def ended(outcome: FeedbackOutcome[Hint[Unit]]) = ScaffoldingReport(FeedbackState.Ended(outcome, Instant.EPOCH))

  test("missing, pending and failed hints expose status without presenting feedback") {
    val examples = Seq(
      ScaffoldingReport(FeedbackState.NotRequested) -> ScaffoldingReport.Status.NotRequested,
      ScaffoldingReport(FeedbackState.Requested(Instant.EPOCH)) -> ScaffoldingReport.Status.Pending,
      ended(FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Unreachable, "connection failed"), None)) -> ScaffoldingReport.Status.Error,
      ended(FeedbackOutcome.Stopped(None)) -> ScaffoldingReport.Status.Error)
    examples.foreach { (current, expected) =>
      assertEquals(current.status, expected)
      assertEquals(current.feedback, None)
      assert(!current.isAiHint)
      assert(!current.isFallbackHint)
    }
  }

  test("ready feedback preserves its language map and only LLM feedback is marked AI, all other as a fallback") {
    val feedback = LanguageMap.universalMap[HumanLanguage]("Try a loop")
    Seq(FeedbackEntity.LlmEntity, FeedbackEntity.TestEntity, FeedbackEntity.SystemEntity).foreach { author =>
      val current = ended(FeedbackOutcome.Completed(Hint(feedback, author, None)))
      assertEquals(current.status, ScaffoldingReport.Status.Ready)
      assertEquals(current.feedback.map(_.getInLanguage(English)), Some("Try a loop"))
      assertEquals(current.isAiHint, author == FeedbackEntity.LlmEntity)
      assertEquals(current.isFallbackHint, author != FeedbackEntity.LlmEntity)
    }
  }
}
