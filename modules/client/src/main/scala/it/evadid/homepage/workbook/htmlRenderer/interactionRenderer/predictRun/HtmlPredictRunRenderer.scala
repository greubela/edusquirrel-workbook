package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.predictRun

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionRows
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentPreview}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView, DomElementCollection, HtmlRenderFactory}
import it.evadid.workbook.abstractions.InteractionFormat.{PredictRunInteractionFormat, State}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.history.InteractionHistory
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.workbook.interactions.predictRun.{PredictRunInteraction, PredictRunProgress}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.workbook.reports.GradedPart

/** Three cards ([[PredictRunInteraction]]): the program, the prediction in the view its interaction has anywhere else
  * ([[AnswerView]]), and the result, which the button that runs the program covers until then. Once it ran, the
  * prediction is shown, but nothing in it can be used. The prediction's hints stand in the line's rail.
  */
class HtmlPredictRunRenderer(analyzer: => ProgramAnalyzer) extends AnswerView.Factory[PredictRunInteractionFormat.type, PredictRunInteraction] {

  override protected def createRendering(fullInfo: FullInfo, element: PredictRunInteraction): AtomarLineRendering =
    AtomarLineRendering.partCardLine(fullInfo, GradedPart.whole(element),
      cards(fullInfo, element, AnswerBinding.page(fullInfo, element, importance)), embedded = Some(element.prediction))

  override def answerView(fullInfo: FullInfo, element: PredictRunInteraction,
      answer: AnswerBinding[State[PredictRunInteractionFormat.type]]): AnswerView =
    AnswerView.Inline(AtomarLineRendering.cardLineContent(element, cards(fullInfo, element, answer)), AtomarLineRendering.CardLineClass)

  /** Another person's run: the program and its result. Their prediction is an answer of its own, shown beside it. */
  override def overview(fullInfo: FullInfo, element: PredictRunInteraction,
      history: InteractionHistory[PredictRunInteractionFormat.type]): Option[Element] =
    Some(AtomarLineRendering.cardLineContent(element, Seq(programCard(fullInfo, element), resultCard(fullInfo, element,
      if history.latestAnswer.exists(_.value == PredictRunProgress.ResultGenerated) then resultView(fullInfo, element)
      else div(cls := "predict-run__cover", p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.PredictRun("NotRun"))))))))

  private def cards(fullInfo: FullInfo, element: PredictRunInteraction, answer: AnswerBinding[PredictRunProgress]): Seq[ElementCard] = {
    // Widened: a view is built for an interaction of some format, which the union of kinds does not show.
    val prediction: WorkbookInteractionElement[? <: InteractionFormat] = element.prediction
    val progress = answer.answer
    val predicted = fullInfo.reporters.reportersFor(prediction).grading.report.map(_.interacted).distinct
    val wasRun = progress.signal.map(_ == PredictRunProgress.ResultGenerated).distinct

    def change(next: PredictRunProgress => PredictRunProgress): Unit = {
      val changed = next(progress.now())
      if changed != progress.now() then progress.set(changed)
    }

    // The prediction's own answer decides: nothing runs while it is at its start.
    def run(): Unit =
      if progress.now() == PredictRunProgress.Predicted then
        analyzer.analyse(element.program).foreach(_ => change(_.withResult))

    Seq(programCard(fullInfo, element),
      ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.PredictRun("Prediction")), div(cls := "predict-run__prediction",
        predicted --> (ready => change(_.withPrediction(ready))),
        htmlAttr("inert", BooleanAsAttrPresenceCodec) <-- wasRun,
        predictionView(fullInfo, prediction).map(view => children <-- view.allElementsSignal))),
      resultCard(fullInfo, element, div(child <-- wasRun.map(
        if _ then resultView(fullInfo, element) else runCover(fullInfo, predicted, () => run())))))
  }

  private def programCard(fullInfo: FullInfo, element: PredictRunInteraction): ElementCard = {
    val label = InteractionEditorLabel.PredictRun("Program")
    ElementCard(fullInfo, WorkbookContent(label), WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(label),
      () => DerivedContentView.program(fullInfo, Val(element.program))))
  }

  private def resultCard(fullInfo: FullInfo, element: PredictRunInteraction, result: Element): ElementCard =
    ElementCard(fullInfo, element.result.label, div(cls := "predict-run__result", result))

  private def resultView(fullInfo: FullInfo, element: PredictRunInteraction): Element =
    ElementCard.derived(DerivedContentView.Sources(fullInfo, analyzer = analyzer), element.result).contentElement

  /** The view of the prediction's own answer, whatever its kind. */
  private def predictionView[F <: InteractionFormat](fullInfo: FullInfo, prediction: WorkbookInteractionElement[F]): Option[DomElementCollection] =
    HtmlRenderFactory.answerViewFactoryOf(prediction).map(factory => AnswerView.content(fullInfo, prediction,
      factory.answerView(fullInfo, prediction, AnswerBinding.page(fullInfo, prediction, importance)), None))

  /** What covers the result: the button running the program, once there is a prediction, and what it waits for or does. */
  private def runCover(fullInfo: FullInfo, predicted: Signal[Boolean], run: () => Unit): Element =
    div(cls := "predict-run__cover",
      HtmlButtonElement.withTextLabel(fullInfo, InteractionEditorLabel.ProgramExecution("Run"), _ => run(),
        predicted.map(ready => ButtonState(enabled = ready))).getDomElement(),
      p(text <-- predicted.flatMapSwitch(ready => fullInfo.signals.textSignal(
        if ready then InteractionEditorLabel.PredictRun("FinalHint") else InteractionEditorLabel.PredictRun("PredictFirst")))))
}

/** The one renderer of the page, which runs programs with the page's shared analyses. */
object HtmlPredictRunRenderer extends HtmlPredictRunRenderer(ProgramAnalyzer.shared)
