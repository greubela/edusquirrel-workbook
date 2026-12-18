package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonEditorLabels
import it.evadid.homepage.webElements.editor.code.EvaEditor.debug.ProgramDebuggerLabels
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgrammingExecutionLabels, SourceWarningLabels}
import it.evadid.homepage.webElements.editor.code.BlockEditor.BlockEditorLabels
import it.evadid.homepage.webElements.download.ProjectImportLabels

/** UI strings for Eva; supply via [[fromContent]] from a workbook renderer. */
final case class EvaEditorLabels(
    unavailable: Signal[String],
    languages: Signal[String],
    switchFailed: Signal[String],
    dismissNotice: Signal[String],
    loading: Signal[String],
    configTab: Signal[String],
    noSettings: Signal[String],
    outputTab: Signal[String],
    reset: Signal[String],

    /** Beside blocks new to the exercise in the block palette. */
    newBlock: Signal[String],

    /** The answer's history buttons beside reset: their group, back, forward and latest. */
    history: Signal[String],
    historyBack: Signal[String],
    historyForward: Signal[String],
    historyLatest: Signal[String],
    conversion: Signal[EvaConversionTexts],
    stateDialogs: Signal[EvaStateDialogTexts],
    execution: ProgrammingExecutionLabels,
    debugger: ProgramDebuggerLabels,
    projectImport: ProjectImportLabels,
    sourceWarnings: SourceWarningLabels,
    blocks: BlockEditorLabels,
    python: PythonEditorLabels,
    java: JavaEditorLabels,

    /** Core's texts in words ([[MessageText.in]]). */
    messages: Signal[MessageText => String]
)

object EvaEditorLabels {
  /** The labels from `text`, one entry's text, and `texts`, every entry's text in the current language (for core's
    * texts, [[MessageText.in]]).
    */
  def fromContent(text: LanguageMapContentId => Signal[String], texts: Signal[LanguageMapContentId => String]): EvaEditorLabels = {
    val messages = texts.map(found => (message: MessageText) => message.in(found))
    EvaEditorLabels(
      unavailable = text(InteractionEditorLabel.EvaEditor("Unavailable")),
      languages = text(InteractionEditorLabel.EvaEditor("Languages")),
      switchFailed = text(InteractionEditorLabel.EvaEditor("SwitchFailed")),
      dismissNotice = text(InteractionEditorLabel.EvaEditor("DismissNotice")),
      loading = text(InteractionEditorLabel.EvaEditor("Loading")),
      configTab = text(InteractionEditorLabel.EvaEditor("ConfigTab")),
      noSettings = text(InteractionEditorLabel.EvaEditor("NoSettings")),
      outputTab = text(InteractionEditorLabel.EvaEditor("OutputTab")),
      reset = text(InteractionEditorLabel.CodeTaskToggle("Reset")),
      newBlock = text(InteractionEditorLabel.EvaEditor("NewBlock")),
      history = text(InteractionEditorLabel.EvaEditor("History")),
      historyBack = text(InteractionEditorLabel.EvaEditor("HistoryBack")),
      historyForward = text(InteractionEditorLabel.EvaEditor("HistoryForward")),
      historyLatest = text(InteractionEditorLabel.EvaEditor("HistoryLatest")),
      conversion = EvaConversionTexts.fromContent(text, messages),
      stateDialogs = EvaStateDialogTexts.fromContent(text, messages),
      execution = ProgrammingExecutionLabels.fromContent(text),
      debugger = ProgramDebuggerLabels(text),
      projectImport = ProjectImportLabels.fromContent(text),
      sourceWarnings = SourceWarningLabels(text, messages),
      blocks = BlockEditorLabels.fromContent(text),
      python = PythonEditorLabels(text, messages),
      java = JavaEditorLabels(text, messages),
      messages = messages
    )
  }
}
