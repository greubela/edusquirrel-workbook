package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.workbook.abstractions.grading.{Assessment, Verdict}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.core.util.error.FailureCause
import munit.FunSuite

import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}

class ResultMergeSpec extends FunSuite {
  private val t0 = LocalDateTime.of(2026, 1, 1, 10, 0).toInstant(ZoneOffset.UTC)

  private val source = FeedbackSource.Grading[String](GraderReference("merge-grader"))

  private def grade(verdict: Verdict, time: Instant = t0, feedback: Option[WorkbookContent] = None) =
    FeedbackRecord(source, StateReference("a"), FeedbackOutcome.Completed(Assessment[String](verdict, feedback, None)), time)

  private def failed(time: Instant) = FeedbackRecord(source, StateReference("a"),
    FeedbackOutcome.Failed[Assessment[String]](FeedbackFailure(FailureCause.Unreachable, "offline"), None), time)

  private def merged(records: FeedbackRecord[Assessment[String]]*) = FeedbackRecord.preferred(records).get

  private def text(pairs: (AppLanguage.HumanLanguage, String)*) = Some(WorkbookContent(LanguageMap.mapBasedLanguageMap[AppLanguage.HumanLanguage](pairs.toMap)))

  private def feedbackOf(record: FeedbackRecord[Assessment[String]]) = record.outcome.arrived.flatMap(_.feedback)

  test("of a grader's records, a completed one beats failed ones and the newer one others; of two at one time, the first") {
    assertEquals(merged(grade(Verdict.Incorrect), grade(Verdict.Correct, t0.plusSeconds(1))).outcome.arrived.map(_.verdict), Some(Verdict.Correct))
    assertEquals(merged(grade(Verdict.Correct), failed(t0.plusSeconds(1))).outcome.arrived.map(_.verdict), Some(Verdict.Correct))
    assertEquals(merged(failed(t0), failed(t0.plusSeconds(1))).time, t0.plusSeconds(1))
    assertEquals(merged(grade(Verdict.Correct), grade(Verdict.Incorrect)).outcome.arrived.map(_.verdict), Some(Verdict.Correct))
  }

  test("an assessment keeps the translations of its feedback that the preferred one lacks") {
    val keeping = merged(grade(Verdict.Correct, feedback = text(German -> "gut", English -> "good")),
      grade(Verdict.Correct, t0.plusSeconds(1), text(English -> "fine")))
    val languages = feedbackOf(keeping).collect { case WorkbookContent.LanguageMapBasedContent(map) => map }.get
    assertEquals((languages.contentIn(English).map(_.asString), languages.contentIn(German).map(_.asString)), (Some("fine"), Some("gut")))
    assertEquals(feedbackOf(merged(grade(Verdict.Correct, feedback = text(English -> "old")),
      grade(Verdict.Correct, t0.plusSeconds(1), text(English -> "new", German -> "neu")))), text(English -> "new", German -> "neu"))
    assertEquals(feedbackOf(merged(grade(Verdict.Correct, feedback = text(English -> "kept")), grade(Verdict.Correct, t0.plusSeconds(1)))),
      text(English -> "kept"))
    // Content IDs stay content IDs.
    val content = WorkbookContent(LanguageMapContentId("test/feedback"))
    val latest = grade(Verdict.Correct, t0.plusSeconds(1), Some(content))
    assertEquals(feedbackOf(merged(grade(Verdict.Correct), latest)), Some(content))
    assertEquals(feedbackOf(merged(grade(Verdict.Correct), grade(Verdict.Correct))), None)
  }

  test("of a hint's records, a completed one beats failed ones and the newer one others, taking the languages it lacks") {
    val source = FeedbackSource.Hint[String](ScaffolderReference("tutor"))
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
