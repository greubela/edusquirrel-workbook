package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId

/** UI strings of [[ProgrammingExecutionPanel]]. */
final case class ProgrammingExecutionLabels(
    console: Signal[String],
    run: Signal[String],
    stop: Signal[String],
    running: Signal[String],
    stopped: Signal[String],
    unavailable: Signal[String],
    download: Signal[String],
    /** Which main method a run started at, its `{main}`. */
    startedAt: Signal[String],
    /** Why drafts a forced commit leaves keep the program from running, above the definitions holding them. */
    draftsLeft: Signal[String]
)

object ProgrammingExecutionLabels {
  def fromContent(text: LanguageMapContentId => Signal[String]): ProgrammingExecutionLabels = {
    def label(key: String) = text(InteractionEditorLabel.ProgramExecution(key))
    ProgrammingExecutionLabels(label("Console"), label("Run"), label("Stop"), label("Running"),
      label("Stopped"), label("Unavailable"), label("DownloadProject"), label("StartedAt"),
      label("DraftsLeft"))
  }
}
