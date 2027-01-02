package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}

/** The interaction editors and their parts that have labels. All their labels are entries `<editor>-<key>` of the one
  * `interactionEditor` language map, e.g. `interactionEditor/MailEditor-Send`, which also holds the texts core names
  * ([[MessageText.entryId]]); workbook content stays in workbook maps and the shared workbook chrome (navigation,
  * feedback panel) in `basic`.
  */
enum InteractionEditorLabel {
  /** Shared by all editors: opening one and its side panel. */
  case Editor
  case EvaEditor, BlockEditor, CodeComponentEditor, JavaEditor, PythonEditor, ScalaEditor, ArduinoEditor, StructureDialog, ClassDiagram, ProgramExecution, ProjectImport
  case ProgrammingEditor, ProgramData, ProgramDebugger, LiveMode, StepNavigator, SortSteps, TurtleSteps, Neighbours, TurtleStitch, RobotWorld
  case QrEditor, SortingEditor, SortingReasonEditor, MatchingEditor, LikertScale, TextEditor, ImageMarks, PointGroups
  case FindLineEditor, NumberReading, PredictRun
  case MailEditor, SqlEditor
  case NeuronEditor, PixelEditor, NetworkEditor
  case ClusterLab

  /** This editor's label `key`. */
  def apply(key: String): LanguageMapContentId = LanguageMapContentId(InteractionEditorLabel.languageMapId, s"$this-$key")
}

object InteractionEditorLabel {
  val languageMapId: String = MessageText.languageMapId
}
