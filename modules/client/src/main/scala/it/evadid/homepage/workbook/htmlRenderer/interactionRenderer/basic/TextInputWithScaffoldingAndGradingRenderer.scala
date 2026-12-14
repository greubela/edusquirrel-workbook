package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.webElements.editor.TextDraftEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading


object TextInputWithScaffoldingAndGradingRenderer extends LineBasedRenderingFactory[TextInputWithScaffoldingAndGrading] {
  override protected def createRendering(fullInfo: FullInfo, element: TextInputWithScaffoldingAndGrading): AtomarLineRendering = {
    val reporter = fullInfo.reporters.reportersFor(element).grading
    val content = div(
      cls := "text-input-feedback",
      p(cls := "text-input-feedback__task", child.text <-- fullInfo.signals.textSignal(element.instructionText)),
      {
        val editor = TextDraftEditor(fullInfo, element)
        editor.field.amend(aria.label <-- fullInfo.signals.textSignal(element.instructionText))
        editor.element
      },
      Option.when(reporter.isGradingSupported || reporter.isScaffoldingSupported)(
        p(cls := "interaction-scaffolding__notice", child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("AiGradingNotice"))))
    )
    // basicLine appends the shared feedback panel (results and hints) and the status icons.
    AtomarLineRendering.basicLine(fullInfo, element, content)
  }
}
