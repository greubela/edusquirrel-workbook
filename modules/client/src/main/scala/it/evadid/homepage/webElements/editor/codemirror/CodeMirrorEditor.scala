package it.evadid.homepage.webElements.editor.codemirror

import it.evadid.homepage.webElements.editor.commits.DraftCommits
import com.raquo.airstream.ownership.Subscription
import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.facades.CodeMirror
import it.evadid.facades.CodeMirror.{CodeMirrorHandle, EditorConfig}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.program.ProgramRunState
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.vm.diagnostics.{Diagnostic as Found, Severity}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.code.errors.ProgrammingConversionError
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan, StructurePath}
import it.evadid.vm.conversion.views.CodeCompletion
import it.evadid.vm.editing.commits.SourceDiff
import org.scalajs.dom
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** Choosing a statement of the shown code by pointer: the statement covering the hovered line is marked, a click on it
  * chooses it. `statementOn` gives the statement a line belongs to, `chosen` the first line of the chosen statement;
  * `choose` receives that first line.
  */
final case class StatementPicking(statementOn: Signal[Int => Option[SourceSpan]], chosen: Signal[Option[Int]],
    choose: Int => Unit)

/** CodeMirror showing `content` highlighted as `language`: an answer the reader edits or code only shown
  * ([[CodeMirrorEditor.Content]]). The native editor follows the text and the overlays below and is released on unmount.
  */
