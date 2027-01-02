package it.evadid.facades.internal

import it.evadid.core.util.io.JsonText
import it.evadid.facades
import it.evadid.facades.CodeMirror
import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import it.evadid.facades.CodeMirror.{CodeMirrorHandle, EditorConfig, JavaScriptEditorConfig, Flowchart}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.views.CodeCompletion
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

private[evadid] object CodeMirrorRuntime {

  import CodeMirrorApi.*

  private val indent = "    "
  private lazy val diagnostics = new CodeMirrorDiagnostics
  private lazy val changeMarks = new CodeMirrorChangeMarks
  private lazy val lockedRanges = new CodeMirrorLockedRanges
  private lazy val lineMarkers = new CodeMirrorLineMarkers
  private lazy val linkMark = new CodeMirrorLinkMark
  private lazy val statementMarks = new CodeMirrorStatementMarks
  private lazy val focusing = new CodeMirrorFocus

  val facade: js.Object = js.Dynamic.literal(createEditor =
    ((config: JavaScriptEditorConfig) => createEditor(EditorConfig(
      parent = config.parent,
      doc = config.doc.toOption.filter(_ != null).getOrElse(""),
      // Scripts name the language as CodeMirror does (`asJsLanguage`); without a name it is Python.
      language = config.language.toOption.filter(_ != null).fold(AppLanguage.Python)(name =>
        AppLanguage.programmingLanguages.find(_.asJsLanguage.contains(name)).getOrElse(throw IllegalArgumentException(s"CodeMirror has no language $name"))),
      onDocChange = value => config.onDocChange.toOption.filter(_ != null).foreach(_(value)),
      firstLineNumber = config.firstLineNumber.toOption.filter(_ > 0).getOrElse(1),
      flowchart = config.flowchart.toOption.filter(_ != null).map(callback => (source, heights) =>
        Future(callback(source, js.Array(heights *))).flatMap(result => js.Promise.resolve[js.Object](result.asInstanceOf[js.Object]).toFuture)
          .map(chart => JsonText.read[Flowchart](js.JSON.stringify(chart))))
    ))): js.Function1[JavaScriptEditorConfig, CodeMirrorHandle])

  private[evadid] def publish(): Unit = {
    js.Dynamic.global.globalThis.updateDynamic("EduSquirrelCodeMirror")(facade)
  }

  private def indentWithSpaces(target: js.Object): Boolean = {
    val view = target.asInstanceOf[View]
    val selected = view.state.selection.main
    if !selected.empty then Libraries.indentMore(target)
    else {
      view.dispatch(view.state.update(js.Dynamic.literal(
        changes = js.Dynamic.literal(from = selected.from, to = selected.to, insert = indent),
        selection = js.Dynamic.literal(anchor = selected.from + indent.length))))
      true
    }
  }

  /** Enter as in VS Code (see CodeIndentation); several cursors keep CodeMirror's own Enter. */
  private def newlineAndIndent(target: js.Object, python: Boolean): Boolean = {
    val view = target.asInstanceOf[View]
    val selected = view.state.selection.main
    view.state.selection.ranges.length == 1 && {
      val doc = view.state.doc
      val edit = CodeIndentation.enter(doc.sliceString(0, selected.from), doc.sliceString(selected.to, doc.length), indent, python)
      val from = selected.from - edit.deleteBefore
      view.dispatch(view.state.update(js.Dynamic.literal(
        changes = js.Dynamic.literal(from = from, to = selected.to, insert = edit.insert),
        selection = js.Dynamic.literal(anchor = from + edit.cursor), scrollIntoView = true, userEvent = "input")))
      true
    }
  }

  /** A closing brace typed on a blank line moves to the indentation of the line opening its block. */
  private lazy val closingBraceIndentation: Extension = Libraries.EditorView.inputHandler.of((view: View, from: Int, to: Int, text: String) =>
    text == "}" && from == to && view.state.doc.sliceString(from, math.min(from + 1, view.state.doc.length)) != "}" && {
      val lineStart = view.state.doc.lineAt(from).from
      CodeIndentation.closingBrace(view.state.doc.sliceString(0, from), indent).exists { indentation =>
        view.dispatch(view.state.update(js.Dynamic.literal(
          changes = js.Dynamic.literal(from = lineStart, to = from, insert = indentation + "}"),
          selection = js.Dynamic.literal(anchor = lineStart + indentation.length + 1), userEvent = "input")))
        true
      }
    })

  /** The changes repairing a Python document's indentation ([[CodeIndentation.pythonRepairs]]), except on the locked
    * ranges and, when `keepCursorLines`, on the lines holding a cursor, which may still be typed.
    */
  private def indentationRepairs(state: State, keepCursorLines: Boolean): js.Array[js.Object] = {
    val doc = state.doc
    val cursorLines = if !keepCursorLines then Set.empty[Int]
    else state.selection.ranges.toSet.flatMap(range => doc.lineAt(range.from).number to doc.lineAt(range.to).number)
    val locked = state.field(lockedRanges.ranges)
    CodeIndentation.pythonRepairs(doc.toString(), indent, index => cursorLines(index + 1) || {
      val line = doc.line(index + 1)
      locked.exists((from, to) => from <= line.to && to >= line.from)
    }).map { repair =>
      val from = doc.line(repair.line + 1).from
      js.Dynamic.literal(from = from, to = from + repair.width, insert = repair.indent): js.Object
    }.toJSArray
  }

  /** Python never gets indentation Python rejects: when the reader's cursor leaves its line, the other lines' indentation
    * is repaired in the same transaction (and undone with it); the cursor's line follows when the editor loses focus.
    */
  private def indentationRepair(programmatic: () => Boolean): Extension =
    Libraries.EditorState.transactionFilter.of(((transaction: Transaction) => {
      def cursorLine(state: State) = state.doc.lineAt(state.selection.main.head).number

      val before = transaction.startState
      if programmatic() || before.readOnly || cursorLine(before) == cursorLine(transaction.state) then transaction: js.Any
      else {
        val repairs = indentationRepairs(transaction.state, keepCursorLines = true)
        if repairs.isEmpty then transaction: js.Any
        else js.Array[js.Any](transaction, js.Dynamic.literal(changes = repairs, sequential = true)): js.Any
      }
    }): js.Function1[Transaction, js.Any])

  /** Made once for all editors: each call of the library makes its theme anew, and each new theme rewrites the page's
    * CodeMirror style sheet, which restyles every editor on the page.
    */
  private lazy val indentationMarkers: Extension =
    Libraries.indentationMarkers(js.Dynamic.literal(thickness = 1, highlightActiveBlock = true, hideFirstIndent = false))

  private def sharedExtensions(python: Boolean): js.Array[Extension] = js.Array(
    Libraries.EditorView.editorAttributes.of(js.Dynamic.literal(`class` = "edusquirrel-code-mirror")),
    Libraries.EditorState.tabSize.of(4), Libraries.indentUnit.of(indent),
    Libraries.highlightActiveLineGutter(), Libraries.drawSelection(),
    // Before closeBrackets, so its handler sees a closing brace first.
    closingBraceIndentation, Libraries.closeBrackets(),
    Libraries.foldGutter(), Libraries.bracketMatching(),
    Libraries.highlightActiveLine(), Libraries.highlightSelectionMatches(),
    indentationMarkers,
    Libraries.syntaxHighlighting(Libraries.defaultHighlightStyle, js.Dynamic.literal(fallback = true)),
    Libraries.keymap.of(js.Array[js.Object](js.Dynamic.literal(
      key = "Tab", run = ((target: js.Object) => acceptWithTab(target) || indentWithSpaces(target)): js.Function1[js.Object, Boolean],
      shift = ((target: js.Object) => Libraries.indentLess(target)): js.Function1[js.Object, Boolean]
    ), js.Dynamic.literal(
      key = "Enter", run = ((target: js.Object) => newlineAndIndent(target, python)): js.Function1[js.Object, Boolean]
    )).concat(Libraries.closeBracketsKeymap, Libraries.defaultKeymap, Libraries.historyKeymap, Libraries.foldKeymap, Libraries.searchKeymap)),
    diagnostics.field,
    changeMarks.field,
    lockedRanges.extension,
    linkMark.field,
    statementMarks.field,
    focusing.extension,
    lineMarkers.extension
  )

  private val wordBefore = js.RegExp("[\\w$]*")
  private val word = js.RegExp("^[\\w$]*$")
  private val wordCharacter = js.RegExp("[\\w$]")

  /** Whether the completion being accepted came from Tab, which replaces the rest of the word after the cursor (as in
    * IntelliJ); Enter inserts before it. Set only while Tab's synthetic Enter is dispatched, which runs synchronously.
    */
  private val acceptingWithTab = js.Dynamic.literal(active = false)

  /** Tab accepts the selected completion as Enter does, but replacing the word after the cursor: it hands the editor an
    * Enter, which the completion's keymap (highest precedence) accepts, and marks it as Tab's. Without an open completion
    * list Tab does what it otherwise does.
    */
  private def acceptWithTab(target: js.Object): Boolean = {
    val view = target.asInstanceOf[js.Dynamic]
    val root = view.dom.asInstanceOf[dom.Element]
    root.querySelector(".cm-tooltip-autocomplete li[aria-selected]") != null && {
      acceptingWithTab.active = true
      // The editor's own window's event, also where the page is not the global window (jsdom in tests).
      val window = view.contentDOM.ownerDocument.defaultView
      try view.contentDOM.dispatchEvent(js.Dynamic.newInstance(window.KeyboardEvent)("keydown",
        js.Dynamic.literal(key = "Enter", code = "Enter", keyCode = 13, bubbles = true, cancelable = true)))
      finally acceptingWithTab.active = false
      true
    }
  }

  /** Writes `option` over `from` to `to` as IntelliJ does: a method or function with its parentheses, the cursor between
    * them when it takes parameters, else after them; where a `(` follows already, only the name, the cursor after the
    * `(`. Accepted with Tab, the rest of the word after the cursor is replaced too.
    */
  private def applyCompletion(option: CodeCompletion): js.Function4[js.Dynamic, js.Any, Int, Int, Unit] = (view, _, from, to) => {
    val doc = view.state.doc
    val length = doc.length.asInstanceOf[Int]

    def wordAt(position: Int) = position < length && wordCharacter.test(doc.sliceString(position, position + 1).asInstanceOf[String])

    val end = if acceptingWithTab.active.asInstanceOf[Boolean] then Iterator.iterate(to)(_ + 1).find(!wordAt(_)).getOrElse(to) else to
    val callable = option.kind == CodeCompletion.Kind.Method || option.kind == CodeCompletion.Kind.Function
    val opened = doc.sliceString(end, math.min(length, end + 1)).asInstanceOf[String] == "("
    val parentheses = callable && !opened
    val name = from + option.name.length
    val cursor = if !callable then name else if opened then name + 1 else if option.detail.startsWith("()") then name + 2 else name + 1
    view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = from, to = end, insert = option.name + (if parentheses then "()" else "")),
      selection = js.Dynamic.literal(anchor = cursor), userEvent = "input.complete"))
  }

  /** Completion of the word before the cursor from `complete`, asked with the document's source and the cursor (as
    * [[Handle.cursor]] gives it). As typed, it is asked only after a dot, where a member is written; Ctrl+Space asks
    * anywhere, where names in scope and keywords are offered too. The options stay while the word is typed on. Enter
    * or Tab accepts one as IntelliJ does ([[applyCompletion]], [[acceptWithTab]]).
    */
  private def completion(source: State => String, complete: (String, Int) => Future[Seq[CodeCompletion]]): Extension =
    Libraries.autocompletion(js.Dynamic.literal(`override` = js.Array(((context: CompletionContext) => {
      val from = Option(context.matchBefore(wordBefore)).fold(context.pos)(_.from)
      if !context.explicit && context.state.doc.sliceString(from - 1, from) != "." then js.Promise.resolve[js.Any](null)
      else complete(source(context.state), context.pos).map[js.Any] { found =>
        if found.isEmpty then null
        // Locals and parameters first, keywords last, among options that match the typed word equally well.
        else js.Dynamic.literal(from = from, validFor = word, options = found.map(option => js.Dynamic.literal(label = option.name,
          detail = option.detail, apply = applyCompletion(option), boost = option.kind match {
            case CodeCompletion.Kind.Variable => 1
            case CodeCompletion.Kind.Keyword => -1
            case _ => 0
          }, `type` = option.kind match {
            case CodeCompletion.Kind.Field => "property"
            case CodeCompletion.Kind.Method => "method"
            case CodeCompletion.Kind.Variable => "variable"
            case CodeCompletion.Kind.Function => "function"
            case CodeCompletion.Kind.Class => "class"
            case CodeCompletion.Kind.Module => "namespace"
            case CodeCompletion.Kind.Keyword => "keyword"
          })).toJSArray)
      }.toJSPromise
    }): js.Function1[CompletionContext, js.Promise[js.Any]])))

  /** The language's CodeMirror mode; a language without one is plain text. */
  private def languageExtension(language: ProgrammingLanguage): Extension = language match {
    case AppLanguage.Java => Libraries.java()
    case AppLanguage.SQL => Libraries.sql(js.Dynamic.literal(dialect = Libraries.MySQL))
    case AppLanguage.Cpp | AppLanguage.C | AppLanguage.ArduinoC => Libraries.cpp()
    case AppLanguage.JavaScript => Libraries.javascript()
    // Python's tree is reliable enough to re-indent `else:` and the like as they are typed.
    case AppLanguage.Python => js.Array[Extension](Libraries.python(), Libraries.indentOnInput())
    case AppLanguage.Scala => js.Array[Extension](Libraries.StreamLanguage.define(Libraries.scala), Libraries.foldService.of(foldedBlock))
    case AppLanguage.SnapLanguage | AppLanguage.Rust | AppLanguage.Lisp | AppLanguage.EvaLanguage => js.Array[Extension]()
  }

  /** The block that a line's last open brace starts, up to its closing brace. */
  private val foldedBlock: js.Function3[State, Int, Int, js.Any] = (state, lineStart, lineEnd) =>
    Option(state.doc.sliceString(lineStart, lineEnd).lastIndexOf("{")).filter(_ >= 0).map(lineStart + _)
      .flatMap(open => Option(Libraries.matchBrackets(state, open, 1)).map(_.asInstanceOf[BracketMatch])
        .flatMap(_.end.toOption).filter(_.from > lineEnd)
        .map(close => js.Dynamic.literal(from = open + 1, to = close.from)))
      .orNull

  private def isPython(language: ProgrammingLanguage): Boolean = language == AppLanguage.Python

  def createEditor(config: EditorConfig): CodeMirrorHandle = {
    if !CodeMirrorApi.available then throw IllegalStateException("CodeMirror libraries are not loaded.")
    new Handle(config).asInstanceOf[CodeMirrorHandle]
  }

  private class Handle(config: EditorConfig) extends js.Object {
    private val language = config.language
    private val isJava = language == AppLanguage.Java
    private val initial = config.doc
    private var javaSource = initial
    private var programmatic = false
    private var destroyed = false
    private var folded = false
    private val undoHistory = new Compartment
    private val theme = new Compartment
    private val editorLanguage = new Compartment
    private val lineNumbers = new Compartment
    private val access = new Compartment

    private def accessOf(readOnly: Boolean): Extension =
      if readOnly then js.Array[Extension](Libraries.EditorState.readOnly.of(true), Libraries.EditorView.editable.of(false))
      else js.Array[Extension]()

    private def numberGutter(firstLine: Int): Extension = {
      val start = math.max(1, firstLine)
      Libraries.lineNumbers(js.Dynamic.literal(
        formatNumber = ((number: Int) => (number.toLong + start - 1).toString): js.Function1[Int, String]))
    }

    private val editorTheme = Option(config.parent.closest("[data-editor-theme]"))
    private val followsPageTheme = config.parent.closest(".fd-page") != null
    private val themeTarget = editorTheme.orElse(Option.when(followsPageTheme)(dom.document.documentElement))
    private val themeAttribute = if editorTheme.nonEmpty then "data-editor-theme" else "data-theme"

    private def currentTheme(): Extension =
      if themeTarget.exists(_.getAttribute(themeAttribute) == "light") then js.Array[Extension]()
      else Libraries.oneDark

    private def prepare(source: String): String = if isJava then source else source.replace("\t", indent)

    private def text(source: String): js.Any = if isJava then CodeMirrorJavaLineEndings.text(source) else prepare(source)

    /** The document's source: Java's with its line endings as written. */
    private def source(state: State): String = if isJava then CodeMirrorJavaLineEndings.source(state) else state.doc.toString()

    private val flowchart: Extension =
      if config.flowchart.nonEmpty then
        CodeMirrorFlowchartRendering.extension(config.flowchart.get)
      else js.Array[Extension]()

    private val state = Libraries.EditorState.create(js.Dynamic.literal(
      doc = text(initial),
      extensions = js.Array[Extension](flowchart, sharedExtensions(isPython(language)), CodeMirrorHighlighting.extension(editorTheme.nonEmpty),
        if isJava then js.Array[Extension](
          CodeMirrorJavaLineEndings.field.init((_: State) => CodeMirrorJavaLineEndings.parse(initial)),
          CodeMirrorJavaLineEndings.historyEffects, undoHistory.of(Libraries.history()))
        else undoHistory.of(Libraries.history()),
        theme.of(currentTheme()), editorLanguage.of(languageExtension(language)),
        lineNumbers.of(numberGutter(config.firstLineNumber)),
        access.of(accessOf(config.readOnly)),
        lockedRanges.filter(() => programmatic),
        if isPython(language) then indentationRepair(() => programmatic) else js.Array[Extension](),
        config.completions.fold[Extension](js.Array[Extension]())(completion(source, _)),
        Libraries.EditorView.updateListener.of((update: ViewUpdate) => {
          val metadataChanged = isJava &&
            (update.startState.field(CodeMirrorJavaLineEndings.field) ne update.state.field(CodeMirrorJavaLineEndings.field))
          if (update.docChanged || metadataChanged) && !programmatic then {
            val value = source(update.state)
            val changed = !isJava || value != javaSource
            if isJava then javaSource = value
            if changed then config.onDocChange(value)
          }
          if !programmatic then {
            // The reader moves the focus: by unfolding a range, or by placing the cursor.
            val unfolded = update.transactions.toSeq.flatMap(focusing.unfoldedBy)
            val placed = Option.when(update.selectionSet && update.transactions.exists(transaction =>
              transaction.isUserEvent("select")))(update.state.selection.main.head)
            unfolded.lastOption.orElse(placed).foreach(config.onFocusAt)
          }
          val anyFolded = focusing.folded(update.state).nonEmpty
          if anyFolded != folded then {
            folded = anyFolded
            config.onFolded(anyFolded)
          }
        }))))
    private val view = CodeMirror.view(
      js.Dynamic.literal(state = state, parent = config.parent)).createLoadedInstance()

    if isPython(language) then view.dom.addEventListener("focusout", (_: dom.FocusEvent) =>
      // Focus may move within the editor, e.g. to its search field: only leaving it counts.
      js.timers.setTimeout(0)(if !destroyed && !view.hasFocus && !view.state.readOnly then {
        val repairs = indentationRepairs(view.state, keepCursorLines = false)
        if repairs.nonEmpty then view.dispatch(js.Dynamic.literal(changes = repairs, userEvent = "input"))
      }))

    private val themeObserver = if themeTarget.nonEmpty then Some(new dom.MutationObserver((_, _) =>
      if !destroyed then view.dispatch(js.Dynamic.literal(effects = theme.reconfigure(currentTheme()))))) else None
    themeObserver.foreach(_.observe(themeTarget.get,
      new dom.MutationObserverInit {
        attributes = true;
        attributeFilter = js.Array(themeAttribute)
      }))
    private val fontObserver = new dom.MutationObserver((_, _) =>
      if !destroyed then view.requestMeasure())
    fontObserver.observe(config.parent,
      new dom.MutationObserverInit {
        attributes = true;
        attributeFilter = js.Array("style", "class")
      })

    /** The change from `current` to `next` that replaces only what differs between their common start and end, so the
      * cursor and the selection keep their place in text that stays (replacing the whole document moved them).
      */
    private def replacing(current: String, next: String): js.Dynamic = {
      val shorter = math.min(current.length, next.length)
      var start = 0
      while start < shorter && current.charAt(start) == next.charAt(start) do start += 1
      var end = 0
      while end < shorter - start && current.charAt(current.length - 1 - end) == next.charAt(next.length - 1 - end) do end += 1
      js.Dynamic.literal(from = start, to = current.length - end, insert = next.substring(start, next.length - end))
    }

    def setDoc(value: String): Unit = {
      val next = prepare(value.asInstanceOf[js.UndefOr[String]].toOption.filter(_ != null).getOrElse(""))
      if getDoc() == next then return
      programmatic = true
      try {
        if isJava then {
          val withoutHistory = view.state.update(js.Dynamic.literal(effects = undoHistory.reconfigure(js.Array[Extension]())))
          val restored = withoutHistory.state.update(js.Dynamic.literal(
            changes = replacing(withoutHistory.state.doc.toString(), next.split("\r\n|\r|\n", -1).mkString("\n")),
            effects = js.Array[js.Object](CodeMirrorJavaLineEndings.reset.of(CodeMirrorJavaLineEndings.parse(next)),
              diagnostics.effect.of(js.Array[js.Object]()), undoHistory.reconfigure(Libraries.history())),
            annotations = Libraries.Transaction.addToHistory.of(false)))
          view.dispatch(js.Array(withoutHistory, restored))
          javaSource = next
        } else {
          // Like Java: an outside change (restoration, synchronization) starts a new undo history,
          // so undo never brings back text the answer has replaced.
          val withoutHistory = view.state.update(js.Dynamic.literal(effects = undoHistory.reconfigure(js.Array[Extension]())))
          val restored = withoutHistory.state.update(js.Dynamic.literal(
            changes = replacing(withoutHistory.state.doc.toString(), next),
            effects = js.Array[js.Object](diagnostics.effect.of(js.Array[js.Object]()), undoHistory.reconfigure(Libraries.history())),
            annotations = Libraries.Transaction.addToHistory.of(false)))
          view.dispatch(js.Array(withoutHistory, restored))
        }
      } finally programmatic = false
    }

    def getDoc(): String = if isJava then javaSource else view.state.doc.toString()

    /** The entries of a list passed from JavaScript, none for `null` or `undefined`. */
    private def entries(value: js.Array[js.Object]): js.Array[js.Object] =
      if value == null || js.isUndefined(value) then js.Array[js.Object]() else value

    /** Dispatches `effect`, outside the undo history, while the editor exists. */
    private def dispatchOutsideHistory(effect: js.Any): Unit = if !destroyed then
      view.dispatch(js.Dynamic.literal(effects = effect, annotations = Libraries.Transaction.addToHistory.of(false)))

    def setDiagnostics(value: js.Array[js.Object]): Unit =
      view.dispatch(js.Dynamic.literal(effects = diagnostics.effect.of(entries(value))))

    def setChangeMarks(value: js.Array[js.Object]): Unit = dispatchOutsideHistory(changeMarks.effect.of(entries(value)))

    def setLockedRanges(value: js.Array[js.Object]): Unit = dispatchOutsideHistory(lockedRanges.effect.of(entries(value)))

    def setLineNotes(value: js.Array[js.Object]): Unit = dispatchOutsideHistory(lineMarkers.notesEffect.of(entries(value)))

    def setRunFlags(value: js.Array[js.Object]): Unit = dispatchOutsideHistory(lineMarkers.flagsEffect.of(entries(value)))

    def nameAt(x: Double, y: Double): js.UndefOr[js.Dynamic] = if destroyed then js.undefined else
      Option(view.posAtCoords(js.Dynamic.literal(x = x, y = y))).map(_.asInstanceOf[Int])
        .flatMap(position => Option(view.state.wordAt(position)).map(_.asInstanceOf[SelectionRange]))
        .map(word => js.Dynamic.literal(from = word.from, to = word.to, name = view.state.doc.sliceString(word.from, word.to)))
        .fold[js.UndefOr[js.Dynamic]](js.undefined)(found => found)

    def setLink(from: Int, to: Int): Unit = dispatchOutsideHistory(linkMark.effect.of(js.Array(from, to)))

    def lineAt(x: Double, y: Double): js.UndefOr[Int] = if destroyed then js.undefined else
      Option(view.posAtCoords(js.Dynamic.literal(x = x, y = y))).map(position => view.state.doc.lineAt(position.asInstanceOf[Int]).number)
        .fold[js.UndefOr[Int]](js.undefined)(found => found)

    def setStatementMarks(value: js.Array[js.Object]): Unit = dispatchOutsideHistory(statementMarks.effect.of(entries(value)))

    def setFocus(value: js.Any): Unit = dispatchOutsideHistory(focusing.effect.of(value))

    def fold(ranges: js.Array[js.Object]): Unit = if !destroyed then {
      val effects = focusing.fold(view.state, entries(ranges).toSeq.map { range =>
        val found = range.asInstanceOf[js.Dynamic]
        (found.from.asInstanceOf[Int], found.to.asInstanceOf[Int])
      })
      if effects.nonEmpty then view.dispatch(js.Dynamic.literal(effects = js.Array(effects *)))
    }

    def unfold(from: Int, to: Int): Unit = if !destroyed then {
      val effects = focusing.unfold(view.state, from, to)
      if effects.nonEmpty then view.dispatch(js.Dynamic.literal(effects = js.Array(effects *)))
    }

    def unfoldAll(): Unit = unfold(0, view.state.doc.length)

    def setFirstLineNumber(value: Int): Unit = dispatchOutsideHistory(lineNumbers.reconfigure(numberGutter(value)))

    def setReadOnly(readOnly: Boolean): Unit = dispatchOutsideHistory(access.reconfigure(accessOf(readOnly)))

    def focus(): Unit = view.focus()

    def hasFocus(): Boolean = view.hasFocus

    def cursor(): Int = view.state.selection.main.head

    def placeCursor(offset: Int): Unit = if !destroyed then {
      view.dispatch(js.Dynamic.literal(selection = js.Dynamic.literal(anchor = offset.max(0).min(view.state.doc.length)),
        scrollIntoView = true))
      view.focus()
    }

    def revealLine(number: Int): Unit = if !destroyed then {
      val line = view.state.doc.line(number.max(1).min(view.state.doc.lines))
      view.dispatch(js.Dynamic.literal(selection = js.Dynamic.literal(anchor = line.from), scrollIntoView = true))
    }

    def destroy(): Unit = if !destroyed then {
      destroyed = true
      themeObserver.foreach(_.disconnect())
      fontObserver.disconnect()
      view.destroy()
    }
  }
}
