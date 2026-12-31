package it.evadid.homepage.workbook

import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.support.OfflineController
import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.choice.WorkbookContentChoiceInteractionRenderer
import it.evadid.workbook.reports.GradingSummary
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import WorkbookContentChoiceInteraction.*
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import org.scalajs.dom
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class ContentChoiceRendererSpec extends EditorDomSuite {
  private val previous = Var(Option.empty[AllWorkbookInfo])
  private val language = Var[HumanLanguage](English)

  override def beforeEach(context: BeforeEach): Unit = {
    previous.set(fullInfo.homepageInfoNow().workbookInfo)
    language.set(fullInfo.signals.languageSelection.now().human)
    fullInfo.displayControl.changeHumanLanguage(English)
  }

  override def afterEach(context: AfterEach): Unit = {
    fullInfo.workbookNavigationControl.changeWorkbook(previous.now())
    fullInfo.displayControl.changeHumanLanguage(language.now())
  }

  private def load(exercise: WorkbookContentChoiceInteraction): Unit = {
    val section = WorkbookSection(ElementId("choices"), WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("test/section")), Seq(exercise))
    val workbook = Workbook(WorkbookId("choices"), Workbook.WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/title"), LanguageConfig(Seq(English, German))), Seq(section))
    fullInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
  }

  test("content options localize without changing selections and use the shared grading panel") {
    val options = Seq("First" -> "Erste", "Second" -> "Zweite").map { (en, de) =>
      ChoiceOption(WorkbookContent(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> en, German -> de))))
    }
    val exercise = WorkbookContentChoiceInteraction(ElementId("renderer-choice"), LanguageMapContentId("test/prompt"), options,
      multiple = true, expected = Some(Seq(0, 1)))
    load(exercise)
    val element = WorkbookContentChoiceInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
    val close = mount(element)
    Future.unit.flatMap { _ =>
      val inputs = element.ref.querySelectorAll("input[type=checkbox]")
      assertEquals(inputs.length, 2)
      inputs(0).asInstanceOf[dom.html.Input].click()
      inputs(1).asInstanceOf[dom.html.Input].click()
      val answer = fullInfo.interactions.currentValue(exercise)
      assertEquals(answer.selected.toSet, options.map(_.content).toSet)
      fullInfo.displayControl.changeHumanLanguage(German)
      assert(element.ref.textContent.contains("Erste"), element.ref.textContent)
      assertEquals(fullInfo.interactions.currentValue(exercise), answer)
      assertEquals(element.ref.querySelectorAll(".choice-feedback").length, 0)
      element.ref.querySelector(".interaction-rail__entry[data-row='test']").asInstanceOf[dom.html.Button].click()
      OfflineController.checked(fullInfo.interactions.feedback(exercise)).map { graded =>
        assert(graded.testsWithResults.nonEmpty && graded.testsWithResults.forall(_.isCorrect))
        assertEquals(element.ref.querySelectorAll(".interaction-drawer .feedback-entry").length, 1)
      }
    }.andThen { case _ => close() }
  }

  test("options are shown by the shared content pipeline: plain text, Markdown with code blocks and images") {
    val program = "```java\nint one() {\n    return 1;\n}\n```"
    val options = Seq(LanguageMapContent.plain("`plain`"), LanguageMapContent.Text(program, LanguageMapContent.TextFormat.Markdown),
      LanguageMapContent.Image("data:image/png;base64,iVBORw0KGgo=", None, CopyrightInfo.unknownCopyrightInfo)).map(content =>
      ChoiceOption(WorkbookContent(LanguageMap.universal[HumanLanguage](content))))
    val exercise = WorkbookContentChoiceInteraction(ElementId("content-choice"), LanguageMapContentId("test/prompt"), options)
    load(exercise)
    val element = WorkbookContentChoiceInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
    val close = mount(element)
    Future.unit.map { _ =>
      val labels = element.ref.querySelectorAll(".choice-interaction label")
      assertEquals(labels.length, 3)
      assertEquals(labels(0).querySelector(".language-map-content").textContent, "`plain`", "plain text is not Markdown")
      assertEquals(labels(1).querySelector("pre code").textContent, "int one() {\n    return 1;\n}\n")
      assert(labels(2).querySelector(".language-map-content .workbook-image") != null, labels(2).innerHTML)
    }.andThen { case _ => close() }
  }

  test("only a check grades; a failed check marks the wrong option until the next change and the required tests' result names the check that solved it") {
    val options = (0 to 1).map(index => ChoiceOption(WorkbookContent(LanguageMap.universalMap[HumanLanguage](s"Option $index"))))
    val exercise = WorkbookContentChoiceInteraction(ElementId("checked-choice"), LanguageMapContentId("test/prompt"), options, expected = Some(Seq(0)))
    load(exercise)
    val element = WorkbookContentChoiceInteractionRenderer.renderAppElement(fullInfo, exercise).getDomElement()
    val close = mount(element)
    val control = fullInfo.interactions.feedback(exercise)
    val context = fullInfo.workbookContextInformation

    // Selecting starts an automatic grading that skips the manual grader; the check runs it afterwards.
    def check() = OfflineController.checked(control)

    def option(index: Int) = element.ref.querySelectorAll(".choice-interaction label")(index)

    def marked(index: Int) = option(index).classList.contains("answer-part--wrong")

    // The required tests' result names, once solved, the check that solved it (label InteractionRow-SolvedAtAttempt).
    def result = element.ref.querySelector(".interaction-drawer .feedback-bar-result").getAttribute("title")
    element.ref.querySelector(".interaction-rail__entry[data-row='test']").asInstanceOf[dom.html.Button].click()

    def select(index: Int) = option(index).querySelector("input").asInstanceOf[dom.html.Input].click()

    Future.unit.flatMap { _ =>
      select(1)
      control.getOrCalculateGrading()
    }.flatMap { unchecked =>
      assertEquals(unchecked.totalEvaluation(), GradingSummary.Status.NotRequested)
      assert(!marked(1))
      check()
    }.flatMap { failed =>
      assertEquals(failed.totalEvaluation(), GradingSummary.Status.Assessed(GradingSummary.Level.Incorrect))
      assert(marked(1))
      val unsolved = result
      select(0)
      assert(!marked(1), "the mark ends with the next interaction")
      check().map(unsolved -> _)
    }.map { (unsolved, solved) =>
      assertEquals(solved.totalEvaluation(), GradingSummary.Status.Assessed(GradingSummary.Level.Correct))
      assert(!marked(0) && !marked(1))
      assert(!unsolved.toLowerCase.contains("solvedatattempt"), unsolved)
      assert(result.toLowerCase.contains("solvedatattempt"), result)
    }.andThen { case _ => close() }
  }
}