case class CodeMirrorEditor(
    content: CodeMirrorEditor.Content,
    language: ProgrammingLanguage,
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil),
    createEditor: EditorConfig => Future[CodeMirrorHandle] = settings => CodeMirror.editor(settings).createInstance(),
    firstLineNumber: Signal[Int] = Val(1),

    /** Equivalent documents leave the user's text, including formatting the state cannot represent, untouched. */
    sameSource: (String, String) => Boolean = _ == _,

    /** The pause in typing after which typed text is written to the answer: the one pause before anything follows
      * typing (commits, history, sync, grading).
      */
    typingPause: Int = CodeMirrorEditor.typingWriteDelayMillis,

    /** The flowchart gutter of each language, shown when the content enables it ([[CodeMirrorEditor.Content]]). */
    flowchartSource: ProgrammingLanguage => Option[CodeMirrorFlowchartSource] = CodeMirrorFlowchartSource.forLanguage,

    /** The libraries the program depends on, which the flowchart gutter reads it with. */
    dependencies: Signal[Set[BeDependency]] = Val(Set.empty),

    /** A document offset to move the cursor to (focusing the editor) once the editor exists; cleared when placed. */
    caret: Var[Option[Int]] = Var(None),

    /** Marks of the document's uncommitted changes. */
    changeMarks: Signal[Seq[CodeMirrorEditor.ChangeMark]] = Val(Nil),

    /** Ranges `[from, to)` of the document the reader may not change (an exercise's locked functions). */
    lockedRanges: Signal[Seq[(Int, Int)]] = Val(Nil),

    /** Notes in the line gutter (their lines, messages and severities; columns are ignored): those of severity
      * [[CodeMirrorEditor.Diagnostic.info]] share an information sign, the others a warning sign.
      */
    lineNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil),

    /** Green flags in the run gutter, each running a main method ([[mainRuns]]). */
    runFlags: Signal[Seq[CodeMirrorEditor.RunFlag]] = Val(Nil),

    /** Whether a name leads to a definition: underlined under the pointer while Ctrl or Cmd is held, and reported in
      * [[definitionClicks]] when clicked so.
      */
    definitions: Signal[String => Boolean] = Val(_ => false),

    /** The names offered at an offset of the editor's text ([[EditorConfig.completions]]). */
    completions: Option[(String, Int) => Future[Seq[CodeCompletion]]] = None,

    /** Statements chosen by clicking their lines. */
    picking: Option[StatementPicking] = None,

    /** The line a debugger is about to execute, if any: marked and scrolled into view. */
    executedLine: Option[Signal[Option[Int]]] = None,

    /** With an executed line, the line of a call the reader picked in the debugger, if any: marked and scrolled into view. */
    calledLine: Signal[Option[Int]] = Val(None),

    /** The function the code is focused on and the ranges folded around it ([[CodeMirrorFocusing.Focus]]). */
    focusing: Signal[Option[CodeMirrorFocusing.Focus]] = Val(None)
) extends HtmlAppElement with CodeEditorClicks {

  import CodeMirrorEditor.*

  private val handle = Var(Option.empty[CodeMirrorHandle])

  /** The answer typed text is written to: none for code only shown, which nothing writes. */
  private val answer: Option[Var[String]] = content match {
    case Content.Edited(answer, _, _) => Some(answer)
    case Content.Shown(_, _) => None
  }

  private val shownText: Signal[String] = content match {
    case Content.Edited(answer, _, _) => answer.signal
    case Content.Shown(code, _) => code
  }

  private val focusPlaces = new EventBus[(Int, String)]

  /** Where the reader moves the focus (the start of a range they unfold, or the cursor they place), with the document
    * it lies in.
    */
  val focusMoves: EventStream[(Int, String)] = focusPlaces.events

  private val anyFolded = Var(false)

  /** Whether any range of the document is folded. */
  val folded: Signal[Boolean] = anyFolded.signal

  /** Requests to fold what [[focusing]] folds (`true`) or to unfold all (`false`). */
  private val foldRequests = new EventBus[Boolean]

  /** Unfolds every folded range. */
  def unfoldAll(): Unit = foldRequests.emit(false)

  /** Folds what [[focusing]] folds around the focus again. */
  def foldAround(): Unit = foldRequests.emit(true)

  private val flagClicks = new EventBus[StructurePath]
  override val mainRuns: EventStream[StructurePath] = flagClicks.events

  /** The line of the run gutter's flag that `event` clicked, if it clicked one. */
  private def flagLine(event: dom.MouseEvent): Option[Int] = event.target match {
    case element: dom.Element => Option(element.closest(".cm-edusquirrel-run-flag")).flatMap(_.getAttribute("data-line").toIntOption)
    case _ => None
  }

  private val linkClicks = new EventBus[String]
  /** The names leading to a definition ([[definitions]]) clicked with Ctrl or Cmd held. */
  override val definitionClicks: EventStream[String] = linkClicks.events
  private val pointedLinks = new EventBus[Option[Link]]

  /** The name leading to a definition under the pointer of `event` while Ctrl or Cmd is held. */
  private def linkAt(event: dom.MouseEvent, leads: String => Boolean): Option[Link] =
    if !(event.ctrlKey || event.metaKey) then None
    else handle.now().flatMap(_.nameAt(event.clientX, event.clientY).toOption)
      .map(found => Link(found.from.asInstanceOf[Int], found.to.asInstanceOf[Int], found.name.asInstanceOf[String]))
      .filter(link => leads(link.name))

  /** The line under the pointer, while it is over the code. */
  private val hoveredLine = Var(Option.empty[Int])

  private def lineAt(event: dom.MouseEvent): Option[Int] = handle.now().flatMap(_.lineAt(event.clientX, event.clientY).toOption)

  private def pickingModifiers(picking: StatementPicking): Seq[Modifier[HtmlElement]] = Seq(
    cls := "code-mirror-display--picking",
    onMouseMove --> (event => hoveredLine.set(lineAt(event))),
    onMouseLeave --> (_ => hoveredLine.set(None)),
    onClick.compose(_.withCurrentValueOf(picking.statementOn)) --> { (event, statementOn) =>
      lineAt(event).flatMap(statementOn).foreach(span => picking.choose(span.startLine))
    })

  private def mark(startLine: Int, endLine: Int, kind: String): js.Object = js.Dynamic.literal(startLine = startLine, endLine = endLine, kind = kind)

  /** The hovered and chosen statements on their whole lines. */
  private val pickedMarks: Signal[Seq[js.Object]] = picking.fold(Val(Nil)) { picking =>
    picking.statementOn.combineWith(picking.chosen, hoveredLine.signal).map { (statementOn, chosen, hovered) =>
      val chosenMark = chosen.flatMap(statementOn).filter(span => chosen.contains(span.startLine)).map(span => mark(span.startLine, span.endLine, "chosen"))
      val hoveredMark = hovered.flatMap(statementOn).map(span => mark(span.startLine, span.endLine, "hovered"))
      hoveredMark.toSeq ++ chosenMark.toSeq
    }
  }

  private val executed: Signal[Option[Int]] = executedLine.getOrElse(Val(None))

  /** The picked statements, the called and the executed line on their whole lines, as [[CodeMirrorHandle.setStatementMarks]] takes
    * them; none without picking or an executed line.
    */
  private val statementMarks: Signal[Option[js.Array[js.Object]]] = pickedMarks.combineWith(executed, calledLine).map((picked, line, called) =>
    Option.when(picking.nonEmpty || executedLine.nonEmpty)(js.Array((picked ++ called.map(number => mark(number, number, "called")) ++
      line.map(number => mark(number, number, "executed"))) *)))

  /** The cursor's document offset while the editor has focus. */
  def focusedCursor: Option[Int] = handle.now().filter(_.hasFocus()).map(_.cursor())

  private val loadFailed = Var(false)

  /** Typed text not yet in the answer: the answer (history, sync, grading) follows after a typing pause, on blur or on
    * unmount, so these reactions never delay a keystroke.
    */
  private val unwrittenText = Var(Option.empty[String])

  /** Whether typed text waits for the typing pause before it reaches the answer. */
  def typing: Boolean = unwrittenText.now().nonEmpty

  private def writeTypedText(): Unit = unwrittenText.now().foreach { typed =>
    unwrittenText.set(None)
    answer.foreach(target => if !sameSource(target.now(), typed) then target.set(typed))
  }

  override def getDomElement(): L.Element = content match {
    case Content.Edited(answer, loadingLabel, config) => div(
      cls := "code-mirror-editor-host",
      onBlur.useCapture --> (_ => writeTypedText()),
      // Before the structure editor commits on Ctrl+S or formats on Ctrl+Shift+I, which reach it after this element.
      onKeyDown.filter(event => DraftCommits.isSaveShortcut(event) || isFormatShortcut(event)) --> (_ => writeTypedText()),
      DraftCommits.pageHiding --> (_ => writeTypedText()),
      unwrittenText.signal.changes.collect { case Some(_) => () }.debounce(typingPause) --> (_ => writeTypedText()),
      onUnmountCallback(_ => writeTypedText()),
      child <-- config.signal.map(_.showFlowchartGutter).distinct.map { showFlowchart =>
        nativeEditor(charted(showFlowchart),
          styleAttr <-- config.signal.map(_.editorFont).map(font =>
            s"--code-font-family: '${font.name}', 'Fira Code', 'JetBrains Mono', monospace; --code-font-size: ${font.sizeInPx}px;"),
          p(cls := "code-mirror-editor__loading", role := "status",
            hidden <-- handle.signal.combineWith(loadFailed.signal).map((ready, failed) => ready.nonEmpty || failed),
            child.text <-- loadingLabel),
          // Read-only while the native editor loads, so nothing is typed that the native editor then replaces; editable
          // once loading failed.
          textArea(cls := "code-mirror-editor__fallback", hidden <-- handle.signal.map(_.nonEmpty), readOnly <-- loadFailed.signal.map(!_),
            // Typed text waits for the typing pause here too; an outside change replaces it, as in the native editor.
            inContext(fallback => answer.signal --> (value => if !sameSource(fallback.ref.value, value) then {
              unwrittenText.set(None)
              fallback.ref.value = value
            })),
            onInput.mapToValue --> (typed => unwrittenText.set(Option.when(!sameSource(answer.now(), typed))(typed)))))
      })
    case Content.Shown(code, flowchartShown) => div(
      cls := "code-mirror-display",
      pre(cls := "code-mirror-display__fallback", hidden <-- handle.signal.map(_.nonEmpty), child.text <-- code),
      child <-- flowchartShown.distinct.map(shown => nativeEditor(charted(shown))))
  }

  /** The language's flowchart gutter if `shown`. */
  private def charted(shown: Boolean): Option[CodeMirrorFlowchartSource] = flowchartSource(language).filter(_ => shown)

  /** The element the native editor is created in, with `modifiers` and the gutter charting `flowchart`. */
  private def nativeEditor(flowchart: Option[CodeMirrorFlowchartSource], modifiers: Modifier[HtmlElement]*): HtmlElement = div(
    cls := "code-editor code-mirror-editor",
    Option.when(flowchart.nonEmpty)(cls := "code-mirror-editor-flowchart"),
    modifiers,
    picking.toSeq.flatMap(pickingModifiers),
    // The native gutter renders the flags; their clicks reach this element. A disabled flag runs nothing.
    onClick.compose(_.map(flagLine).collect { case Some(line) => line }.withCurrentValueOf(runFlags)) -->
      ((line, flags) => flags.find(_.line == line).filter(_.run.runnable).foreach(flag => flagClicks.emit(flag.main))),
    // Ctrl/Cmd+click on a name leading to a definition reports it instead of placing a cursor.
    onMouseMove.compose(_.withCurrentValueOf(definitions).map(linkAt)) --> pointedLinks.writer,
    onMouseLeave.mapTo(None) --> pointedLinks.writer,
    documentEvents(_.onKeyUp).filter(event => event.key == "Control" || event.key == "Meta").mapTo(None) --> pointedLinks.writer,
    pointedLinks.events.distinct --> (link => handle.now().foreach(_.setLink(link.fold(0)(_.from), link.fold(0)(_.to)))),
    onMouseDown.useCapture.compose(_.withCurrentValueOf(definitions).map((event, leads) => linkAt(event, leads).map(event -> _))
      .collect { case Some(found) => found }) --> { (event, link) =>
      event.preventDefault()
      event.stopPropagation()
      linkClicks.emit(link.name)
    },
    onMountCallback { ctx =>
      loadFailed.set(false)
      val lifetime = new Subscription(ctx.owner, () => ())
      val text = shownText.observe(using ctx.owner)
      val lineNumbers = firstLineNumber.map(value => math.max(1, value)).distinct.observe(using ctx.owner)
      val libraries = dependencies.observe(using ctx.owner)
      CodeMirror.inBackground(()).foreach { _ =>
        if !lifetime.isKilled && ctx.thisNode.ref.isConnected then {
          // The callback is required by the native CodeMirror API; Scala consumers observe the Var.
          val created = createEditor(EditorConfig(ctx.thisNode.ref, text.now(),
            value => if !lifetime.isKilled then
              unwrittenText.set(Some(value)),
            languageToJs(language), flowchart.map(current => (source, heights) =>
              current.chart(source, libraries.now()).map(CodeMirrorFlowchartGutter.render(_, heights))),
            firstLineNumber = lineNumbers.now(), readOnly = true, completions = completions,
            onFocusAt = offset => if !lifetime.isKilled then handle.now().foreach(native => focusPlaces.emit(offset -> native.getDoc())),
            onFolded = found => if !lifetime.isKilled then anyFolded.set(found)))
          created.foreach { native =>
            if lifetime.isKilled || !ctx.thisNode.ref.isConnected then native.destroy()
            else {
              new Subscription(ctx.owner, () => {
                writeTypedText()
                native.destroy()
                handle.update(_.filterNot(_ == native))
              })
              val focused = CodeMirrorFocusing(native)
              // Marks and the focus after the text they belong to: a new text removes the marks of the previous one.
              text.combineWith(statementMarks, executed, focusing).foreach { (value, marks, line, focus) =>
                if !sameSource(native.getDoc(), value) then {
                  unwrittenText.set(None)
                  native.setDoc(value)
                }
                marks.foreach(native.setStatementMarks)
                line.foreach(native.revealLine)
                focused.show(focus)
              }(using ctx.owner)
              calledLine.changes.foreach(_.foreach(native.revealLine))(using ctx.owner)
              foldRequests.events.withCurrentValueOf(focusing).foreach(focused.request)(using ctx.owner)
              // Bound and synced with the text: the native editor becomes the handle, and only the handle of an answer is
              // editable.
              handle.set(Some(native))
              handle.signal.map(_.contains(native) && answer.nonEmpty).distinct.foreach(bound => native.setReadOnly(!bound))(using ctx.owner)
              diagnostics.foreach(values => native.setDiagnostics(js.Array(values.map(_.toJs) *)))(using ctx.owner)
              changeMarks.foreach(values => native.setChangeMarks(js.Array(values.map(_.toJs) *)))(using ctx.owner)
              lockedRanges.distinct.foreach(values => native.setLockedRanges(js.Array(values.map((from, to) =>
                js.Dynamic.literal(from = from, to = to).asInstanceOf[js.Object]) *)))(using ctx.owner)
              lineNotes.foreach(values => native.setLineNotes(js.Array(values.map(_.toJsNote) *)))(using ctx.owner)
              runFlags.foreach(values => native.setRunFlags(js.Array(values.map(_.toJs) *)))(using ctx.owner)
              lineNumbers.foreach(native.setFirstLineNumber)(using ctx.owner)
              caret.signal.foreach(_.foreach { offset =>
                caret.set(None)
                native.placeCursor(offset)
              })(using ctx.owner)
            }
          }
          created.failed.foreach(_ => if !lifetime.isKilled then loadFailed.set(true))
        }
      }
    }
  )
}

