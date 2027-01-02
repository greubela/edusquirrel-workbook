package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.vm.conversion.{LanguageMark, LanguageProfile}

/** The workbook's icons, each an SVG file in `resources/icons/`. A single-colour icon is drawn as a CSS mask in the
  * current text colour, so it follows the theme and the control's state; the signs of warnings and errors have the one
  * colour of their `sign` everywhere, a `logo` keeps its own colours. All are
  * sized by `.ui-icon` and hidden from assistive technology, which reads the control's label instead.
  */
enum UiIcon(val file: String, val logo: Boolean = false, val sign: Boolean = false) {
  // Actions
  case Run extends UiIcon("run")
  /** Runs a main method: a green flag, kept green like Snap's. */
  case Flag extends UiIcon("flag", logo = true)
  case Stop extends UiIcon("stop")
  case Pause extends UiIcon("pause")
  /** A bug: debugging a program. */
  case Debug extends UiIcon("debug")
  /** An object card with a pointer: working with a program's objects. */
  case Live extends UiIcon("live")
  case Download extends UiIcon("download")
  /** Imports a program into the answer. */
  case Upload extends UiIcon("upload")
  /** Copies a link, such as the one to a single exercise. */
  case Link extends UiIcon("link")
  /** An action confirmed on its button, such as a copy ([[ConfirmingButton]]). */
  case Copied extends UiIcon("copied")
  /** Copies an answer to the clipboard. */
  case Copy extends UiIcon("copy")
  /** Pastes an answer from the clipboard. */
  case Paste extends UiIcon("paste")
  case Edit extends UiIcon("edit")
  case Open extends UiIcon("open")
  case Chevron extends UiIcon("chevron")
  // An answer's history: back to the previous written answer, forward to the next, to the latest
  case HistoryBack extends UiIcon("history-back")
  case HistoryForward extends UiIcon("history-forward")
  case HistoryLatest extends UiIcon("history-latest")
  case History extends UiIcon("history")
  // Workbook navigation
  case Outline extends UiIcon("outline")
  case NextTask extends UiIcon("next-task")
  /** The previous or the following task in reading order. */
  case ArrowUp extends UiIcon("arrow-up")
  case ArrowDown extends UiIcon("arrow-down")
  // Side panel
  /** A task's instruction, the first tab beside its editor. */
  case Instruction extends UiIcon("instruction")
  case Task extends UiIcon("task")
  case Settings extends UiIcon("settings")
  /** The console: its tab, and a line of code that writes to it or reads from it. */
  case Console extends UiIcon("console")
  // Languages and editing modes
  case Java extends UiIcon("java")
  case Python extends UiIcon("python", logo = true)
  case Snap extends UiIcon("snap", logo = true)
  case Blocks extends UiIcon("blocks")
  case Function extends UiIcon("function")
  case Classes extends UiIcon("classes")
  /** An empty UML class: the class diagram. */
  case ClassDiagram extends UiIcon("class-diagram")
  case Source extends UiIcon("source")
  /** A magnifier with a plus: shows something enlarged, such as a matching task's drawing, or examines it, such as
    * testing a network.
    */
  case Zoom extends UiIcon("zoom")
  /** A picture, such as the workbook editor's image template. */
  case Image extends UiIcon("image")
  /** Four corners around a centre: a board back in its initial view, undoing zooming and panning. */
  case ResetView extends UiIcon("reset-view")
  /** Back to the start: the exercise's default code. */
  case Reset extends UiIcon("reset")
  /** A turning arrow around a function sign: one function back to the exercise's template. */
  case ResetFunction extends UiIcon("reset-function")
  /** A check mark: a structure editor has nothing left to commit. */
  case Commit extends UiIcon("commit")
  /** An arrow into a tray: a structure editor's drafts are ready to commit. */
  case Save extends UiIcon("save")
  /** An hourglass: what committing writes is still being analysed. */
  case Analysing extends UiIcon("analysing")
  // Notes
  /** A triangle, as a warning sign on a road: something changes, such as the program when switching to a language tab. */
  case Warning extends UiIcon("warning", sign = true)
  /** An octagon, as a stop sign: something is wrong or refused, such as code that cannot be converted. */
  case Error extends UiIcon("error", sign = true)
  /** Information that is no warning, such as the shared built-ins a line's code means. */
  case Info extends UiIcon("info")
  /** A turtle: a line of code calls a turtle command. */
  case Turtle extends UiIcon("turtle")
  /** A robot: a line of code calls a robot command. */
  case Robot extends UiIcon("robot")
  /** A question mark in a circle: asks for help, such as the chat scaffolder. */
  case Help extends UiIcon("help")
  /** A 3×3 grid with arrows from its centre to the four or the eight cells around it: the evacuation grid's
    * neighbourhoods.
    */
  case NeighboursFour extends UiIcon("neighbours-four")
  case NeighboursEight extends UiIcon("neighbours-eight")
  /** A pencil: a text field holds a draft not yet committed. */
  case Uncommitted extends UiIcon("uncommitted")
  /** Closes what is shown, such as the fullscreen overlay. */
  case Close extends UiIcon("close")
  /** Shows the workbook's section graph. */
  case SectionGraph extends UiIcon("section-graph")
  // A step navigator: the first, previous, next and last step
  case StepFirst extends UiIcon("step-first")
  case StepPrevious extends UiIcon("step-previous")
  case StepNext extends UiIcon("step-next")
  case StepLast extends UiIcon("step-last")
  // An answer's synchronization (a cloud): all saved, some, failed, off
  case SyncDone extends UiIcon("sync-done")
  case SyncPartial extends UiIcon("sync-partial")
  case SyncFailed extends UiIcon("sync-failed")
  case SyncOff extends UiIcon("sync-off")
  // An answer's grading (a hand): thumbs up, thumbs down, partly, running, failed to test, not requested (a question mark)
  case GradingCorrect extends UiIcon("grading-correct")
  case GradingIncorrect extends UiIcon("grading-incorrect")
  case GradingPartial extends UiIcon("grading-partial")
  case GradingPending extends UiIcon("grading-pending")
  case GradingError extends UiIcon("grading-error")
  case GradingUnrequested extends UiIcon("grading-unrequested")
  // An answer's hint (a bulb): not requested, ready, failed, being written
  case ScaffoldingNone extends UiIcon("scaffolding-none")
  case ScaffoldingReady extends UiIcon("scaffolding-ready")
  case ScaffoldingError extends UiIcon("scaffolding-error")
  case ScaffoldingPending extends UiIcon("scaffolding-pending")
  // Feedback panels: a result's status and the panel's actions
  case FeedbackPassed extends UiIcon("feedback-passed")
  case FeedbackPartial extends UiIcon("feedback-partial")
  case FeedbackFailed extends UiIcon("feedback-failed")
  case FeedbackPending extends UiIcon("feedback-pending")
  case FeedbackNotRun extends UiIcon("feedback-not-run")
  case FeedbackCheck extends UiIcon("feedback-check")
  case FeedbackHint extends UiIcon("feedback-hint")
  case FeedbackHidden extends UiIcon("feedback-hidden")
  case FeedbackGrading extends UiIcon("feedback-grading")
  // An account's status (AccountPage); an offline account shows SyncOff
  /** An open padlock: the account's login expired. */
  case AccountLoggedOut extends UiIcon("account-logged-out")
  /** A letter: registered, the mail address not yet confirmed. */
  case AccountRegistered extends UiIcon("account-registered")
  /** A rosette with a check mark: the mail address is confirmed. */
  case AccountVerified extends UiIcon("account-verified")
  /** A mortarboard: confirmed as a teacher. */
  case AccountTeacher extends UiIcon("account-teacher")
  // A chat message's author without an abbreviation
  case Avatar extends UiIcon("avatar")
  // The language picker's flags
  case FlagGerman extends UiIcon("flag-de", logo = true)
  case FlagEnglish extends UiIcon("flag-en", logo = true)
  case FlagSpanish extends UiIcon("flag-es", logo = true)
  case FlagDanish extends UiIcon("flag-dk", logo = true)
  case FlagRussian extends UiIcon("flag-ru", logo = true)
  case FlagUkrainian extends UiIcon("flag-uk", logo = true)
  case FlagTurkish extends UiIcon("flag-tr", logo = true)
  case FlagFrench extends UiIcon("flag-fr", logo = true)

  /** The icon's file, served with the workbook. */
  def url: String = FetchFromRemote.resourceUrl(s"icons/$file.svg")

  /** A new element showing the icon. */
  def element: HtmlElement = span(cls := "ui-icon", cls("ui-icon--logo") := logo, Option.when(sign)(cls := s"ui-icon--$file"), aria.hidden := true,
    styleAttr := s"--icon: url(\"$url\")")
}

object UiIcon {
  /** The icon of `language`'s mark ([[LanguageProfile.mark]]). */
  def of(language: ProgrammingLanguage): UiIcon = LanguageProfile.mark(language) match {
    case LanguageMark.Java => Java
    case LanguageMark.Python => Python
    case LanguageMark.Snap => Snap
    case LanguageMark.Blocks => Blocks
    case LanguageMark.Source => Source
  }
}
