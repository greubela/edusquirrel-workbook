package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.{CommitPreview, EvaCommitControls}
import it.evadid.homepage.webElements.editor.commits.DraftCommits
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.editing.commits.ProgramCommits
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.Normalization
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The commits of a [[CodeComponentEditor]]'s drafts ([[ProgramCommits]]) into the central `answer`, independent of its
  * views: automatically `commitDelay` after the drafts last changed, for what reads completely (as typed: what reading it
  * changes matters only where the program is converted or run, which warn of it), and forced ([[forceCommit]]), up to unreadable statements, on Ctrl+S
  * (and before formatting on Ctrl+Shift+I, [[format]]), the commit button, `commitRequests` (running,
  * grading, switching languages), hiding the page and unmounting. A commit is written as `answer` (MAJOR) when no drafts
  * are left, else as `partialAnswer` (MINOR), and only while the answer is still the one the drafts were made on; an
  * outside change of the answer rebases the drafts. An opened Python answer is written once in definition order as
  * `temporaryAnswer` where that changes it ([[definitionOrder]]), only with one.
  *
  * While committing would switch what the editor shows (`switchesView`, e.g. a function's draft that now holds another
  * declaration widens Function Mode to Class Mode), no automatic commit is written: the user commits explicitly, and the
  * commit button warns ([[Status.SwitchesView]]), as the preview says ([[CommitPreview.switchesView]]).
  *
  * How committing behaves is one [[CommitPreview]] ([[commitPreview]]): the automatic commits, the commit button
  * ([[status]]) and Eva ([[EvaCommitControls]]) read it. Its [[binders]] bind the commits to the editor's element.
  *
  * With a `central` answer, drafts a forced commit leaves on hiding the page or unmounting are kept as a TEMPORARY
  * pseudo answer of the editor's state ([[PseudoProgrammingState.of]]), from which the editor opens again; an explicit
  * save (Ctrl+S, the commit button) of a pseudo answer writes its conversion.
  *
  * Once everything is committed, a `normalization` of the answer (reading it into the shared tree and writing it again
  * changes it, [[it.evadid.vm.conversion.Normalization]]) turns the commit button into [[Status.Normalize]]: it writes
  * the normalized answer ([[normalize]]), while the answer is still the one normalized.
  */