object CodeMirrorEditor {
  /** The pause in typing after which typed text is written, by default ([[DraftCommits.commitDelayMillis]]). */
  val typingWriteDelayMillis: Int = DraftCommits.commitDelayMillis


  /** Ctrl+Shift+I, or Cmd+Shift+I on macOS: the structure editors format what they show. */
  def isFormatShortcut(event: dom.KeyboardEvent): Boolean =
    (event.ctrlKey || event.metaKey) && event.shiftKey && !event.altKey && event.code == "KeyI"

  def languageToJs(language: ProgrammingLanguage): String = language.asJsLanguage.getOrElse("python")

  /** What the editor shows, and whether the reader changes it. */
  enum Content {
    /** The answer the reader edits, in `config`'s font and flowchart gutter: typed text reaches it after a typing pause,
      * on blur, before Ctrl+S or Ctrl+Shift+I, when the page is hidden and on unmount. `loadingLabel` stands above a
      * read-only copy until the native editor has loaded; if loading fails, the copy is edited instead.
      */
    case Edited(answer: Var[String], loadingLabel: Signal[String], config: Var[CodeMirrorEditorConfig])
    /** `code` shown read-only and never written, as plain text until the native editor has loaded; with the flowchart
      * gutter while `flowchart` holds.
      */
    case Shown(code: Signal[String], flowchart: Signal[Boolean])
  }

