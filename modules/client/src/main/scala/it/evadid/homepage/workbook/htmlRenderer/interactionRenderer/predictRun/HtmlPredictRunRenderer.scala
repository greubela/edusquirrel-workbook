package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.predictRun

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentPreview, WorkbookContentView}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{PredictRunInteractionFormat, State}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction

/** The program beside its result ([[PredictRunInteraction]]), which the button that runs it covers until then. The
  * prediction is read from the page's answers, so it stands below the result on the page only: another person's
  * prediction is shown with their answers ([[overview]]).
  */
object HtmlPredictRunRenderer extends AnswerView.Factory[PredictRunInteractionFormat.type, PredictRunInteraction] {

  override def answerView(fullInfo: FullInfo, element: PredictRunInteraction,
      answer: AnswerBinding[State[PredictRunInteractionFormat.type]]): AnswerView = {
    val predicted = prediction(fullInfo, element)
    val result = div(child <-- answer.answer.signal.distinct.map {
      case true => div(resultView(fullInfo, element), predicted.map(shownPrediction(fullInfo, _)))
      case false => cover(fullInfo, predicted, () => answer.answer.set(true))
    })
    AnswerView.Inline(cards(fullInfo, element, result), AtomarLineRendering.CardLineClass)
  }

  override def overview(fullInfo: FullInfo, element: PredictRunInteraction,
      history: InteractionHistory[PredictRunInteractionFormat.type]): Option[Element] =
    Some(cards(fullInfo, element, if history.latestAnswer.exists(_.value) then resultView(fullInfo, element)
    else div(cls := "predict-run__cover", p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.PredictRun("NotRun"))))))

  private def cards(fullInfo: FullInfo, element: PredictRunInteraction, result: Element): Element = {
    val programLabel = InteractionEditorLabel.PredictRun("Program")
    AtomarLineRendering.cardLineContent(element, Seq(
      ElementCard(fullInfo, WorkbookContent(programLabel), WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(programLabel),
        () => DerivedContentView.program(fullInfo, Val(element.program)))),
      ElementCard(fullInfo, element.result.label, div(cls := "predict-run__result", result))))
  }

  private def resultView(fullInfo: FullInfo, element: PredictRunInteraction): Element =
    ElementCard.derived(DerivedContentView.Sources(fullInfo), element.result).contentElement

  private def prediction(fullInfo: FullInfo, element: PredictRunInteraction): Option[WorkbookInteractionElement[? <: InteractionFormat]] =
    fullInfo.current.workbookInfo.flatMap(_.loadedWorkbook.allContainedInteractionsById.get(element.prediction))

  /** What covers the result: the button running the program, once there is a prediction, and what it waits for or does. */
  private def cover(fullInfo: FullInfo, prediction: Option[WorkbookInteractionElement[? <: InteractionFormat]], run: () => Unit): Element = {
    val predicted = prediction.fold[Signal[Boolean]](Val(false))(hasAnswer(fullInfo, _))
    div(cls := "predict-run__cover",
      HtmlButtonElement.withTextLabel(fullInfo, InteractionEditorLabel.ProgramExecution("Run"), _ => run(),
        predicted.map(ready => ButtonState(enabled = ready))).getDomElement(),
      p(text <-- predicted.flatMapSwitch(ready => fullInfo.signals.textSignal(
        if ready then InteractionEditorLabel.PredictRun("FinalHint") else InteractionEditorLabel.PredictRun("PredictFirst")))))
  }

  private def hasAnswer[F <: InteractionFormat](fullInfo: FullInfo, prediction: WorkbookInteractionElement[F]): Signal[Boolean] =
    fullInfo.interactions.answerSignal(prediction).map(_ != prediction.defaultValue).distinct

  private def shownPrediction[F <: InteractionFormat](fullInfo: FullInfo, prediction: WorkbookInteractionElement[F]): Element =
    div(cls := "predict-run__prediction",
      h4(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.PredictRun("Prediction"))),
      children <-- fullInfo.interactions.answerSignal(prediction)
        .map(prediction.answerContent(_).map(WorkbookContentView(fullInfo, _))))
}
