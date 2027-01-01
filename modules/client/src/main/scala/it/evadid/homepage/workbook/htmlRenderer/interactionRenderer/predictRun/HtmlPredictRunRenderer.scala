package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.predictRun

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement}
import it.evadid.homepage.webElements.editor.TextDraftEditor
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentPreview, WorkbookContentView}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{PredictRunInteractionFormat, State}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.predictRun.{PredictRunAnswer, PredictRunInteraction, Prediction, PredictionKind}

/** Three cards ([[PredictRunInteraction]]): the program, the prediction and the result, which the button that runs the
  * program covers until then. Once it ran, the prediction is only read.
  */
object HtmlPredictRunRenderer extends AnswerView.Factory[PredictRunInteractionFormat.type, PredictRunInteraction] {

  override def answerView(fullInfo: FullInfo, element: PredictRunInteraction,
      answer: AnswerBinding[State[PredictRunInteractionFormat.type]]): AnswerView = {
    val wasRun = answer.answer.signal.map(_.wasRun).distinct
    AnswerView.Inline(cards(fullInfo, element,
      div(child <-- wasRun.map(if _ then shownPrediction(fullInfo, answer.answer.now()) else predictionEditor(fullInfo, element, answer))),
      div(child <-- wasRun.map(if _ then resultView(fullInfo, element) else runCover(fullInfo, answer.answer)))), AtomarLineRendering.CardLineClass)
  }

  override def overview(fullInfo: FullInfo, element: PredictRunInteraction,
      history: InteractionHistory[PredictRunInteractionFormat.type]): Option[Element] = {
    val answer = history.latestAnswer.fold(element.defaultValue)(_.value)
    Some(cards(fullInfo, element, shownPrediction(fullInfo, answer), if answer.wasRun then resultView(fullInfo, element)
    else div(cls := "predict-run__cover", p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.PredictRun("NotRun"))))))
  }

  private def cards(fullInfo: FullInfo, element: PredictRunInteraction, prediction: Element, result: Element): Element = {
    val programLabel = InteractionEditorLabel.PredictRun("Program")
    AtomarLineRendering.cardLineContent(element, Seq(
      ElementCard(fullInfo, WorkbookContent(programLabel), WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(programLabel),
        () => DerivedContentView.program(fullInfo, Val(element.program)))),
      ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.PredictRun("Prediction")), div(cls := "predict-run__prediction", prediction)),
      ElementCard(fullInfo, element.result.label, div(cls := "predict-run__result", result))))
  }

  /** What the learner makes the prediction with, one for each [[PredictionKind]]. */
  private def predictionEditor(fullInfo: FullInfo, element: PredictRunInteraction,
      answer: AnswerBinding[PredictRunAnswer]): Element = element.prediction match {
    case PredictionKind.Text =>
      val editor = TextDraftEditor(fullInfo, answer.textDraft(
        _.prediction match { case Prediction.Text(text) => text },
        (current, typed) => current.predict(Prediction.Text(typed))))
      editor.field.amend(aria.label <-- fullInfo.signals.textSignal(InteractionEditorLabel.PredictRun("Prediction")))
      editor.element
  }

  private def shownPrediction(fullInfo: FullInfo, answer: PredictRunAnswer): Element =
    div(cls := "predict-run__predicted", WorkbookContentView(fullInfo, answer.prediction.content))

  private def resultView(fullInfo: FullInfo, element: PredictRunInteraction): Element =
    ElementCard.derived(DerivedContentView.Sources(fullInfo), element.result).contentElement

  /** What covers the result: the button running the program, once there is a prediction, and what it waits for or does. */
  private def runCover(fullInfo: FullInfo, answer: Var[PredictRunAnswer]): Element = {
    val predicted = answer.signal.map(_.prediction.isGiven).distinct
    div(cls := "predict-run__cover",
      HtmlButtonElement.withTextLabel(fullInfo, InteractionEditorLabel.ProgramExecution("Run"), _ => answer.update(_.run),
        predicted.map(ready => ButtonState(enabled = ready))).getDomElement(),
      p(text <-- predicted.flatMapSwitch(ready => fullInfo.signals.textSignal(
        if ready then InteractionEditorLabel.PredictRun("FinalHint") else InteractionEditorLabel.PredictRun("PredictFirst")))))
  }
}