  /** A diagnostic of the program analysis located in `text` (the text the analysis read), with `message` as its
    * explanation, shown in its severity: an error red, a warning yellow
    * ([messages](../../../../../../../../../../../docs/architecture/messages.md)); none where it names no place there.
    */
  def mark(found: Found, text: String, message: String): Option[Diagnostic] =
    found.location.filter(_.span.end <= text.length).map { at =>
      val lines = SourceLines(text)
      val severity = found.severity match {
        case Severity.Error => "error"
        case Severity.Warning => "warning"
        case Severity.Info => "info"
      }
      Diagnostic(lines.line(at.span.start), Some(lines.line(at.span.end)), Some(lines.column(at.span.start) - 1),
        Some(lines.column(at.span.end) - 1), message, severity)
    }

  /** The error's line and column (if known), with `message` as its explanation. */
  def mark(error: ProgrammingConversionError, message: String): Seq[Diagnostic] =
    error.line.toSeq.map(line => Diagnostic(line, fromCh = error.column.map(_ - 1), toCh = error.column, message = message, severity = "error"))

  /** A name `[from, to)` of the document under the pointer. */
  private final case class Link(from: Int, to: Int, name: String)

  /** An uncommitted change `[from, to)` of the document; a removal is empty. */
  final case class ChangeMark(from: Int, to: Int, kind: SourceDiff.Kind) {
    def toJs: js.Object = js.Dynamic.literal(from = from, to = to, kind = kind match {
      case SourceDiff.Kind.Added => "added"
      case SourceDiff.Kind.Removed => "removed"
      case SourceDiff.Kind.Changed => "changed"
    }).asInstanceOf[js.Object]
  }

