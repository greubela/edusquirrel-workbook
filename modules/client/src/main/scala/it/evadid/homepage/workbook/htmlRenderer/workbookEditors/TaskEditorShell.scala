package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.SettingsSideTab
import it.evadid.homepage.webElements.editor.{AnswerHistory, EditorShell}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}

/** The single way workbook renderers open an editor fullscreen for a task: the [[EditorShell]] with the task as the first
  * tab of its side panel and the task's tabs ([[TaskSidePanel]]) before the editor's own, the editor settings
  * ([[SettingsSideTab]]) last. The shell shows the answer's history
  * unless the editor shows it itself ([[Editor.showsHistory]]).
  */
object TaskEditorShell {
  def apply(editor: Editor[?], task: TaskSidePanel[?]): EditorShell =
    EditorShell(editor, task.task, task.tabs, SettingsSideTab.of(task.fullInfo, editor), task.fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")),
      Option.unless(editor.showsHistory)(AnswerHistory.of(task.fullInfo.interactions, task.part.interaction).buttons(AnswerHistory.Labels.fromContent(id => task.fullInfo.signals.textSignal(id)))))

  /** `editor` beside `interaction`'s hints and checks and the task's `modules`, without an instruction of its own. */
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], editor: Editor[?],
      modules: Seq[ElementCard] = Nil, checks: TaskSidePanel.Checks = TaskSidePanel.Checks.OwnTab): EditorShell =
    apply(editor, TaskSidePanel(fullInfo, GradedPart.whole(interaction), None, fullInfo.reporters.reportersFor(interaction).grading, modules, DerivedContentView.Sources(fullInfo),
      checks))

  /** `editor` on a copy of another person's answer: only the editor settings beside it, since the page's hints,
    * checks and history belong to the page's own answer.
    */
  def detached(fullInfo: FullInfo, editor: Editor[?]): EditorShell =
    EditorShell(editor, None, Nil, SettingsSideTab.of(fullInfo, editor), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")), None)
}
