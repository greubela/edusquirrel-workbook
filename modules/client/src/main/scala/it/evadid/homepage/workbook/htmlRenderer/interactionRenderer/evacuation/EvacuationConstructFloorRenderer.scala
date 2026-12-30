package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.evacuation.ScenarioEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFloorPlan}
import it.evadid.workbook.sync.UpdateImportance.MAJOR

case object EvacuationConstructFloorRenderer extends LineBasedRenderingFactory[EvacuationConstructFloorInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: EvacuationConstructFloorInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, MAJOR)
    val preview = p(cls := "evacuation-preview", role := "status",
      text <-- state.signal.combineWith(fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/evacuationPreview")))
        .map((plan, template) => template.filledIn(Seq(plan.cols.toString, plan.rows.toString, plan.peopleCount.toString, plan.exitCount.toString))),
      span(text <-- LabelSelection(state.signal.map(e.requirements.isSatisfiedBy),
        Seq("digitalWorkbooks/evacuationComplete", "digitalWorkbooks/evacuationIncomplete"), key => fullInfo.signals.textSignal(LanguageMapContentId(key)))(passed =>
        Some(if (passed) "digitalWorkbooks/evacuationComplete" else "digitalWorkbooks/evacuationIncomplete"))))
    AtomarLineRendering.editorCardLine(fullInfo, e, LanguageMapContentId("digitalWorkbooks/evacuationTitle"), preview,
      () => editor(fullInfo, e, state))
  }

  /** The exercise's editor on its answer `state`, in the workbook's fullscreen and on its own page. */
  def editor(fullInfo: FullInfo, e: EvacuationConstructFloorInteraction, state: Var[EvacuationFloorPlan]): ScenarioEditor =
    ScenarioEditor(fullInfo, state, AnswerReset.of(fullInfo.interactions, e), e.requirements)
}
