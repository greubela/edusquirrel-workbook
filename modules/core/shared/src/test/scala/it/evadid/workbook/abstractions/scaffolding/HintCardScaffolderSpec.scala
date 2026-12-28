package it.evadid.workbook.abstractions.scaffolding

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.state.State
import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.abstractions.{ElementId, FeedbackEntity}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.reports.{InteractionReport, ScaffoldingReport}
import it.evadid.workbook.support.{OfflineController, TestExecutionContext, TestLanguageMaps}
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class HintCardScaffolderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val cards = Seq(LanguageMapContentId("cards/first"), LanguageMapContentId("cards/second"))

  private val texts = TestLanguageMaps.texts(State[HumanLanguage](German))(id => Option.when(cards.contains(id))(
    LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> s"${id.entryKey} de", English -> s"${id.entryKey} en"))))

  private def setUp() = {
    val interaction = TextInteraction(ElementId("hint-cards"), hintCards = cards)
    val controller = OfflineController.of(TestExecutionContext(languageTexts = Some(texts)), interaction)
    controller.setStateFromUserInteraction(interaction, "a", UpdateImportance.MAJOR)
    (interaction, controller)
  }

  private def text(record: FeedbackRecord[? <: Hint[?]], language: HumanLanguage): Option[String] =
    record.outcome.arrived.flatMap(_.text.contentIn(language)).map(_.asString)

  test("each request gives the task's next card in every language, also after the answer changed, until all are shown") {
    val (interaction, controller) = setUp()
    val control = controller.feedback(interaction)
    val reference = interaction.scaffoldingElements.head.reference
    def report = InteractionReport.of(interaction, controller.currentHistory(interaction)).scaffolding(reference)
    for {
      first <- control.getOrCalculateScaffolding(reference)
      afterFirst = report
      _ = controller.setStateFromUserInteraction(interaction, "b", UpdateImportance.MAJOR)
      second <- control.getOrCalculateScaffolding(reference)
      beyond <- control.getOrCalculateScaffolding(reference)
    } yield {
      assertEquals((text(first, German), text(first, English)), (Some("first de"), Some("first en")))
      assertEquals(first.outcome.arrived.map(_.author), Some(FeedbackEntity.AuthoredEntity))
      assertEquals((afterFirst.hints.size, afterFirst.kind, afterFirst.more), (1, ScaffoldingReport.Kind.Steps(2), true))
      assert(!afterFirst.isFallbackHint, "an authored card is no fallback")
      assertEquals(text(second, German), Some("second de"))
      assertEquals(report.hints.map(_.text.getInLanguage(German)), Seq("first de", "second de"))
      assert(!report.more)
      beyond.outcome match {
        case FeedbackOutcome.Failed(failure, _) => assertEquals(failure.cause, FailureCause.Unavailable)
        case other => fail(s"a request beyond the last card fails: $other")
      }
    }
  }

  test("only a text with cards has a card scaffolder, giving one step per card") {
    assertEquals(TextInteraction(ElementId("plain")).scaffoldingElements, Nil)
    assertEquals(TextInteraction(ElementId("carded"), hintCards = cards).scaffoldingElements.map(_.hintSteps), Seq(Some(2)))
  }
}
