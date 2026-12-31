package it.evadid.homepage.webElements.workbookEditor

import it.evadid.workbook.abstractions.{ElementId, WorkbookId}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookContentLabel
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.syncDestination.LocalIndexedDbStorageSyncHandler
import it.evadid.workbook.authoring.*
import it.evadid.workbook.content.DigitalWorkbookCatalog
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}

import java.time.Instant
import scala.concurrent.ExecutionContext
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Failure, Success}

/** The workbook editor's state: the draft with its undo history, the tab, section and element being edited, and the
  * open template dialog. Every change of the draft is a [[WorkbookEdits]] transition through [[edit]]; a refused one
  * leaves the draft as it was and shows its reason. The draft drives the page: its workbook is the page's loaded
  * workbook (the preview renders it with a controller that saves nowhere, as nobody signs in here), its texts are shown
  * unsaved, and it is kept in the browser.
  */
final class WorkbookEditorState(fullInfo: FullInfo) {
  private val logger = fullInfo.loggerSystemInfo.contentControlLogger

  val history: Var[DraftHistory] = Var(DraftHistory(WorkbookDraft.create(WorkbookEditorState.NewWorkbookId)))
  val draft: Signal[WorkbookDraft] = history.signal.map(_.present)

  val tab: Var[WorkbookEditorState.Tab] = Var(WorkbookEditorState.Tab.Workbook)
  private val chosenSection: Var[Option[ElementId]] = Var(None)
  /** The element whose settings are shown; `None` shows the section's. */
  val selection: Var[Option[ElementId]] = Var(None)
  /** Where the open template dialog adds its element. */
  val dialog: Var[Option[InsertionSlot]] = Var(None)
  /** Why the last change was refused or a file opened only in part, until the next change succeeds. */
  val problem: Var[Option[WorkbookEditProblem]] = Var(None)

  /** The section being edited: the chosen one while it exists, else the first. */
  val section: Signal[Option[WorkbookSection]] = draft.combineWith(chosenSection.signal).map((current, chosen) =>
    chosen.flatMap(id => current.workbook.sections.find(_.elementId == id)).orElse(current.workbook.sections.headOption))

  def chooseSection(id: ElementId): Unit = {
    chosenSection.set(Some(id))
    selection.set(None)
  }

  def editSection(id: ElementId): Unit = {
    chooseSection(id)
    tab.set(WorkbookEditorState.Tab.Section)
  }

  private def present: WorkbookDraft = history.now().present

  /** Applies `change` to the draft, or shows why it is refused. */
  def edit(change: WorkbookDraft => Either[WorkbookEditProblem, WorkbookDraft]): Unit = editWith(change(_).map(_ -> ()))

  /** [[edit]] with what the change says about itself besides the draft (the texts it added), none where it is refused. */
  def editWith[A](change: WorkbookDraft => Either[WorkbookEditProblem, (WorkbookDraft, A)]): Option[A] = change(present) match {
    case Right((next, result)) =>
      problem.set(None)
      history.update(_.record(next))
      Some(result)
    case Left(reason) =>
      problem.set(Some(reason))
      None
  }

  /** A change that cannot be refused, such as a text. */
  def change(update: WorkbookDraft => WorkbookDraft): Unit = edit(current => Right(update(current)))

  def undo(): Unit = history.update(_.undo)

  def redo(): Unit = history.update(_.redo)

  /** Adds an element from `template` at `slot` and selects it. */
  def insert(slot: InsertionSlot, template: ElementTemplate): Unit = WorkbookEdits.insert(present, slot, template) match {
    case Right((next, id)) =>
      problem.set(None)
      history.update(_.record(next))
      selection.set(Some(id))
      dialog.set(None)
    case Left(reason) => problem.set(Some(reason))
  }

  def addSection(): Unit = WorkbookEdits.addSection(present, present.workbook.sections.size) match {
    case Right((next, id)) =>
      history.update(_.record(next))
      chooseSection(id)
    case Left(reason) => problem.set(Some(reason))
  }

  /** Renames element `oldId`, keeping it selected or chosen. */
  def rename(oldId: ElementId, newId: String): Unit = WorkbookEdits.rename(present, oldId, newId) match {
    case Right(next) =>
      problem.set(None)
      history.update(_.record(next))
      if selection.now().contains(oldId) then selection.set(Some(ElementId(newId.trim)))
      if chosenSection.now().contains(oldId) then chosenSection.set(Some(ElementId(newId.trim)))
    case Left(reason) => problem.set(Some(reason))
  }

  def remove(id: ElementId): Unit = {
    edit(WorkbookEdits.remove(_, id))
    if selection.now().contains(id) then selection.set(None)
  }

