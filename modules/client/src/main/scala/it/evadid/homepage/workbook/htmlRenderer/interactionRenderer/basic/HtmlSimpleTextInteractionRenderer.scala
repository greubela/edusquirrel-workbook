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

/** A text answer; one that accepts a number shows how it reads what is typed ([[NumberReadingView]]); with LLM help ([[TextInteraction.llm]]) it shows its task above the field and notes that an AI gives
  * the feedback. The shared feedback panel (results and hints) follows from [[AtomarLineRendering.basicLine]].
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
        val task = fullInfo.signals.textSignal(help.task)
        editor.field.amend(aria.label <-- task)
        AtomarLineRendering.basicLine(fullInfo, workbookElement, div(cls := "text-input-feedback",
          p(cls := "text-input-feedback__task", child.text <-- task),
          editor.element,
          p(cls := "interaction-scaffolding__notice", child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("AiGradingNotice")))))
    }
  }
}
