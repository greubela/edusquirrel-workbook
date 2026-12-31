package it.evadid.homepage.webElements.editor.code.eva.program

import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.vm.execution.ProgramEngine

/** UI strings of [[ProgrammingExecutionPanel]]. */
final case class ProgrammingExecutionLabels(
    console: Signal[String],

    run: Signal[String],

    /** The arrows choosing the main method Run runs ([[ProgrammingExecutionPanel.Mains]]). */
    previousMain: Signal[String],
    nextMain: Signal[String],

    /** The setting choosing how Run runs ([[it.evadid.vm.execution.ProgramEngine]]): its caption, its
      * options, and the link to it beside a failed run.
      */
    runner: Signal[String],
    runnerStatic: Signal[String],
    runnerPyodide: Signal[String],
    runnerPyodideOrStatic: Signal[String],
    chooseRunner: Signal[String],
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
    draftsLeft: Signal[String],

    /** Before the errors a run stops at when it reaches them, beside Run (decision D7 of docs/architecture/messages.md). */
    stopsAt: Signal[String],

    /** The console's line for a run stopped at code that cannot run (unsupported or unreadable), `_` its first line. */
    stoppedAt: Signal[String],

    /** The status of a run that did not come about, by its cause, with whether trying again helps. */
    failure: FailureCause => Signal[String],

    /** The status line above a console showing an earlier run ([[LatestResultStatus]]). */
    latest: LatestResultStatus.Labels
) {
  /** The name of the setting's option `runner`, which also captions the tab of its result. */
  def runnerOf(runner: ProgramEngine): Signal[String] = runner match {
    case ProgramEngine.Static => runnerStatic
    case ProgramEngine.Pyodide => runnerPyodide
    case ProgramEngine.PyodideOrStatic => runnerPyodideOrStatic
  }
}

object ProgrammingExecutionLabels {
  def fromContent(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]): ProgrammingExecutionLabels = ProgrammingExecutionLabels(
    console = text(InteractionEditorLabel.ProgramExecution("Console")),
    run = text(InteractionEditorLabel.ProgramExecution("Run")),
    previousMain = text(InteractionEditorLabel.ProgramExecution("PreviousMain")),
    nextMain = text(InteractionEditorLabel.ProgramExecution("NextMain")),
    runner = text(InteractionEditorLabel.ProgramExecution("Runner")),
    runnerStatic = text(InteractionEditorLabel.ProgramExecution("RunnerStatic")),
    runnerPyodide = text(InteractionEditorLabel.ProgramExecution("RunnerPyodide")),
    runnerPyodideOrStatic = text(InteractionEditorLabel.ProgramExecution("RunnerPyodideOrStatic")),
    chooseRunner = text(InteractionEditorLabel.ProgramExecution("ChooseRunner")),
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
    draftsLeft = text(InteractionEditorLabel.ProgramExecution("DraftsLeft")),
    stopsAt = text(InteractionEditorLabel.ProgramExecution("StopsAt")),
    stoppedAt = text(InteractionEditorLabel.ProgramExecution("StoppedAt")),
    failure = cause => text(WorkbookLabel.failure(cause)),
    latest = LatestResultStatus.Labels.fromContent(text, messages))
}