  private def replace(next: WorkbookDraft): Unit = {
    history.set(DraftHistory(next))
    chosenSection.set(None)
    selection.set(None)
    problem.set(next.unreadableNote)
  }

  /** Starts a new, empty workbook (the current one can be undone only by opening it again). */
  def startNew(): Unit = replace(WorkbookDraft.create(WorkbookEditorState.NewWorkbookId))

  /** Opens a downloaded archive or a bare `.evaworkbook` file. */
  def open(file: LoadedFile): Unit = WorkbookArchive.read(file.data).onComplete {
    case Success(Right(opened)) => replace(opened)
    case Success(Left(reason)) => problem.set(Some(reason))
    case Failure(error) => problem.set(Some(WorkbookEditProblem.failed(error)))
  }

  /** The catalogue's own workbooks, which can be opened as a copy. */
  val catalogue: Seq[DigitalWorkbookCatalog.Entry] = DigitalWorkbookCatalog.entries.filter(_.native.nonEmpty)

  /** Opens a copy of the catalogue workbook of `entry`, with its loaded texts. */
  def openCopy(entry: DigitalWorkbookCatalog.Entry): Unit = entry.native.foreach { factory =>
    scala.util.Try(factory().createWorkbook) match {
      case Success(workbook) => replace(WorkbookDraft.of(workbook, fullInfo.homepageInfoNow().languageMapStore.parsedTriples))
      case Failure(error) => problem.set(Some(WorkbookEditProblem.failed(error)))
    }
  }

  /** Offers the draft as a ZIP: its `.evaworkbook` file and its language maps. */
  def download(): Unit = {
    val name = InfoUtil.downloadName("workbook " + present.workbook.elementId) + ".zip"
    WorkbookArchive.write(present, Instant.now()).fold(
      failure => problem.set(Some(WorkbookEditProblem.Failed(failure.message))),
      archive => fullInfo.contentControl.downloadToDisc.downloadFile(name, archive, "application/zip"))
  }

  // ---- what the draft drives

  private val stored = LocalIndexedDbStorageSyncHandler(LocalIndexedDbStorageSyncHandler.instanceForCaching)
    .withSyncLogger(fullInfo.loggerSystemInfo.syncControlLogger)
    .forSpecificType[String, WorkbookDraft]
    .forSpecificKey(WorkbookEditorState.StoredDraftKey)

  /** Starts following the draft: the preview's workbook, its texts and the stored copy. Restores a stored draft first,
    * so that a reload loses nothing.
    */
  def start(owner: Owner): Unit = {
    stored.readValue.onComplete {
      case Success(saved) if saved != null => replace(saved)
      case Success(_) | Failure(_: NoSuchElementException) => ()
      // A stored draft that cannot be read any more is reported, not dropped silently.
      case Failure(error) => problem.set(Some(WorkbookEditProblem.failed(error)))
    }
    draft.map(_.workbook).distinct.foreach(workbook =>
      fullInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(None), Map()))))(using owner)
    draft.map(current => current.textGroup -> current.texts).distinct.foreach((group, texts) =>
      fullInfo.contentControl.languageStorage.showUnsavedGroup(group, texts))(using owner)
    draft.changes.debounce(WorkbookEditorState.StoreDelayMs).foreach(current =>
      stored.storeValue(current).failed.foreach(error => logger.logExceptionWarn("Could not keep the workbook draft", error)))(using owner)
  }
}

object WorkbookEditorState {
  enum Tab {
    case Workbook, Section
  }

  val NewWorkbookId: WorkbookId = WorkbookId("my-workbook")
  private val StoredDraftKey = "workbookEditorDraft"
  private val StoreDelayMs = 500

  /** The editor's own labels (`resources/languageMaps/eva/workbookEditor`); templates and settings name theirs as
    * `Template-<key>`, `Template-<key>Info`, `Field-<key>`, `Field-<key>NotText` and `Field-<key>Warning`.
    */
  object Labels {
    def apply(key: String): LanguageMapContentId = WorkbookContentLabel.WorkbookEditor(key)

    def template(template: ElementTemplate): LanguageMapContentId = apply(s"Template-${template.key}")

    def templateInfo(template: ElementTemplate): LanguageMapContentId = apply(s"Template-${template.key}Info")

    def field(field: AuthoringField): LanguageMapContentId = apply(s"Field-${field.key}")

    /** Why a field's value cannot be edited here (`Field-<key>NotText`). */
    def fieldNotText(field: AuthoringField): LanguageMapContentId = apply(s"Field-${field.key}NotText")

    /** What changing a flag drops (`Field-<key>Warning`, [[AuthoringField.Flag]]). */
    def fieldWarning(field: AuthoringField): LanguageMapContentId = apply(s"Field-${field.key}Warning")
  }
}
