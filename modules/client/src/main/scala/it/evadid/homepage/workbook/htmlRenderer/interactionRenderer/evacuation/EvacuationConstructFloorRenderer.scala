package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.evacuation.ScenarioEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.evacuation.EvacuationConstructFloorInteraction
import it.evadid.workbook.sync.UpdateImportance.MAJOR

case object EvacuationConstructFloorRenderer extends LineBasedRenderingFactory[EvacuationConstructFloorInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: EvacuationConstructFloorInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, MAJOR)
    val preview = p(cls := "evacuation-preview", role := "status",
      text <-- state.signal.combineWith(fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/evacuationPreview")))
        .map((plan, template) => template.replace("{cols}", plan.cols.toString).replace("{rows}", plan.rows.toString)
          .replace("{people}", plan.peopleCount.toString).replace("{exits}", plan.exitCount.toString)),
      span(text <-- LabelSelection(state.signal.map(e.requirements.isSatisfiedBy),
        Seq("digitalWorkbooks/evacuationComplete", "digitalWorkbooks/evacuationIncomplete"), key => fullInfo.signals.textSignal(LanguageMapContentId(key)))(passed =>
        Some(if (passed) "digitalWorkbooks/evacuationComplete" else "digitalWorkbooks/evacuationIncomplete"))))
    AtomarLineRendering.editorCardLine(fullInfo, e, LanguageMapContentId("digitalWorkbooks/evacuationTitle"), preview,
      () => ScenarioEditor(fullInfo, state, AnswerReset.of(fullInfo.interactions, e), e.isDisabledState.toAirstreamVar.signal, e.requirements))
  }
}
