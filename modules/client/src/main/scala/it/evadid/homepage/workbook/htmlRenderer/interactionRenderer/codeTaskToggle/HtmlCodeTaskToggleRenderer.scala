package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.codeTaskToggle

import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.codeMirrorConfigVar
import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.FillInCodeEditor
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.reorderExercise.HtmlReorderInteractionRenderer
import it.evadid.workbook.interactions.codeTaskToggle.CodeTaskToggleInteraction
import it.evadid.workbook.sync.UpdateImportance


object HtmlCodeTaskToggleRenderer extends LineBasedRenderingFactory[CodeTaskToggleInteraction] {

  override protected def createRendering(fullInfo: FullInfo, interaction: CodeTaskToggleInteraction): AtomarLineRendering = {
    val stateVar = fullInfo.interactions.boundVar(interaction, UpdateImportance.MINOR)
    val advancedCodeVar: Var[String] = stateVar.zoomLazy(_.advancedCode)((state, code) => state.copy(advancedCode = code))

    def reorderEditor(): Element = div(
      children <-- HtmlReorderInteractionRenderer.renderWorkbookElement(fullInfo, interaction.reorder).rendering.elementsWithoutContainer.allElementsSignal)

    def codeEditor(): Element = FillInCodeEditor(
      codeState = advancedCodeVar,
      resetTemplate = interaction.advancedCodeTemplate,
      title = fullInfo.signals.textSignal(interaction.codeEditorTitle),
      loadingLabel = fullInfo.signals.textSignal(InteractionEditorLabel.EvaEditor("Loading")),
      todoLegend = fullInfo.signals.textSignal(InteractionEditorLabel.CodeTaskToggle("TodoLegend")),
      checkButtonLabel = fullInfo.signals.textSignal(InteractionEditorLabel.CodeTaskToggle("Check")),
      resetButtonLabel = fullInfo.signals.textSignal(InteractionEditorLabel.CodeTaskToggle("Reset")),
      resetConfirmMessage = fullInfo.signals.textSignal(InteractionEditorLabel.CodeTaskToggle("ResetConfirm")),
      resetConfirmYes = fullInfo.signals.textSignal(InteractionEditorLabel.CodeTaskToggle("ResetConfirmYes")),
      resetConfirmNo = fullInfo.signals.textSignal(InteractionEditorLabel.CodeTaskToggle("ResetConfirmNo")),
      incompleteIntroId = InteractionEditorLabel.CodeTaskToggle("AdvancedFeedbackIncomplete"),
      successMessageId = interaction.advancedSuccessMessage,
      requirements = interaction.advancedRequirements,
      resolveText = fullInfo.signals.textSignal,
      editorConfig = fullInfo.homepage.structureEditorConfig.codeMirrorConfigVar,
      language = interaction.reorder.programmingLanguage
    )

    def modeButton(labelId: LanguageMapContentId, beginner: Boolean): Element = button(
      cls := "mode-toggle__btn",
      cls("mode-toggle__btn--active") <-- stateVar.signal.map(_.isBeginnerMode == beginner),
      text <-- fullInfo.signals.textSignal(labelId),
      onClick --> { _ => stateVar.update(_.copy(isBeginnerMode = beginner)) }
    )

    // Only the selected editor exists; switching modes creates the other one from the saved answer.
    val dom = div(
      cls := "task-box",
      div(cls := "mode-toggle", modeButton(InteractionEditorLabel.CodeTaskToggle("BeginnerMode"), beginner = true), modeButton(InteractionEditorLabel.CodeTaskToggle("AdvancedMode"), beginner = false)),
      child <-- stateVar.signal.map(_.isBeginnerMode).distinct.map(beginner => if beginner then reorderEditor() else codeEditor())
    )

    AtomarLineRendering.basicLine(fullInfo, interaction, dom, "code-task-toggle")
  }

}
