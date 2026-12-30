package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.{NumberReadingView, TextDraftEditor}
import it.evadid.homepage.webElements.editor.config.TextEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.grading.AcceptedAnswers
import it.evadid.workbook.interactions.basic.TextInteraction

/** A text answer; one that accepts a number shows how it reads what is typed ([[NumberReadingView]]); with LLM help
  * ([[TextInteraction.llm]]) it notes below the field that an AI gives the feedback and names the field after the LLM's
  * task. The workbook shows the question itself, as for any other answer. The shared feedback panel (results and hints)
  * follows from [[AtomarLineRendering.basicLine]].
  */
object HtmlSimpleTextInteractionRenderer extends LineBasedRenderingFactory[TextInteraction] {

  private val initConfig: TextEditorConfig = TextEditorConfig.defaultConfig

  override protected def createRendering(fullInfo: FullInfo, workbookElement: TextInteraction): AtomarLineRendering = {
    val editor = TextDraftEditor(fullInfo, workbookElement, Val(initConfig))
    if workbookElement.check.exists(check => AcceptedAnswers.expectsNumber(check.accepted)) then
      editor.element.amend(NumberReadingView.element(fullInfo, editor.typed))
    workbookElement.llm match {
      case None => AtomarLineRendering.basicLine(fullInfo, workbookElement, editor.element, "simple-text-editor")
      case Some(help) =>
        editor.field.amend(aria.label <-- fullInfo.signals.textSignal(help.task))
        AtomarLineRendering.basicLine(fullInfo, workbookElement, div(cls := "text-input-feedback",
          editor.element,
          p(cls := "interaction-scaffolding__notice", child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("AiGradingNotice")))))
    }
  }
}
