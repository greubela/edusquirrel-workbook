package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLabels
import it.evadid.homepage.webElements.editor.code.eva.debug.ProgramDebuggerLabels
import it.evadid.homepage.webElements.editor.code.eva.live.LiveLabels
import it.evadid.homepage.webElements.editor.code.eva.program.ProgrammingExecutionLabels
import it.evadid.homepage.webElements.editor.code.block.BlockEditorLabels
import it.evadid.homepage.webElements.download.ProjectImportLabels
import it.evadid.homepage.webElements.editor.AnswerHistory

/** UI strings for Eva; supply via [[fromContent]] from a workbook renderer. */
final case class EvaEditorLabels(
    unavailable: Signal[String],
    languages: Signal[String],
    switchFailed: Signal[String],
    downloadFailed: Signal[String],
    dismissNotice: Signal[String],
    loading: Signal[String],
    outputTab: Signal[String],
    reset: Signal[String],

    /** Beside blocks new to the exercise in the block palette. */
    newBlock: Signal[String],

    /** The answer's history buttons ([[AnswerHistory]]). */
    history: AnswerHistory.Labels,
    conversion: Signal[EvaConversionTexts],
    stateDialogs: Signal[EvaStateDialogTexts],
    execution: ProgrammingExecutionLabels,
    debugger: ProgramDebuggerLabels,
    live: LiveLabels,
    projectImport: ProjectImportLabels,
    blocks: BlockEditorLabels,
    python: CodeComponentLabels,
    java: CodeComponentLabels,
    scala: CodeComponentLabels,
    arduino: CodeComponentLabels,

    /** Core's texts in words ([[MessageText.in]]). */
    messages: Signal[MessageText => String]
)

object EvaEditorLabels {
  /** The labels from `text`, one entry's text, and `messages`, core's texts in the current language
    * (`HomepageSignalInfo.messages`).
    */
  def fromContent(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]): EvaEditorLabels = {
    EvaEditorLabels(
      unavailable = text(InteractionEditorLabel.EvaEditor("Unavailable")),
      languages = text(InteractionEditorLabel.EvaEditor("Languages")),
      switchFailed = text(InteractionEditorLabel.EvaEditor("SwitchFailed")),
      downloadFailed = text(InteractionEditorLabel.EvaEditor("DownloadFailed")),
      dismissNotice = text(InteractionEditorLabel.EvaEditor("DismissNotice")),
      loading = text(InteractionEditorLabel.EvaEditor("Loading")),
      outputTab = text(InteractionEditorLabel.EvaEditor("OutputTab")),
      reset = text(InteractionEditorLabel.Editor("Reset")),
      newBlock = text(InteractionEditorLabel.EvaEditor("NewBlock")),
      history = AnswerHistory.Labels.fromContent(text),
      conversion = EvaConversionTexts.fromContent(text, messages),
      stateDialogs = EvaStateDialogTexts.fromContent(text, messages),
      execution = ProgrammingExecutionLabels.fromContent(text, messages),
      debugger = ProgramDebuggerLabels(text),
      live = LiveLabels(text),
      projectImport = ProjectImportLabels.fromContent(text),
      blocks = BlockEditorLabels.fromContent(text),
      python = CodeComponentLabels(text, messages, InteractionEditorLabel.PythonEditor),
      java = CodeComponentLabels(text, messages, InteractionEditorLabel.JavaEditor),
      scala = CodeComponentLabels(text, messages, InteractionEditorLabel.ScalaEditor),
      arduino = CodeComponentLabels(text, messages, InteractionEditorLabel.ArduinoEditor),
      messages = messages
    )
  }
}
