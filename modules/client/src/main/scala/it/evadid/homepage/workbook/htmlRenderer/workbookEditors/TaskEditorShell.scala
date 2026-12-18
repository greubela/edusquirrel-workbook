package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}

/** The single way workbook renderers open an editor fullscreen for a task: the [[EditorShell]] with the task's
  * [[GradingSidePanel]] (as [[EditorGradingSideTab]]) before the editor's own tabs; an empty task panel is left out.
  */
object TaskEditorShell {
  def apply(editor: Editor[?], task: GradingSidePanel[?]): EditorShell =
    EditorShell(editor, Option.unless(task.isEmpty)(EditorGradingSideTab(task)).toSeq, task.fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")))

  /** `editor` beside `interaction`'s hints and checks, without an instruction or modules of its own. */
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], editor: Editor[?]): EditorShell =
    apply(editor, GradingSidePanel(fullInfo, interaction, None, fullInfo.reporters.reportersFor(interaction).grading, Nil))
}
