package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.airstream.core.Transaction
import com.raquo.airstream.ownership.Subscription
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.{CodeEditorClicks, CodeMirrorEditor}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.vm.conversion.layer.{FunctionDeclaration, SourceSpan, SourceText, StructurePath}
import it.evadid.vm.editing.commits.{CodeComponentEditorState, UncommittedChanges}
import it.evadid.vm.conversion.views.CodeCompletion
import it.evadid.vm.naming.BeEntityName

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Edits one part of a structure editor's state (Java or Python, see [[FragmentSource]]), the source of a class or
  * of Python's module ([[OwnerCodeEditor]]), in the local Var `local`.
  *
  * Changes of `local` are written into `state` at the fragment's range, which then spans the draft, so
  * unfinished code stays in place. Any other change of `state` refreshes `local` from the fragment; when its
  * text changed, the fragment is found again by its identity `I` (see [[locate]]). A draft that comes to hold code
  * beyond its declaration ([[holdsMore]]) keeps its whole range. The `overlays` of the shown program are shown within
  * the fragment; the languages differ in how they locate and identify it.
  */
abstract class FragmentCodeEditor[I](
    logger: Logger,
    val state: Var[CodeComponentEditorState],
    editorConfig: Var[CodeMirrorEditorConfig],
    loadingLabel: Signal[String],
    overlays: ProgramOverlays
)(using sources: FragmentSource) extends HtmlAppElement with CodeEditorClicks {

  import FragmentCodeEditor.Fragment

  private val fragment: Var[Option[Fragment[I]]] = Var(None)

  /** The fragment text shown in the editor. */
  val local: Var[String] = Var("")

  /** What the editor edits, e.g. a class name or a method; `None` until something is selected. */
  val target: Signal[Option[I]] = fragment.signal.map(_.map(_.identity)).distinct

  /** Whether the selected fragment was found in the answer. */
  val located: Signal[Boolean] = fragment.signal.map(_.exists(_.range.nonEmpty)).distinct

  /** The fragment's range in the answer it was found in, so that readers never pair it with another answer. */
  protected val shownRange: Signal[Option[(FragmentRange, CodeComponentEditorState)]] =
    fragment.signal.map(_.flatMap(current => current.range.map(_ -> current.source))).distinct

  /** The range of the fragment identified by `identity` in `source`. */
  protected def locate(source: CodeComponentEditorState, identity: I): Option[FragmentRange]

  /** The identity of the fragment now at `range`, after an edit; `None` keeps `previous` (e.g. unfinished code). */
  protected def identify(source: CodeComponentEditorState, range: FragmentRange, previous: I): Option[I]

  /** Whether a fragment at `range` holds code beyond its own declaration (such as a second class). */
  protected def holdsMore(source: CodeComponentEditorState, range: FragmentRange): Boolean

  /** The source of the owner stored under `owner` in `source`. */
  protected final def sourceOf(source: CodeComponentEditorState, owner: BeEntityName): Option[String] = sources.source(source, owner)

  /** Whether the fragment at `range` holds only whitespace and comments besides `spans` (of its owner's source). */
  protected final def onlyTriviaAround(source: CodeComponentEditorState, range: FragmentRange, spans: Seq[SourceSpan]): Boolean =
    sourceOf(source, range.owner).forall(code => sources.onlyTriviaAround(code, range.start, range.end, spans))

  /** Whether the owner's brackets, strings and comments are closed; while they are open, the declarations' extent is
    * still being typed and nothing widens.
    */
  protected final def closed(source: CodeComponentEditorState, range: FragmentRange): Boolean = sourceOf(source, range.owner).exists(sources.balanced)

  protected def cssClass: String

  /** A cursor offset in the editor text, placed once the native editor exists. */
  private val caret = Var(Option.empty[Int])

  /** Edits the fragment identified by `identity` from now on. */
  def select(identity: I): Unit = refresh(state.now(), Fragment(identity, None, state.now()))

  def clear(): Unit = {
    fragment.set(None)
    local.set("")
  }

  private def shown(range: FragmentRange, source: CodeComponentEditorState): Option[String] = range.text(source)

  /** Whether the fragment's `shown` text is what the editor's `draft` writes: the draft, or how it reads when typed
    * ([[FragmentSource.asTyped]]).
    */
  private def showsDraft(shown: String, draft: String): Boolean = shown == draft || shown == sources.asTyped(draft)

  /** Keeps the fragment while its text is unchanged; otherwise locates it again and shows its current text. */
  private def refresh(source: CodeComponentEditorState, current: Fragment[I]): Unit =
    if !current.range.flatMap(shown(_, source)).exists(showsDraft(_, local.now())) then {
      val range = locate(source, current.identity)
      fragment.set(Some(Fragment(current.identity, range, source)))
      // Equal text is not set again: the editor would replace its document and lose keystrokes not yet written.
      range.flatMap(shown(_, source)).filter(_ != local.now()).foreach(local.set)
    }

  /** The shared update logic: write the draft into the answer and follow its range and identity. */
  private def write(draft: String): Unit =
    for {
      current <- fragment.now()
      range <- current.range
      stored <- range.text(state.now())
      if draft == local.now() && stored != draft
      (next, nextRange) <- range.replace(state.now(), draft)
    } {
      // A draft holding more keeps its range, so all of it stays visible.
      val identity = if holdsMore(next, nextRange) then None else identify(next, nextRange, current.identity)
      val selectedRange = identity.flatMap(locate(next, _)).getOrElse(nextRange)
      fragment.set(Some(Fragment(identity.getOrElse(current.identity), Some(selectedRange), next)))
      state.set(next)
      shown(selectedRange, next).filter(text => !showsDraft(text, draft)).foreach(local.set)
    }

  /** The names offered at `offset` of the editor's text `draft` ([[CodeComponentEditorState.completions]]), read with
    * the draft written at the fragment's range as [[write]] writes it.
    */
  def completions(draft: String, offset: Int): Future[Seq[CodeCompletion]] = Future {
    (for {
      current <- fragment.now()
      range <- current.range
      (next, nextRange) <- range.replace(state.now(), draft)
      printed <- nextRange.printedOffset(next, offset)
    } yield next.completions(printed)).getOrElse(Vector.empty)
  }

  /** The overlay `printed` of the shown program within the fragment, as `local` places each part of it there. */
  private def inFragment[A, B](printed: Signal[A])(local: (CodeComponentEditorState, FragmentRange, A) => Seq[B]): Signal[Seq[B]] =
    state.signal.combineWith(fragment.signal, printed)
      .map((source, current, all) => current.flatMap(_.range).toSeq.flatMap(local(source, _, all)))

  private def localized(printed: Signal[Seq[CodeMirrorEditor.Diagnostic]]): Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    inFragment(printed)((source, range, all) => all.flatMap(range.localize(source, _)))

  /** The focus of the shown code and the ranges folded around it; none by default. */
  protected def focusing: Signal[Option[CodeMirrorEditor.Focusing]] = Val(None)

  protected lazy val editor: CodeMirrorEditor = CodeMirrorEditor(CodeMirrorEditor.Content.Edited(local, loadingLabel, editorConfig), sources.language,
    caret = caret, dependencies = state.signal.map(_.availableDependencies).distinct,
    diagnostics = localized(overlays.diagnostics),
    firstLineNumber = state.signal.combineWith(fragment.signal)
      .map((source, current) => current.flatMap(_.range).fold(1)(_.firstLineNumber(source))).distinct,
    changeMarks = inFragment(overlays.changes)(changeMarks),
    lockedRanges = inFragment(overlays.locked)(lockedRanges),
    lineNotes = localized(overlays.lineNotes),
    runFlags = inFragment(overlays.runFlags)((source, range, all) => all.flatMap(flag =>
      range.localize(source, CodeMirrorEditor.Diagnostic(flag.line)).map(local => flag.copy(line = local.line)))),
    definitions = overlays.definitions, completions = Some(completions), focusing = focusing)

  override def mainRuns: EventStream[StructurePath] = editor.mainRuns

  override def definitionClicks: EventStream[String] = editor.definitionClicks

  /** The marks of `changes` within the fragment at `range`, in the editor's text. */
  private def changeMarks(source: CodeComponentEditorState, range: FragmentRange, changes: UncommittedChanges): Seq[CodeMirrorEditor.ChangeMark] =
    range.changeMarks(source, changes)

  /** The parts of `locked` (spans of the printed program) within the fragment at `range`, in the editor's text. */
  private def lockedRanges(source: CodeComponentEditorState, range: FragmentRange, locked: Seq[SourceSpan]): Seq[(Int, Int)] =
    range.printedOffset(source, 0).zip(range.printedOffset(source, range.end - range.start)).toSeq.flatMap { (first, last) =>
      locked.flatMap { span =>
        val (from, to) = (span.start.max(first), span.end.min(last))
        Option.when(from < to)(()).flatMap(_ => range.fragmentOffset(source, from).zip(range.fragmentOffset(source, to)))
      }
    }

  override def dismissOnOutsideClick: Boolean = false

  override def getDomElement(): Element = div(
    cls := cssClass,
    onMountCallback { ctx =>
      // Each refresh reads the fragment and its text in a transaction of its own, after the writes already queued: the
      // selection that mounts this editor selects its fragment first, which the fragment of its last mount must not
      // replace.
      state.signal.foreach(_ => new Transaction(_ => fragment.now().foreach(refresh(state.now(), _))))(using ctx.owner)
      val lifetime = new Subscription(ctx.owner, () => ())
      // Write after the transaction settles, so a newly selected fragment cannot receive the previous draft.
      local.signal.changes.distinct.foreach(draft => Future {
        if !lifetime.isKilled then write(draft)
      })(using ctx.owner)
    },
    // Child CodeMirror commits buffered text during unmount, after these subscriptions may be gone. It is written while
    // the sources are those the fragment was shown in (the state may change otherwise, e.g. what its editor shows).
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

object FragmentCodeEditor {
  /** The fragment `identity` at `range` of `source`, the answer the range was found in: whatever reads the range
    * reads it on that answer, never on an answer from before or after it.
    */
  private final case class Fragment[I](identity: I, range: Option[FragmentRange], source: CodeComponentEditorState)
}

/** Edits the whole source of one owner (a class, Python's module), identified by its key; renaming a class in its
  * declaration renames its entry. A draft holding code besides the class's declaration (such as a second class) keeps
  * its whole range until committed.
  *
  * Its code is focused on the function `focus` of the owner: the function shows as usual, the rest faint, and the
  * owner's other functions are folded each time the owner is shown anew ([[CodeMirrorEditor.Focusing]]). Unfolding a
  * function or placing the cursor in it moves the focus there ([[focusMoves]]).
  */
abstract class OwnerCodeEditor(logger: Logger, state: Var[CodeComponentEditorState], editorConfig: Var[CodeMirrorEditorConfig],
    loadingLabel: Signal[String], overlays: ProgramOverlays, focus: Signal[Option[UmlEntityKey]])(using FragmentSource)
  extends FragmentCodeEditor[BeEntityName](logger, state, editorConfig, loadingLabel, overlays) {
  /** The spans of the owner's own declaration in its source `code`, e.g. a class with its imports; none for an owner
    * that never holds more (Python's module).
    */
  protected def declaration(owner: BeEntityName, code: String): Seq[SourceSpan]

  /** The functions of the owner `owner` with source `code` in `source`, each with its diagram entry. */
  protected def functions(source: CodeComponentEditorState, owner: BeEntityName, code: String): Seq[(UmlEntityKey, FunctionDeclaration)]

  final override protected def locate(source: CodeComponentEditorState, owner: BeEntityName): Option[FragmentRange] =
    sourceOf(source, owner).map(text => FragmentRange(owner, 0, text.length))

  final override protected def identify(source: CodeComponentEditorState, range: FragmentRange, previous: BeEntityName): Option[BeEntityName] =
    Some(range.owner)

  final override protected def holdsMore(source: CodeComponentEditorState, range: FragmentRange): Boolean = {
    val declared = sourceOf(source, range.owner).toSeq.flatMap(declaration(range.owner, _))
    closed(source, range) && declared.nonEmpty && !onlyTriviaAround(source, range, declared)
  }

  final override protected def cssClass: String = "java-function-editor__class"

  /** The shown owner, the text the editor shows of it and its functions there, with their entries. */
  private val shownFunctions: Signal[Option[(BeEntityName, String, Seq[(UmlEntityKey, FunctionDeclaration)])]] =
    shownRange.combineWith(local.signal).map((shown, text) => shown.map((range, source) => (range.owner, text, functions(source, range.owner, text))))
      .distinct

  final override protected def focusing: Signal[Option[CodeMirrorEditor.Focusing]] =
    shownFunctions.combineWith(focus).map((shown, key) => shown.map { (owner, code, found) =>
      val focused = key.flatMap(target => found.find(_._1 == target))
      CodeMirrorEditor.Focusing(code, owner.spelling(), focused.map(_._1.toString), focused.map((_, function) => OwnerCodeEditor.extent(code, function)),
        if focused.isEmpty then Nil else found.filterNot(entry => focused.contains(entry)).flatMap((_, function) => OwnerCodeEditor.fold(code, function)))
    }).distinct

  /** The functions of the shown owner the reader moves the focus to, by unfolding them or placing the cursor in them. */
  val focusMoves: EventStream[UmlEntityKey] = editor.focusMoves.withCurrentValueOf(shownFunctions).collect {
    case (offset, doc, Some((_, text, found))) if doc == text => OwnerCodeEditor.at(text, found, offset)
  }.collect { case Some(key) => key }

  /** Whether any function is folded. */
  val folded: Signal[Boolean] = editor.folded

  /** Unfolds every function. */
  def unfoldAll(): Unit = editor.unfoldAll()

  /** Folds the functions around the focus again. */
  def foldAround(): Unit = editor.foldAround()
}

object OwnerCodeEditor {
  /** The extent of `function` in `text`: from the start of its first line to its end. */
  def extent(text: String, function: FunctionDeclaration): (Int, Int) =
    (SourceText.indentationStart(text, function.span.start), function.span.end.min(text.length))

  /** The innermost function of `found` whose extent in `text` holds `offset`. */
  def at(text: String, found: Seq[(UmlEntityKey, FunctionDeclaration)], offset: Int): Option[UmlEntityKey] =
    found.filter((_, function) => {
      val (from, to) = extent(text, function)
      from <= offset && offset <= to
    }).minByOption((_, function) => function.span.end - function.span.start)(using Ordering.Int).map(_._1)

  /** The range folding the body of `function` in `text`, as CodeMirror folds it: within a Java body's braces, after the
    * line ending a Python header; none for a body on one line.
    */
  def fold(text: String, function: FunctionDeclaration): Option[(Int, Int)] = function.body.flatMap { body =>
    val (start, end) = (body.start.max(0).min(text.length), body.end.max(0).min(text.length))
    val braced = start < end && text.charAt(start) == '{' && text.charAt(end - 1) == '}'
    val headerEnd = text.lastIndexOf('\n', start - 1)
    val from = if braced then start + 1 else if headerEnd > function.span.start then headerEnd else start
    val to = if braced then end - 1 else (start until end).findLast(index => !text.charAt(index).isWhitespace).fold(start)(_ + 1)
    Option.when(from < to && text.substring(from, to).contains('\n'))((from, to))
  }
}
