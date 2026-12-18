package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.util.browser.FetchFromRemote

/** The workbook's icons, each an SVG file in `resources/icons/`. A single-colour icon is drawn as a CSS mask in the
  * current text colour, so it follows the theme and the control's state; a `logo` keeps its own colours. Both are
  * sized by `.ui-icon` and hidden from assistive technology, which reads the control's label instead.
  */
enum UiIcon(val file: String, val logo: Boolean = false) {
  // Actions
  case Run extends UiIcon("run")
  /** Runs a main method: a green flag, kept green like Snap's. */
  case Flag extends UiIcon("flag", logo = true)
  case Stop extends UiIcon("stop")
  case Pause extends UiIcon("pause")
  /** A bug: debugging a program. */
  case Debug extends UiIcon("debug")
  case Download extends UiIcon("download")
  /** Imports a program into the answer. */
  case Upload extends UiIcon("upload")
  case Chevron extends UiIcon("chevron")
  // An answer's history: back to the previous written answer, forward to the next, to the latest
  case HistoryBack extends UiIcon("history-back")
  case HistoryForward extends UiIcon("history-forward")
  case HistoryLatest extends UiIcon("history-latest")
  // Workbook navigation
  case Outline extends UiIcon("outline")
  case NextTask extends UiIcon("next-task")
  /** The previous or the following task in reading order. */
  case ArrowUp extends UiIcon("arrow-up")
  case ArrowDown extends UiIcon("arrow-down")
  // Side panel
  case Task extends UiIcon("task")
  case Settings extends UiIcon("settings")
  case Console extends UiIcon("console")
  // Languages and editing modes
  case Java extends UiIcon("java")
  case Python extends UiIcon("python", logo = true)
  case Snap extends UiIcon("snap", logo = true)
  case JavaScript extends UiIcon("javascript")
  case Blocks extends UiIcon("blocks")
  case Function extends UiIcon("function")
  case Classes extends UiIcon("classes")
  /** An empty UML class: the class diagram. */
  case ClassDiagram extends UiIcon("class-diagram")
  case Source extends UiIcon("source")
  /** Previews of the side panel: the answer compared with the target, a step-by-step replay, the program's data. */
  case Compare extends UiIcon("compare")
  case Steps extends UiIcon("steps")
  case Data extends UiIcon("data")
  /** A magnifier with a plus: shows something enlarged, such as a matching task's drawing. */
  case Zoom extends UiIcon("zoom")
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
  /** Something changes, such as the program when switching to a language tab. */
  case Warning extends UiIcon("warning")
  /** Information that is no warning, such as the shared built-ins a line's code means. */
  case Info extends UiIcon("info")

  /** The icon's file, served with the workbook. */
  def url: String = FetchFromRemote.resourceUrl(s"icons/$file.svg")

  /** A new element showing the icon. */
  def element: HtmlElement = span(cls := (if logo then "ui-icon ui-icon--logo" else "ui-icon"), aria.hidden := true,
    styleAttr := s"--icon: url(\"$url\")")
}
