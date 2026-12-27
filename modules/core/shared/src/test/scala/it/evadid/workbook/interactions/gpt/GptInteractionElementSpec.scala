package it.evadid.workbook.interactions.gpt

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.core.datastructures.language.{HumanAndProgrammingLanguage, LanguageSelection}
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python}

import java.time.Instant


import it.evadid.workbook.model.InteractionInfo

import it.evadid.workbook.model.InteractionScope

import it.evadid.workbook.sync.{SyncConnection, UsageContext}

import it.evadid.workbook.control.InteractionController

import it.evadid.workbook.interactions.gpt.chat.{MessengerModel, SenderRole}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.support.TestLanguageMaps
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class GptInteractionElementSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val task = LanguageMapContentId("test/gptTask")
  private val hint = LanguageMapContentId("test/gptHint")
  private val context = TestExecutionContext()

  /** Every entry's text names its id; the texts of no entry where `loaded` is false. */
  private def texts(loaded: Boolean = true) =
    TestLanguageMaps.texts(State[HumanLanguage](English))(id => Option.when(loaded)(LanguageMap.universalMap(s"text of ${id.fullId}"))).now().get

  private val usage = UsageContext("test", "gpt", "student")

  /** Answers of the chat element and its input, as in a workbook that contains both. */
  private def answersOf(element: GptInteractionElement): InteractionController = {
    val answers = InteractionController(State(InteractionInfo.empty(usage)))
    answers.bind(InteractionScope(usage, element.allInteractionsInThisInstance :+ element.underlyingTextInteraction, SyncConnection.offline))
    answers
  }

  private def messages(answers: InteractionController, element: GptInteractionElement) =
    answers.currentValue(element.scaffoldingInteractionOp.get).messengerModel.orderedMessages

  test("the scaffolding chat is initialised once with the task, hints and current answer") {
    val input = TextInteraction(ElementId("gpt-answer"))
    val element = GptInteractionElement(ElementId("gpt"), input, task, Seq(hint), Nil)
    val answers = answersOf(element)
    answers.setStateFromUserInteraction(input, "my answer", UpdateImportance.MAJOR, Instant.now().plusSeconds(1))
    assertEquals(element.childrenOfThisElement.map(_.elementId), Seq(ElementId("gpt_scaffoldingMessenger")))
    assert(element.initScaffoldingIfEmpty(answers, MessengerModel.pFallbackStudent, texts()), "the student's answer is part of the chat")
    val shown = messages(answers, element).map(_.text)
    assert(shown.contains(s"text of ${task.fullId}"), shown)
    assert(shown.contains(s"@assistant: text of ${hint.fullId}"), shown)
    assert(shown.contains("my answer"), shown)
    assertEquals(element.initScaffoldingIfEmpty(answers, MessengerModel.pFallbackStudent, texts()),
      messages(answers, element).last.author.role == SenderRole.USER,
      "an existing chat is reported by its last author instead of being initialised again")
    assertEquals(messages(answers, element).map(_.text), shown)
  }

  test("texts that are not loaded are marked as unresolved") {
    val element = GptInteractionElement(ElementId("gpt-unresolved"), TextInteraction(ElementId("gpt-empty")), task, Seq(hint), Nil)
    val answers = answersOf(element)
    assert(!element.initScaffoldingIfEmpty(answers, MessengerModel.pFallbackStudent, texts(loaded = false)))
    assert(messages(answers, element).exists(_.text.contains(s"[unresolved: ${task.fullId}]")))
    assertEquals(GptInteractionElement(ElementId("no-hints"), TextInteraction(ElementId("x")), task, Nil, Nil).scaffoldingInteractionOp, None)
  }
}
