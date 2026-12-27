package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.vm.state.ProgramFixtures.pythonProgram

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.core.datastructures.language.MapTexts.*
import it.evadid.workbook.interactions.programming.feedbackdemo.ai.LlmClient
import it.evadid.workbook.interactions.programming.feedbackdemo.config.BlockFeedbackConfig
import it.evadid.workbook.interactions.programming.feedbackdemo.model.BlockFeedbackRequest
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.code.others.BeStartProgram
import munit.FunSuite

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global

final class PythonSourceFeedbackSpec extends FunSuite:
  private val noLlm = new LlmClient:
    def complete(prompt: String, systemPrompt: Option[String]): Future[String] =
      Future.failed(new AssertionError("Unexpected LLM request"))

  private val config = BlockFeedbackConfig(
    enablePythonStaticChecks = false,
    enableUnitTests = false,
    enableAiSummary = false
  )

  private val examples = Seq(
    "maximum" -> "def max_in_list(xs):\n    m = xs[0]\n    for x in xs:\n        if x < m:\n            m = x\n    return m\n",
    "slice" -> "def reverse(xs):\n    return xs[::-1]\n",
    "method call" -> "def upper(s):\n    return s.upper()\n"
  )

  examples.foreach { case (name, source) =>
    test(s"text Python does not run VM checks on its partial import: $name") {
      val request = BlockFeedbackRequest(
        exerciseText = LanguageMap.universalMap("Return the requested value."),
        studentCodePython = pythonProgram(source).fullProgram,
        pythonSourceOverride = Some(source),
        submissionNr = 1,
        config = config
      )
      BlockFeedbackService.generateFeedback(request, noLlm, ExecutionClient(Nil), _.getInLanguage(AppLanguage.English)).map { feedback =>
        assertEquals(feedback.debug.get.ruleHintsCount, 0)
        assert(!feedback.displayHints.mkString("\n").contains("quick checks"))
        assertEquals(feedback.rawPython, source)
      }
    }
  }

  test("native block submissions still run their configured VM checks") {
    val request = BlockFeedbackRequest(
      exerciseText = LanguageMap.universalMap("Write a program."),
      studentCodePython = BeStartProgram(),
      submissionNr = 1,
      config = config
    )
    BlockFeedbackService.generateFeedback(request, noLlm, ExecutionClient(Nil), _.getInLanguage(AppLanguage.English)).map { feedback =>
      assert(feedback.debug.get.ruleHintsCount > 0)
    }
  }

  test("the word limit preserves a complete explanation and first numbered step") {
    val first = "The comparison is reversed.\n\n1. Update the maximum when the next value is larger."
    val text = first + "\n2. Keep the saved value otherwise."
    assertEquals(BlockFeedbackService.limitFeedbackWords(text, 5), first)
  }

  test("short feedback retains numbering and blank lines unchanged") {
    val text = "Check the comparison.\n\n1. Update only for larger values.\n2. Keep the saved value otherwise."
    assertEquals(BlockFeedbackService.limitFeedbackWords(text, 40), text)
  }

  test("the word limit removes only complete subsequent steps") {
    val text = "Check the comparison.\n1. Save larger values.\n2. Keep smaller values unchanged."
    assertEquals(BlockFeedbackService.limitFeedbackWords(text, 10), "Check the comparison.\n1. Save larger values.")
  }
