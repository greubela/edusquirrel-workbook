package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** The single way workbook renderers open an editor fullscreen for a task: the [[EditorShell]] with the task's
  * [[GradingSidePanel]] (as [[EditorGradingSideTab]]) before the editor's own tabs.
  */
object TaskEditorShell {
  def apply(editor: Editor[?], task: GradingSidePanel[?]): EditorShell =
    EditorShell(editor, Seq(EditorGradingSideTab(task)), task.fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")))
}
