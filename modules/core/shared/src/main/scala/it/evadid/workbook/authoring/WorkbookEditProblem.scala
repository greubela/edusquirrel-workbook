package it.evadid.workbook.authoring

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages
import it.evadid.workbook.abstractions.ElementId

/** Why the workbook editor refuses a change, cannot open a file or opens it only in part ([[WorkbookEdits]],
  * [[AuthoringField]], [[WorkbookArchive]]). Its [[text]] is the entry `Message-WorkbookEdit-<case>`, named literally
  * ([[Messages]]); only [[Failed]] carries a technical failure, untranslated.
  */
enum WorkbookEditProblem {
  /** An element id with other characters than letters, digits, `-`, `_` and `.`. */
  case InvalidId
  /** The id names another element of the workbook already (answers are stored by element id). */
  case IdTaken(id: ElementId)
  /** A workbook offers at least one human language. */
  case NoHumanLanguage
  /** An exercise offers at least one programming language. */
  case NoProgrammingLanguage
  /** A choice offers at least one option. */
  case NoOption
  /** A graded choice has a right option. */
  case NoCorrectOption
  /** A graded single choice has only one right option. */
  case SeveralCorrectOptions
  case NoElement(id: ElementId)
  /** The template may not be added to the slot's parent ([[ElementTemplate.allowedIn]]). */
  case NotAllowedHere
  /** The children of `id` cannot be replaced ([[WorkbookStructure.withChildren]]). */
  case FixedChildren(id: ElementId)
  /** An archive without a workbook file ([[WorkbookArchive.Extension]]). */
  case NoWorkbookFile
  /** The file `path` of an archive is no workbook; `detail` is the reader's message. */
  case UnreadableFile(path: String, detail: String)
  /** The bytes are no archive that can be read; `detail` is the reader's message. */
  case UnreadableArchive(detail: String)
  /** An opened workbook keeps elements it cannot read unchanged ([[WorkbookDraft.unreadableNote]]). */
  case UnreadableElements(ids: Seq[ElementId])
  /** A technical failure in English words: a thrown error (a workbook whose construction or saving throws) or a broken
    * invariant of the editor's own transitions.
    */
  case Failed(detail: String)

  def text: MessageText = this match {
    case InvalidId => Messages("WorkbookEdit-InvalidId")
    case IdTaken(id) => Messages("WorkbookEdit-IdTaken", Messages.code(id.text))
    case NoHumanLanguage => Messages("WorkbookEdit-NoHumanLanguage")
    case NoProgrammingLanguage => Messages("WorkbookEdit-NoProgrammingLanguage")
    case NoOption => Messages("WorkbookEdit-NoOption")
    case NoCorrectOption => Messages("WorkbookEdit-NoCorrectOption")
    case SeveralCorrectOptions => Messages("WorkbookEdit-SeveralCorrectOptions")
    case NoElement(id) => Messages("WorkbookEdit-NoElement", Messages.code(id.text))
    case NotAllowedHere => Messages("WorkbookEdit-NotAllowedHere")
    case FixedChildren(id) => Messages("WorkbookEdit-FixedChildren", Messages.code(id.text))
    case NoWorkbookFile => Messages("WorkbookEdit-NoWorkbookFile", Messages.code(WorkbookArchive.Extension))
    case UnreadableFile(path, detail) => Messages("WorkbookEdit-UnreadableFile", Messages.code(path), Messages.code(detail))
    case UnreadableArchive(detail) => Messages("WorkbookEdit-UnreadableArchive", Messages.code(detail))
    case UnreadableElements(ids) =>
      Messages("WorkbookEdit-UnreadableElements", Messages.number(ids.size), Messages.code(ids.map(_.text).mkString(", ")))
    case Failed(detail) => MessageText.Untranslated(detail)
  }
}

object WorkbookEditProblem {
  /** A thrown error's message, its type where it has none. */
  def detail(error: Throwable): String = Option(error.getMessage).getOrElse(error.toString)

  /** A thrown error as a [[Failed]] problem. */
  def failed(error: Throwable): WorkbookEditProblem = Failed(detail(error))
}
