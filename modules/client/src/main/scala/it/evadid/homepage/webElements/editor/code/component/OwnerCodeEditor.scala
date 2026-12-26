package it.evadid.homepage.webElements.editor.code.component

import com.raquo.airstream.core.Transaction
import com.raquo.airstream.ownership.Subscription
import com.raquo.laminar.api.L.*
import it.evadid.vm.uml.UmlEntityKey
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.codemirror.{CodeEditorClicks, CodeMirrorEditor, CodeMirrorFocusing}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.core.util.logging.Logger
import it.evadid.vm.conversion.layer.{FunctionDeclaration, SourceText, StructurePath}
import it.evadid.vm.conversion.views.CodeCompletion
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.naming.BeEntityName

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Edits the whole source of one owner of a structure editor's state (Java or Python, see [[OwnerSources]]): a class or
  * module code, chosen by its key, in the local Var `local`.
  *
  * Changes of `local` are written into `state` as the owner's source, so unfinished code stays in place; renaming a
  * class in its declaration renames its entry. Any other change of `state` refreshes `local` from the owner's source.
  * A draft holding code besides the owner's declaration (such as a second class) keeps the chosen owner until committed.
  * The `overlays` of the shown program are shown within the owner's source.
  *
  * Its code is focused on the function `focus` of the owner: the function shows as usual, every other line faint, and
  * the owner's other functions fold once the owner is shown focused ([[CodeMirrorFocusing.Focus]]). Unfolding a
  * function or placing the cursor in it moves the focus there ([[focusMoves]]).
  */
