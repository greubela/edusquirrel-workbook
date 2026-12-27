package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The parts of the workbook chrome that have labels. Their labels are entries `<component>-<key>` of the `basic`
  * language map, e.g. `basic/JumpRail-ToNextOpen`; interaction editors have theirs in [[InteractionEditorLabel]].
  */
enum WorkbookLabel {
  case WorkbookNavigation, JumpRail, UserMenu, ContentDisplay
  /** The feedback panel below an exercise and beside an editor, with its grading and hint status texts. */
  case FeedbackPanel, GradingStatus, ScaffoldingStatus, FeedbackFailure
  /** The status icons and the attempt counter of an interaction. */
  case GradingIcon, SyncIcon, InteractionInfo
  /** The flags choosing the human language. */
  case LanguageFlags
  /** An exercise selection's goal line and cards. */
  case ExerciseSelection
  /** The user's settings page. */
  case Settings

  /** This component's label `key`. */
  def apply(key: String): LanguageMapContentId = LanguageMapContentId(WorkbookLabel.languageMapId, s"$this-$key")
}

object WorkbookLabel {
  val languageMapId = "basic"
}