final class CodeComponentCommits(
    state: Var[CodeComponentEditorState],
    answer: Var[ProgrammingStateTextBased],
    partialAnswer: Option[Var[ProgrammingStateTextBased]],
    temporaryAnswer: Option[Var[ProgrammingStateTextBased]],
    commitRequests: EventStream[Unit],
    commitDelay: Int,
    switchesView: Signal[Boolean],
    central: Option[CodeComponentEditor.Central] = None,
    normalization: Signal[Option[(ProgrammingState, Normalization)]] = Val(None),
    normalized: (ProgrammingState, Normalization) => Unit = (_, _) => ()
) extends EvaCommitControls {

  import CodeComponentCommits.*

  private val drafted = state.signal.map(Drafted.of).distinct

  /** Writes `commit` of `from`'s drafts while the committed program, the drafts and the answer are still those it was
    * computed from (what the editor shows may have changed): MAJOR when no drafts are left, else MINOR. A stale commit
    * (newer drafts, an outside change) is dropped.
    */
  private def write(from: CodeComponentEditorState, commit: ProgramCommits.Commit): Unit = {
    val current = state.now()
    if current.fullProgram == from.fullProgram && current.focus == from.focus && current.uncommittedChanges == from.uncommittedChanges &&
      answer.now() == from.fullProgram && (commit.program != from.focused || commit.drafts != from.uncommittedChanges) then
      update(from, current.committed(commit))
  }

  /** Sets the editor's state `next` and writes its program when it changed `from`'s: MAJOR when no drafts are left,
    * else, or when `minor`, MINOR.
    */
  private def update(from: CodeComponentEditorState, next: CodeComponentEditorState, minor: Boolean = false): Unit = {
    state.set(next)
    if next.fullProgram != from.fullProgram then
      (if minor || next.pending then partialAnswer.getOrElse(answer) else answer).set(next.fullProgram)
  }

  /** `change` of the editor's state once its drafts are committed as a forced commit commits them (while the answer is
    * the one they were made on), written as [[update]] writes it; the state it sets.
    */
  private def settled(change: CodeComponentEditorState => CodeComponentEditorState, minor: Boolean = false): CodeComponentEditorState = {
    val from = state.now()
    val committed = if from.uncommittedChanges.isEmpty || answer.now() != from.fullProgram then from else from.committed(from.forcedCommit)
    val next = change(committed)
    if next != from then update(from, next, minor)
    next
  }

  /** Resets the function of the diagram's entry `key` to `template`'s once the drafts are committed
    * ([[CodeComponentEditorState.withTemplateFunction]]), written as a MINOR change of the answer: a step of its history,
    * unlike resetting the whole answer to the exercise's start.
    */
  def resetFunction(template: ProgrammingStateTextBased, key: UmlEntityKey): Unit =
    settled(_.withTemplateFunction(template, key), minor = true)

  /** Edits the module `module` (its drafts committed first; one left uncommitted keeps the editor on its module): the
    * state it then has.
    */
  def focusOn(module: ModuleId): CodeComponentEditorState =
    if state.now().focus == module then state.now() else settled(_.focusedOn(module))

  /** Adds the module of the class `className` with the text `text` and edits it, once the drafts are committed
    * ([[CodeComponentEditorState.withModule]]), written as a change of the answer; whether it was added.
    */
  def addModule(className: String, text: String): Boolean = {
    val before = state.now().fullProgram.modules.size
    settled(_.withModule(className, text)).fullProgram.modules.size > before
  }

  /** The opened answer in definition order where it changes ([[ProgrammingStateTextBased.inDefinitionOrder]]),
    * with the answer it was computed from: computed once per editor with a `temporaryAnswer`, in a Future, and written
    * once as it; none without one.
    */
  private val definitionOrder: EventStream[(ProgrammingStateTextBased, ProgrammingStateTextBased)] =
    temporaryAnswer.fold(EventStream.empty) { _ =>
      val opened = answer.now()
      EventStream.fromFuture(Future(opened.inDefinitionOrder.map(opened -> _)), emitOnce = true).collect { case Some(found) => found }
    }

  /** Commits every draft up to unreadable statements now ([[ProgramCommits.forced]]); impossible drafts stay. */
  def forceCommit(): Unit = {
    val from = state.now()
    if from.uncommittedChanges.nonEmpty then write(from, from.forcedCommit)
  }

  /** Forces a commit once the code editors have written what they still buffer (they write in a Future). */
  def forceCommitSoon(): Future[Unit] = Future.unit.flatMap(_ => Future(forceCommit()))

  /** An explicit save: a forced commit, then a pseudo answer still left is written as its conversion. */
  def save(): Future[Unit] = forceCommitSoon().map(_ => central.foreach(found => found.answer.now() match {
    case pseudo: PseudoProgrammingState => pseudo.converted.toOption.foreach(converted =>
      if found.answer.now() == pseudo then found.answer.set(converted.state))
    case _ => ()
  }))

  /** Formats what the editor shows once its drafts are committed as on Ctrl+S ([[CodeComponentEditorState.formatted]]),
    * computed in a Future and written as a change of the answer while the editor's state and the answer are still those
    * it was computed from; code that cannot be formatted (drafts left, unreadable code) stays as written.
    */
  def format(): Future[Unit] = forceCommitSoon().flatMap { _ =>
    val from = state.now()
    Future(from.formatted).map(_.toOption.foreach(next => if state.now() == from && answer.now() == from.fullProgram then update(from, next)))
  }

  /** Keeps the drafts a forced commit left as a TEMPORARY pseudo answer of the editor's state, while the central answer
    * is the program the editor shows (not a part of one of several languages).
    */
  private def keepDrafts(): Unit = central.foreach { found =>
    val current = state.now()
    if current.pending && found.answer.now() == current.fullProgram then
      found.temporary.foreach(_.set(PseudoProgrammingState.of(current)))
  }

  /** What a forced commit would write, computed in a Future, with the drafts it was computed from: the last result
    * stays while the next one is computed.
    */
  private val forced: Signal[ForcedCommit] =
    drafted.changes.flatMapSwitch { _ =>
      val from = state.now()
      EventStream.fromFuture(Future(ForcedCommit.of(from)))
    }.startWith(ForcedCommit.of(state.now()))

  /** How committing the current drafts behaves: whether they change the program, the last forced commit computed
    * (analysed once it is of the current drafts) and whether committing switches the view.
    */
  override val commitPreview: Signal[CommitPreview] =
    state.signal.map(current => (Drafted.of(current), current.pending)).distinct.combineWith(forced, switchesView).map {
      case (current, pending, analysed, switching) =>
        CommitPreview(pending, analysed.from == current, analysed.written, analysed.left, switching)
    }.distinct

  /** Whether the drafts change the committed program. */
  val pending: Signal[Boolean] = commitPreview.map(_.pending).distinct

  /** The normalization of the committed answer, while it is the one normalized. */
  val normalizable: Signal[Option[Normalization]] = normalization.combineWith(answer.signal)
    .map((found, current) => found.collect { case (from, normalized) if from == current => normalized }).distinct

  /** What the commit button says committing does ([[Status.of]]). */
  val status: Signal[Status] = commitPreview.combineWith(normalizable).map((preview, found) => Status.of(preview, found.nonEmpty)).distinct

  /** Writes `done`, the committed answer's normalization ([[normalizable]]), while the answer is still the one it
    * was taken for and nothing is drafted: a change of the answer, MAJOR as no drafts are left; then tells `normalized`
    * the answer it normalized and how, for the notices row.
    */
  def normalize(done: Normalization): Future[Unit] = {
    val from = answer.now()
    forceCommitSoon().map { _ =>
      if answer.now() == from && state.now().uncommittedChanges.isEmpty then {
        answer.set(done.state)
        normalized(from, done)
      }
    }
  }

  /** The automatic commits: a second after the drafts last changed, computed in a Future; a newer change drops it.
    * None is written while the preview forbids one ([[CommitPreview.automatic]]).
    */
  private val automaticCommits: EventStream[(CodeComponentEditorState, ProgramCommits.Commit)] =
    drafted.changes.filter(_.drafts.nonEmpty).debounce(commitDelay).flatMapSwitch { _ =>
      val from = state.now()
      EventStream.fromFuture(Future(from -> from.automaticCommit))
    }.withCurrentValueOf(commitPreview).collect { case (from, commit, preview) if preview.automatic => (from, commit) }

  /** When the drafts are committed ([[DraftCommits]]): unmounting commits, then releases the drafts once the code editors
    * have written what they buffer, unless the editor is mounted again.
    */
  private val draftCommits: DraftCommits[(CodeComponentEditorState, ProgramCommits.Commit)] = DraftCommits(
    automaticCommits, (from, commit) => write(from, commit), commitRequests, () => forceCommit(), () => save(),
    leaving => forceCommitSoon().foreach { _ =>
      keepDrafts()
      if leaving == DraftCommits.Leaving.Unmounted && !draftCommits.mounted then state.set(opened(answer, central))
    })

  /** The commits and the drafts' sync with the answer, bound to the editor's element. */
  val binders: Seq[Modifier[HtmlElement]] = draftCommits.binders ++ Seq(
    answer.signal --> (next => if next != state.now().fullProgram then state.update(_.rebasedOn(next))),
    definitionOrder --> ((from, ordered) => if answer.now() == from then temporaryAnswer.foreach(_.set(ordered))),
    onKeyDown.filter(CodeMirrorEditor.isFormatShortcut) --> { event => event.preventDefault(); format() })
}

