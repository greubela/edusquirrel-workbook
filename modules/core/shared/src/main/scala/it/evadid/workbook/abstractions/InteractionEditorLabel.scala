package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The interaction editors and their parts that have labels. All their labels are entries `<editor>-<key>` of the one
  * `interactionEditor` language map, e.g. `interactionEditor/MailEditor-Send`; workbook content stays in workbook maps
  * and the shared workbook chrome (navigation, feedback panel) in `basic`.
  */
enum InteractionEditorLabel {
  /** Shared by all editors: opening one and its side panel. */
  case Editor
  case EvaEditor, BlockEditor, CodeComponentEditor, JavaEditor, PythonEditor, ClassDiagram, SourceWarning, ProgramExecution, ProjectImport
  case ProgrammingEditor, ProgramData, ProgramDebugger, StepNavigator, SortSteps, TurtleSteps, TurtleStitch
  case QrEditor, SortingEditor, SortingReasonEditor, MatchingEditor, LikertScale, CodeTaskToggle, ChatEditor, TextEditor
  case FindLineEditor
  case MailEditor
  /** Texts core names where they arise ([[it.evadid.core.datastructures.language.MessageText]]), not an editor's own. */
  case Message

  /** This editor's label `key`. */
  def apply(key: String): LanguageMapContentId = LanguageMapContentId(InteractionEditorLabel.languageMapId, s"$this-$key")
}

object InteractionEditorLabel {
  val languageMapId = "interactionEditor"
}
