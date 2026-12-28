package it.evadid.homepage.webElements.editor.code.eva.debug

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

  /** The module's row, which is no call. */
  val module: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Module"))
  val noVariables: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("NoVariables"))
  val output: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Output"))
  val drawing: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Drawing"))
  val code: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Code"))

  /** Before the reason the program's code cannot be shown. */
  val unavailable: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Unavailable"))

  /** The line a call is at, `{line}`. */
  val line: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Line"))

  /** The file `{file}` and line `{line}` a call is at, in a program of several files. */
  val fileLine: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("FileLine"))

  /** The mark of the file whose line runs next. */
  val running: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Running"))

  /** One hidden call, `{call}`, and several, `{count}` and `{calls}`. */
  val hiddenCall: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("HiddenCall"))
  val hiddenCalls: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("HiddenCalls"))
  val hideCalls: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("HideCalls"))

  /** The mark of a call's parameters. */
  val parameter: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Parameter"))

  /** The hint on a value that changed since the step before. */
  val changed: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("Changed"))

  /** What clicking a call's name does. */
  val showLine: Signal[String] = text(InteractionEditorLabel.ProgramDebugger("ShowLine"))
}
