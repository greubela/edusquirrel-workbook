package it.evadid.homepage.webElements.editor.code.EvaEditor.debug

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[ProgramDebugger]]; `text` also names its step navigation
  * ([[it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepNavigator]]).
  */
final case class ProgramDebuggerLabels(text: LanguageMapContentId => Signal[String]) {
  private def label(key: String): Signal[String] = text(InteractionEditorLabel.ProgramDebugger(key))

  /** The tab beside an editor's modes that shows the debugger. */
  val tab: Signal[String] = label("Tab")
  val recording: Signal[String] = label("Recording")

  /** The line that runs next, `{line}`. */
  val next: Signal[String] = label("Next")
  val end: Signal[String] = label("End")
  val variables: Signal[String] = label("Variables")

  /** The calls' heading at module level, which is no function. */
  val module: Signal[String] = label("Module")
  val noVariables: Signal[String] = label("NoVariables")
  val output: Signal[String] = label("Output")
  val drawing: Signal[String] = label("Drawing")
  val code: Signal[String] = label("Code")

  /** Before the reason the program's code cannot be shown. */
  val unavailable: Signal[String] = label("Unavailable")
}