object CodeComponentCommits {
  /** The editor's state when it is opened on `answer`: on the drafts a pseudo answer of its own state in `central`
    * holds ([[CodeComponentEditorState.opened]]), else nothing drafted.
    */
  def opened(answer: Var[ProgrammingStateTextBased], central: Option[CodeComponentEditor.Central]): CodeComponentEditorState =
    central.fold(CodeComponentEditorState.of(answer.now()))(found => CodeComponentEditorState.opened(found.answer.now(), answer.now()))

  /** The committed program, the focused module and its drafts, which commits are computed from. */
  private final case class Drafted(program: ProgrammingStateTextBased, focus: ModuleId, drafts: ProgramCommits.Drafts)

  private object Drafted {
    def of(state: CodeComponentEditorState): Drafted = Drafted(state.fullProgram, state.focus, state.uncommittedChanges)
  }

  /** What a forced commit of `from`'s drafts writes ([[ProgramCommits.forced]]): `commit` of its focused module and the
    * whole program `written`.
    */
  private final case class ForcedCommit(from: Drafted, commit: ProgramCommits.Commit, written: ProgrammingStateTextBased) {
    /** The definitions of the drafts it leaves that change the program (not only the whitespace around an owner),
      * computed with the commit.
      */
    val left: Seq[StructurePath] = commit.drafts.filter(draft => ProgramCommits.pending(commit.program, Map(draft))).keys.toSeq.sortBy(_.label)
  }

  private object ForcedCommit {
    def of(from: CodeComponentEditorState): ForcedCommit = {
      val commit = from.forcedCommit
      ForcedCommit(Drafted.of(from), commit, if from.uncommittedChanges.isEmpty then from.fullProgram else from.committed(commit).fullProgram)
    }
  }

  /** What committing the drafts does, as the commit button shows it with `label` and `icon`: the check mark only
    * while everything is committed.
    */

  /** Each status has an icon, which alone stands for it where the toolbar has no room for its label. */
  enum Status(val label: Key, val icon: UiIcon) {
    /** No draft changes the program: the button is disabled. */
    case Committed extends Status(Key.Committed, UiIcon.Commit)
    /** What the forced commit writes is still computed for the current drafts. */
    case Analysing extends Status(Key.CommitAnalysing, UiIcon.Analysing)
    /** Committing switches what the editor shows, so only an explicit commit does: the one change committing makes. */
    case SwitchesView extends Status(Key.CommitSwitchesView, UiIcon.Warning)
    /** The forced commit writes the drafts as typed, until the automatic commit does; it changes nothing, so it never
      * warns.
      */
    case Ready extends Status(Key.Commit, UiIcon.Save)
    /** Everything is committed, and reading the answer into the shared tree and writing it again changes it: the button
      * writes that ([[CodeComponentCommits.normalize]]).
      */
    case Normalize extends Status(Key.Normalize, UiIcon.Warning)
  }

  object Status {
    /** What committing does as `preview` says: nothing without drafts changing the program (normalizing it where that
      * changes it, `normalizable`); switching what the editor shows; else, once the forced commit is analysed for the
      * current drafts, writing them as typed.
      */
    def of(preview: CommitPreview, normalizable: Boolean = false): Status =
      if !preview.pending then (if normalizable then Normalize else Committed)
      else if preview.switchesView then SwitchesView
      else if !preview.analysed then Analysing
      else Ready
  }
}