final class OwnerCodeEditor(
    logger: Logger,
    val state: Var[CodeComponentEditorState],
    loadingLabel: Signal[String],
    editorConfig: Var[CodeMirrorEditorConfig] = Var(CodeMirrorEditorConfig.Default),
    overlays: ProgramOverlays = ProgramOverlays.none,
    focus: Signal[Option[UmlEntityKey]] = Val(None),
    typingPause: Int = CodeMirrorEditor.typingWriteDelayMillis
)(using sources: OwnerSources) extends HtmlAppElement with CodeEditorClicks {

  import OwnerCodeEditor.Shown

  private val shown: Var[Option[Shown]] = Var(None)

  /** The owner's text shown in the editor. */
  val local: Var[String] = Var("")

  /** The chosen owner; `None` until one is chosen. */
  val target: Signal[Option[BeEntityName]] = shown.signal.map(_.map(_.chosen)).distinct

  /** Whether the chosen owner was found in the answer. */
  val located: Signal[Boolean] = shown.signal.map(_.exists(_.at.nonEmpty)).distinct

  /** The owner's text with the answer it was found in, so that readers never pair it with another answer. */
  private val shownText: Signal[Option[(OwnerText, CodeComponentEditorState)]] =
    shown.signal.map(_.flatMap(current => current.at.map(_ -> current.source))).distinct

  /** A cursor offset in the editor text, placed once the native editor exists. */
  private val caret = Var(Option.empty[Int])

  /** Edits the owner `owner` from now on. */
  def select(owner: BeEntityName): Unit = refresh(state.now(), Shown(owner, None, state.now()))

  def clear(): Unit = {
    shown.set(None)
    local.set("")
  }

  /** Whether the owner's `stored` text is what the editor's `draft` writes: the draft, or how it reads when typed
    * ([[OwnerSources.asTyped]]).
    */
  private def showsDraft(stored: String, draft: String): Boolean = stored == draft || stored == sources.asTyped(draft)

  /** Keeps the owner while its text is unchanged; otherwise finds it again and shows its current text. */
  private def refresh(source: CodeComponentEditorState, current: Shown): Unit =
    if !current.at.flatMap(_.text(source)).exists(showsDraft(_, local.now())) then {
      val at = Option.when(sources.source(source, current.chosen).nonEmpty)(OwnerText(current.chosen))
      shown.set(Some(Shown(current.chosen, at, source)))
      // Equal text is not set again: the editor would replace its document and lose keystrokes not yet written.
      at.flatMap(_.text(source)).filter(_ != local.now()).foreach(local.set)
    }

  /** Whether `text`, the owner's source, holds code beyond its own declaration (such as a second class); not while its
    * brackets, strings or comments are open, as the declarations' extent is then still being typed.
    */
  private def holdsMore(text: String, owner: BeEntityName): Boolean = {
    val declared = sources.declaration(owner, text)
    sources.balanced(text) && declared.nonEmpty && !sources.onlyTriviaAround(text, 0, text.length, declared)
  }

  /** Writes the draft into the answer and follows the owner it is then stored under. */
  private def write(draft: String): Unit =
    for {
      current <- shown.now()
      at <- current.at
      stored <- at.text(state.now())
      if draft == local.now() && stored != draft
      (next, nextAt) <- at.replace(state.now(), draft)
    } {
      // A draft holding more keeps the chosen owner, so all of it stays visible.
      val chosen = if holdsMore(draft, nextAt.owner) then current.chosen else nextAt.owner
      shown.set(Some(Shown(chosen, Some(nextAt), next)))
      state.set(next)
      nextAt.text(next).filter(text => !showsDraft(text, draft)).foreach(local.set)
    }

  /** The names offered at `offset` of the editor's text `draft` ([[CodeComponentEditorState.completions]]), read with
    * the draft written as [[write]] writes it.
    */
  def completions(draft: String, offset: Int): Future[Seq[CodeCompletion]] = Future {
    (for {
      current <- shown.now()
      at <- current.at
      (next, nextAt) <- at.replace(state.now(), draft)
      printed <- nextAt.printedOffset(next, offset)
    } yield next.completions(printed)).getOrElse(Vector.empty)
  }

  /** The overlay `printed` of the shown program within the owner's source, as `local` places each part of it there. */
  private def inOwner[A, B](printed: Signal[A])(local: (CodeComponentEditorState, OwnerText, A) => Seq[B]): Signal[Seq[B]] =
    state.signal.combineWith(shown.signal, printed)
      .map((source, current, all) => current.flatMap(_.at).toSeq.flatMap(local(source, _, all)))

  private def localized(printed: Signal[Seq[CodeMirrorEditor.Diagnostic]]): Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    inOwner(printed)((source, at, all) => all.flatMap(at.localize(source, _)))

  /** The shown owner, the text the editor shows of it and its functions there with their entries. */
  private val shownFunctions: Signal[Option[(BeEntityName, String, Seq[(UmlEntityKey, FunctionDeclaration)])]] =
    shownText.combineWith(local.signal).map((found, text) => found.map((at, source) => (at.owner, text, source.functionsOf(at.owner, text))))
      .distinct

  /** The focus on the function `focus` of the shown owner, the other functions folded around it. */
  private val focusing: Signal[Option[CodeMirrorFocusing.Focus]] =
    shownFunctions.combineWith(focus).map((found, key) => found.map { (owner, text, functions) =>
      val focused = key.flatMap(target => functions.find(_._1 == target))
      CodeMirrorFocusing.Focus(text, owner.spelling(), focused.map(_._1.toString),
        focused.map((_, function) => OwnerCodeEditor.extent(text, function)),
        if focused.isEmpty then Nil else functions.filterNot(focused.contains).map((_, function) => OwnerCodeEditor.extent(text, function)))
    }).distinct

  private val editor: CodeMirrorEditor = CodeMirrorEditor(CodeMirrorEditor.Content.Edited(local, loadingLabel, editorConfig), sources.language,
    typingPause = typingPause, caret = caret, dependencies = state.signal.map(_.availableDependencies).distinct,
    diagnostics = localized(overlays.diagnostics),
    firstLineNumber = state.signal.combineWith(shown.signal)
      .map((source, current) => current.flatMap(_.at).fold(1)(_.firstLineNumber(source))).distinct,
    changeMarks = inOwner(overlays.changes)((source, at, changes) => at.changeMarks(source, changes)),
    lockedRanges = inOwner(overlays.locked)((source, at, locked) => at.lockedRanges(source, locked)),
    lineNotes = localized(overlays.lineNotes),
    runFlags = inOwner(overlays.runFlags)((source, at, all) => all.flatMap(flag =>
      at.localize(source, CodeMirrorEditor.Diagnostic(flag.line)).map(local => flag.copy(line = local.line)))),
    definitions = overlays.definitions, completions = Some(completions), focusing = focusing)

  override def mainRuns: EventStream[StructurePath] = editor.mainRuns

  override def definitionClicks: EventStream[String] = editor.definitionClicks

  /** The functions of the shown owner the reader moves the focus to, by unfolding them or placing the cursor in them. */
  val focusMoves: EventStream[UmlEntityKey] = editor.focusMoves.withCurrentValueOf(shownFunctions).collect {
    case (offset, doc, Some((_, text, functions))) if doc == text => OwnerCodeEditor.at(text, functions, offset)
  }.collect { case Some(key) => key }

  /** Whether typed text waits for the typing pause before it reaches `local` ([[CodeMirrorEditor.typing]]). */
  def typing: Boolean = editor.typing

  /** Writes typed text waiting for the typing pause to `local` now. */
  def flushTyped(): Unit = editor.typedText.foreach(_.flush())

  /** Whether any function is folded. */
  val folded: Signal[Boolean] = editor.folded

  /** Unfolds every function. */
  def unfoldAll(): Unit = editor.unfoldAll()

  /** Folds the functions around the focus again. */
  def foldAround(): Unit = editor.foldAround()

  override def dismissOnOutsideClick: Boolean = false

  override def getDomElement(): Element = div(
    cls := "structure-editor__code",
    onMountCallback { ctx =>
      // Each refresh reads the owner and its text in a transaction of its own, after the writes already queued: the
      // selection that mounts this editor chooses its owner first, which the owner of its last mount must not replace.
      state.signal.foreach(_ => new Transaction(_ => shown.now().foreach(refresh(state.now(), _))))(using ctx.owner)
      val lifetime = new Subscription(ctx.owner, () => ())
      // Write after the transaction settles, so a newly chosen owner cannot receive the previous draft.
      local.signal.changes.distinct.foreach(draft => Future {
        if !lifetime.isKilled then write(draft)
      })(using ctx.owner)
    },
    // Child CodeMirror commits buffered text during unmount, after these subscriptions may be gone. It is written while
    // the sources are those the owner was shown in (the state may change otherwise, e.g. what its editor shows).
    // Unmounting reads nothing: a callback that throws would stop Laminar releasing the rest of the editor.
    onUnmountCallback { _ =>
      val closing = state.now()
      Future {
        val current = state.now()
        if current == closing || sources.sources(current) == sources.sources(closing) then write(local.now())
      }
    },
    editor.getDomElement())
}

object OwnerCodeEditor {
  /** The `chosen` owner, found `at` its text in `source`, the answer it was found in: whatever reads the text reads it
    * on that answer, never on an answer from before or after it. A draft holding more is stored `at` another key.
    */
  private final case class Shown(chosen: BeEntityName, at: Option[OwnerText], source: CodeComponentEditorState)

  /** The extent of `function` in `text`: from the start of its first line to its end. */
  def extent(text: String, function: FunctionDeclaration): (Int, Int) =
    (SourceText.indentationStart(text, function.span.start), function.span.end.min(text.length))

  /** The innermost function of `functions` whose extent in `text` holds `offset`. */
  def at(text: String, functions: Seq[(UmlEntityKey, FunctionDeclaration)], offset: Int): Option[UmlEntityKey] =
    functions.filter((_, function) => {
      val (from, to) = extent(text, function)
      from <= offset && offset <= to
    }).minByOption((_, function) => function.span.end - function.span.start)(using Ordering.Int).map(_._1)
}
