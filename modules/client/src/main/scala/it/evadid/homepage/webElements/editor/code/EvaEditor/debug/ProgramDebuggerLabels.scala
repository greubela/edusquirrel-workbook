package it.evadid.homepage.webElements.editor.code.EvaEditor.debug

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[ProgramDebugger]]; `text` also names its step navigation
  * ([[it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepNavigator]]).
  */
final case class ProgramDebuggerLabels(text: LanguageMapContentId => Signal[String]) {
  /** The tab beside an editor's modes that shows the debugger. */
  val tab: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Tab"))
  val recording: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Recording"))

  /** The line that runs next, `{line}`. */
  val next: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Next"))
  val end: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("End"))
  val variables: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Variables"))

  /** The calls' heading at module level, which is no function. */
  val module: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Module"))
  val noVariables: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("NoVariables"))
  val output: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Output"))
  val drawing: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Drawing"))
  val code: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Code"))

  /** Before the reason the program's code cannot be shown. */
  val unavailable: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Unavailable"))
}