  /** A green flag on `line` that runs the main method `main`: `label` names the action (its tooltip), the flag's name adds
    * the method. It follows `run` as Run does ([[ProgramRunState]]): marked while running changes code, disabled
    * while what running executes is analysed or cannot run, its tooltip and description listing the changes or the
    * reason.
    */
  final case class RunFlag(line: Int, main: StructurePath, label: String, run: ProgramRunState.Shown = ProgramRunState.Shown.ready) {
    def toJs: js.Object = js.Dynamic.literal(line = line, title = run.title(label, labelShown = false), label = s"$label: ${main.label}",
      icon = UiIcon.Flag.url, description = run.explanation.getOrElse(""), warning = run.warning.getOrElse(""),
      warningIcon = UiIcon.Warning.url,
      disabled = !run.runnable).asInstanceOf[js.Object]
  }

  object Diagnostic {
    /** The severity of information that is no warning: a gutter note's neutral sign. */
    val info: String = "info"
  }

  final case class Diagnostic(line: Int, endLine: Option[Int] = None, fromCh: Option[Int] = None, toCh: Option[Int] = None,
      message: String = "", severity: String = "warning") {
    def toJs: js.Object = js.Dynamic.literal(line = line, endLine = endLine.getOrElse(line),
      fromCh = fromCh.fold[js.Any](js.undefined)(identity), toCh = toCh.fold[js.Any](js.undefined)(identity),
      message = message, severity = severity).asInstanceOf[js.Object]

    /** As a line gutter note: its line, message and severity, and its sign's icon (information or warning). */
    def toJsNote: js.Object = js.Dynamic.literal(line = line, message = message, severity = severity,
      icon = if severity == Diagnostic.info then UiIcon.Info.url else UiIcon.Warning.url).asInstanceOf[js.Object]
  }

}
