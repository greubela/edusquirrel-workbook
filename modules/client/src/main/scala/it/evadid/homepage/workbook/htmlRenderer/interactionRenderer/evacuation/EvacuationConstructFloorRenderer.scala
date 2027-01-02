package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.evacuation.ScenarioEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{EvacuationConstructFloorInteractionFormat, State}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFloorPlan}

case object EvacuationConstructFloorRenderer extends AnswerView.Factory[EvacuationConstructFloorInteractionFormat.type, EvacuationConstructFloorInteraction] {
  override def answerView(fullInfo: FullInfo, e: EvacuationConstructFloorInteraction, answer: AnswerBinding[State[EvacuationConstructFloorInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val preview = p(cls := "evacuation-preview", role := "status",
      text <-- state.signal.combineWith(fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/evacuationPreview")))
        .map((plan, template) => template.filledIn(Seq(plan.cols.toString, plan.rows.toString, plan.peopleCount.toString, plan.exitCount.toString))),
      span(text <-- LabelSelection(state.signal.map(e.requirements.isSatisfiedBy),
        Seq("digitalWorkbooks/evacuationComplete", "digitalWorkbooks/evacuationIncomplete"), key => fullInfo.signals.textSignal(LanguageMapContentId(key)))(passed =>
        Some(if (passed) "digitalWorkbooks/evacuationComplete" else "digitalWorkbooks/evacuationIncomplete"))))
    AnswerView.Card(LanguageMapContentId("digitalWorkbooks/evacuationTitle"), AnswerView.Preview.Shown(preview),
      () => editor(fullInfo, e, answer))
  }

  /** The exercise's editor on its `answer`, in the workbook's fullscreen and on its own page. */
  def editor(fullInfo: FullInfo, e: EvacuationConstructFloorInteraction, answer: AnswerBinding[EvacuationFloorPlan]): ScenarioEditor =
    ScenarioEditor(fullInfo, answer.answer, answer.reset)
}
