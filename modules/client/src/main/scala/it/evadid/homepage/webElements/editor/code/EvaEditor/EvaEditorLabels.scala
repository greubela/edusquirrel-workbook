package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgrammingExecutionLabels, SourceWarningLabels}
import it.evadid.homepage.webElements.editor.code.BlockEditor.BlockEditorLabels
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapEditorSettings

/** UI strings for Eva; supply via [[fromContent]] from a workbook renderer. */
final case class EvaEditorLabels(
    unavailable: Signal[String],
    languages: Signal[String],
    switchFailed: Signal[String],
    loading: Signal[String],
    configTab: Signal[String],
    noSettings: Signal[String],
    classDiagramTab: Signal[String],
    noClassDiagram: Signal[String],
    outputTab: Signal[String],
    reset: Signal[String],
    conversion: Signal[EvaConversionTexts],
    execution: ProgrammingExecutionLabels,
    sourceWarnings: SourceWarningLabels,
    blocks: BlockEditorLabels,
    snap: SnapEditorSettings.Labels,
    python: it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonEditorLabels,
    java: JavaEditorLabels
)

object EvaEditorLabels {
  def fromContent(text: LanguageMapContentId => Signal[String]): EvaEditorLabels = EvaEditorLabels(
    unavailable = text(InteractionEditorLabel.EvaEditor("Unavailable")),
    languages = text(InteractionEditorLabel.EvaEditor("Languages")),
    switchFailed = text(InteractionEditorLabel.EvaEditor("SwitchFailed")),
    loading = text(InteractionEditorLabel.EvaEditor("Loading")),
    configTab = text(InteractionEditorLabel.EvaEditor("ConfigTab")),
    noSettings = text(InteractionEditorLabel.EvaEditor("NoSettings")),
    classDiagramTab = text(InteractionEditorLabel.ClassDiagram("Title")),
    noClassDiagram = text(InteractionEditorLabel.EvaEditor("NoClassDiagram")),
    outputTab = text(InteractionEditorLabel.EvaEditor("OutputTab")),
    reset = text(InteractionEditorLabel.CodeTaskToggle("Reset")),
    conversion = Signal.combine(text(InteractionEditorLabel.EvaEditor("ConversionUnparsable")),
      text(InteractionEditorLabel.EvaEditor("ConversionUnsupported")), text(InteractionEditorLabel.EvaEditor("ConversionLine")),
      text(InteractionEditorLabel.EvaEditor("ConversionWarnings")), text(InteractionEditorLabel.EvaEditor("ConversionPending")),
      text(InteractionEditorLabel.EvaEditor("ConversionChanges")), text(InteractionEditorLabel.EvaEditor("CommitRewrites")))
      .map(EvaConversionTexts.apply),
    execution = ProgrammingExecutionLabels.fromContent(text),
    sourceWarnings = SourceWarningLabels(text),
    blocks = BlockEditorLabels.fromContent(text),
    snap = SnapEditorSettings.Labels.fromContent(text),
    python = new it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonEditorLabels(text),
    java = JavaEditorLabels.fromContent(text)
  )
}
