package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.workbook.abstractions.grading.{Assessment, GradingImportance, GradingResult, Verdict, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.core.util.error.FailureCause
import munit.FunSuite

import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}
import scala.concurrent.Future

class ResultMergeSpec extends FunSuite {
  private object Grader extends WorkbookInteractionGrader[String, String] {
    override val persistedType = "MergeTestGrader"
    override val key = "merge-grader"
    override val importance = GradingImportance.REQUIRED_TEST
    override val runningBehavior = FeedbackRunningBehavior.RUN_ALWAYS
    override val gradingEntity = FeedbackEntity.TestEntity

    override protected def handleGrading(state: String, context: ExecutionContextInformation) =
      Future.successful(Assessment[String](Verdict.Correct))
  }

  private val t0 = LocalDateTime.of(2026, 1, 1, 10, 0).toInstant(ZoneOffset.UTC)

  private def grade(verdict: Verdict, time: Instant = t0, feedback: Option[WorkbookContent] = None) =
    GradingResult.completed(Grader, "a", Assessment[String](verdict, feedback, None), time)

  private def failed(time: Instant) = GradingResult.failed(Grader, "a", FeedbackFailure(FailureCause.Unreachable, "offline"), time)

  private def text(pairs: (AppLanguage.HumanLanguage, String)*) = Some(WorkbookContent(LanguageMap.mapBasedLanguageMap[AppLanguage.HumanLanguage](pairs.toMap)))

  test("grading merges prefer ended results, then assessments, then newer ones; of two at one time, the first") {
    assertEquals(GradingResult.notRequested(Grader, "a").merge(grade(Verdict.Correct)).verdict, Some(Verdict.Correct))
    val pending = GradingResult(Grader, "a", FeedbackState.Requested(t0.plus(Duration.ofDays(1))))
    assertEquals(grade(Verdict.Incorrect).merge(pending).verdict, Some(Verdict.Incorrect))
    assertEquals(grade(Verdict.Incorrect).merge(grade(Verdict.Correct, t0.plusSeconds(1))).verdict, Some(Verdict.Correct))
    assertEquals(grade(Verdict.Correct).merge(failed(t0.plusSeconds(1))).verdict, Some(Verdict.Correct))
    assertEquals(failed(t0).merge(failed(t0.plusSeconds(1))).time, Some(t0.plusSeconds(1)))
    assertEquals(grade(Verdict.Correct).merge(grade(Verdict.Incorrect)).verdict, Some(Verdict.Correct))
    intercept[IllegalArgumentException](grade(Verdict.Correct).merge(grade(Verdict.Correct).copy(gradedState = "b")))
  }

  test("grading merges keep translations the preferred result lacks") {
    val merged = grade(Verdict.Correct, feedback = text(German -> "gut", English -> "good"))
      .merge(grade(Verdict.Correct, t0.plusSeconds(1), text(English -> "fine")))
    assertEquals((merged.feedbackInformation.collect { case WorkbookContent.LanguageMapBasedContent(map) => map }.get.contentIn(English).map(_.asString), merged.feedbackInformation.collect { case WorkbookContent.LanguageMapBasedContent(map) => map }.get.contentIn(German).map(_.asString)), (Some("fine"), Some("gut")))
    val complete = grade(Verdict.Correct, feedback = text(English -> "old"))
      .merge(grade(Verdict.Correct, t0.plusSeconds(1), text(English -> "new", German -> "neu")))
    assertEquals(complete.feedbackInformation, text(English -> "new", German -> "neu"))
    assertEquals(grade(Verdict.Correct, feedback = text(English -> "kept")).merge(grade(Verdict.Correct, t0.plusSeconds(1))).feedbackInformation,
      text(English -> "kept"))
  }

  test("feedback-free results merge safely and newer content IDs remain content IDs") {
    val empty = grade(Verdict.Correct)
    assertEquals(empty.merge(empty).feedbackInformation, None)
    val content = WorkbookContent(LanguageMapContentId("test/feedback"))
    val latest = grade(Verdict.Correct, t0.plusSeconds(1), Some(content))
    assertEquals(empty.merge(latest).feedbackInformation, Some(content))
    assertEquals(latest.merge(empty).feedbackInformation, Some(content))
  }

  test("of a hint's records, a completed one beats failed ones and the newer one others, taking the languages it lacks") {
    val source = FeedbackSource.Hint[String](FeedbackEntity.LlmEntity)
    val reference = StateReference("a")

    def hint(texts: Map[HumanLanguage, String], time: Instant) =
      FeedbackRecord(source, reference, FeedbackOutcome.Completed(Hint[String](LanguageMap.mapBasedLanguageMap(texts), FeedbackEntity.LlmEntity, None)), time)

    val failed = FeedbackRecord(source, reference, FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Unreachable, "offline"), None),
      t0.plus(Duration.ofDays(1)))
    val first = hint(Map(English -> "first", German -> "erster"), t0)
    assertEquals(FeedbackRecord.preferred(Seq(first, failed)), Some(first))
    assertEquals(FeedbackRecord.preferred(Seq(failed, failed.copy(time = t0))), Some(failed))
    val second = hint(Map(English -> "second"), t0.plusSeconds(1))
    assertEquals(FeedbackRecord.preferred(Seq(first, second, failed)).flatMap(_.outcome.arrived).map(_.text),
      Some(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "second", German -> "erster"))))
  }

  test("content identities are canonical for maps, sets and numbers and reject unknown values") {
    assertEquals(ContentIdentity.json(Map("b" -> 1, "a" -> 2)), ContentIdentity.json(Map("a" -> 2, "b" -> 1)))
    assertEquals(ContentIdentity.json(Set(3, 1)), ContentIdentity.json(Set(1, 3)))
    assertNotEquals(ContentIdentity.json(Seq(1, 3)), ContentIdentity.json(Seq(3, 1)))
    assertEquals(ContentIdentity.json(null), ujson.Null)
    assertEquals(ContentIdentity.json('x'), ujson.Obj("char" -> "x"))
    assertEquals(ContentIdentity.json(BigDecimal("1.50")), ujson.Obj("decimal" -> "1.5"))
    assertEquals(ContentIdentity.json(BigInt(7)), ujson.Obj("integer" -> "7"))
    assertEquals(ContentIdentity.json(7L), ujson.Obj("long" -> "7"))
    assertEquals(ContentIdentity.json(Double.NaN), ujson.Obj("number" -> "NaN"))
    assertEquals(ContentIdentity.json(-0.0), ujson.Num(0))
    assertEquals(ContentIdentity.json(true), ujson.Bool(true))
    assertEquals(ContentIdentity.key(ujson.Obj("b" -> 1, "a" -> 2)), ContentIdentity.key(ujson.Obj("a" -> 2, "b" -> 1)))
    assertEquals(ContentIdentity.json(ujson.Arr(ujson.Obj("z" -> 1, "y" -> 2))), ujson.Arr(ujson.Obj("y" -> 2, "z" -> 1)))
    intercept[IllegalArgumentException](ContentIdentity.json(new Object))
  }
}
