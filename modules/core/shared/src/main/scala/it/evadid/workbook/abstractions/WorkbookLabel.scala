package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.FailureCause

/** The parts of the workbook chrome that have labels. Their labels are entries `<component>-<key>` of the `basic`
  * language map, e.g. `basic/JumpRail-ToNextOpen`; interaction editors have theirs in [[InteractionEditorLabel]].
  */
enum WorkbookLabel {
  case WorkbookNavigation, JumpRail, UserMenu, ContentDisplay
  /** The feedback panel beside an editor, with its grading and hint status texts. */
  case FeedbackPanel, GradingStatus, ScaffoldingStatus, FeedbackFailure
  /** The rail beside an interaction and the rows it opens below it. */
  case InteractionRow
  /** A task's chat with the AI tutor ("KI fragen"). */
  case TaskChat
  /** What every copy to the clipboard says on its button. */
  case Clipboard
  /** The flags choosing the human language. */
  case LanguageFlags
  /** An exercise selection's goal line and cards. */
  case ExerciseSelection
  /** The user's settings page. */
  case Settings
  /** The user's account page: its status and the next step it offers. */
  case Account
  /** The note in place of an element that cannot be read ([[it.evadid.workbook.elements.display.UnreadableElement]]). */
  case UnreadableElement
  /** The levels a workbook offers ([[it.evadid.workbook.elements.structure.WorkbookLevel]]) and their choice. */
  case Levels
  /** Sharing a workbook's answers with a teacher ([[it.evadid.workbook.session.share.WorkbookShare]]). */
  case Share
  /** A teacher's overview of the answers their class shared for the open workbook. */
  case ClassOverview
  /** The study mode's questions after a task ([[it.evadid.workbook.elements.structure.TaskSurvey]]). */
  case StudyMode

  /** This component's label `key`. */
  def apply(key: String): LanguageMapContentId = LanguageMapContentId(WorkbookLabel.languageMapId, s"$this-$key")
}

object WorkbookLabel {
  val languageMapId = "basic"

  /** What the learner reads for a feedback that failed with `cause`, and whether trying again helps. */
  def failure(cause: FailureCause): LanguageMapContentId = cause match {
    case FailureCause.Unreachable => WorkbookLabel.FeedbackFailure("Unreachable")
    case FailureCause.TimedOut => WorkbookLabel.FeedbackFailure("TimedOut")
    case FailureCause.Unreadable => WorkbookLabel.FeedbackFailure("Unreadable")
    case FailureCause.Unavailable => WorkbookLabel.FeedbackFailure("Unavailable")
    case FailureCause.Internal => WorkbookLabel.FeedbackFailure("Internal")
  }
}
