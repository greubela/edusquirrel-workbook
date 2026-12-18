package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.vm.state.ProgrammingState

/** UI strings of [[ProgrammingExecutionPanel]]. */
final case class ProgrammingExecutionLabels(
    console: Signal[String],

    /** Run of each kind of run ([[AnnotationFormat.programRuns]]): statically and in Pyodide. */
    runStatic: Signal[String],
    runPyodide: Signal[String],
    stop: Signal[String],

    /** The debugging button, and its tooltip while the shown editor has no debugger. */
    debug: Signal[String],
    debugUnavailable: Signal[String],
    running: Signal[String],
    stopped: Signal[String],

    /** A completed run, with or without printed output. */
    finished: Signal[String],
    finishedWithoutOutput: Signal[String],

    /** Before those, when Run showed the unchanged program's recorded run again instead of running it. */
    unchanged: Signal[String],
    unavailable: Signal[String],
    download: Signal[String],

    /** Before the main method the shown run executed, which follows it as links to its class and method. */
    executedMethod: Signal[String],

    /** Instead of those, after a run of a program that starts at main methods but has none. */
    noMainMethod: Signal[String],

    /** Why drafts a forced commit leaves keep the program from running, above the definitions holding them. */
    draftsLeft: Signal[String]
) {
  def run(format: AnnotationFormat[ProgrammingState, ?]): Signal[String] =
    if format == AnnotationFormat.PyodideTraceFormat then runPyodide else runStatic
}

object ProgrammingExecutionLabels {
  def fromContent(text: LanguageMapContentId => Signal[String]): ProgrammingExecutionLabels = ProgrammingExecutionLabels(
    console = text(InteractionEditorLabel.ProgramExecution("Console")),
    runStatic = text(InteractionEditorLabel.ProgramExecution("RunStatic")),
    runPyodide = text(InteractionEditorLabel.ProgramExecution("RunPyodide")),
    stop = text(InteractionEditorLabel.ProgramExecution("Stop")),
    debug = text(InteractionEditorLabel.ProgramExecution("Debug")),
    debugUnavailable = text(InteractionEditorLabel.ProgramExecution("DebugUnavailable")),
    running = text(InteractionEditorLabel.ProgramExecution("Running")),
    stopped = text(InteractionEditorLabel.ProgramExecution("Stopped")),
    finished = text(InteractionEditorLabel.ProgramExecution("Finished")),
    finishedWithoutOutput = text(InteractionEditorLabel.ProgramExecution("FinishedWithoutOutput")),
    unchanged = text(InteractionEditorLabel.ProgramExecution("Unchanged")),
    unavailable = text(InteractionEditorLabel.ProgramExecution("Unavailable")),
    download = text(InteractionEditorLabel.ProgramExecution("DownloadProject")),
    executedMethod = text(InteractionEditorLabel.ProgramExecution("ExecutedMethod")),
    noMainMethod = text(InteractionEditorLabel.ProgramExecution("NoMainMethod")),
    draftsLeft = text(InteractionEditorLabel.ProgramExecution("DraftsLeft")))
}
