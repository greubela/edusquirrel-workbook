package it.evadid.facades

import it.evadid.facades.internal.CodeMirrorRuntime
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.views.CodeCompletion
import org.scalajs.dom
import upickle.default.ReadWriter

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.annotation.*
import scala.scalajs.js.timers.setTimeout
import scala.util.Try
import org.scalajs.dom.html.Div

object CodeMirror {
  /** The class of the lines [[CodeMirrorHandle.setStatementMarks]] marks as `kind` (such as `chosen`). */
  def statementMarkClass(kind: String): String = s"cm-edusquirrel-statement--$kind"

  private[evadid] object Api {
    type Extension = js.Any

    @js.native trait Text extends js.Object {
      val lines: Int = js.native
      val length: Int = js.native

      def line(number: Int): Line = js.native

      def lineAt(position: Int): Line = js.native

      def sliceString(from: Int, to: Int): String = js.native

      override def toString(): String = js.native
    }

    @js.native trait Line extends js.Object {
      val from: Int = js.native
      val to: Int = js.native
      val number: Int = js.native
    }

    @js.native
    @JSGlobal("EduSquirrelCodeMirrorLibraries.GutterMarker")
    class GutterMarker extends js.Object {
      def eq(other: GutterMarker): Boolean = js.native

      def toDOM(view: View): dom.Element = js.native
    }

    @js.native
    @JSGlobal("EduSquirrelCodeMirrorLibraries.WidgetType")
    class WidgetType extends js.Object {
      def eq(other: WidgetType): Boolean = js.native

      def toDOM(view: View): dom.Element = js.native
    }

    @js.native trait Changes extends js.Object {
      def mapPos(pos: Int, association: Int, mode: Int): Int | Null = js.native

      val invertedDesc: Changes = js.native

      def iterChangedRanges(callback: js.Function4[Int, Int, Int, Int, Unit]): Unit = js.native
    }

    @js.native trait Effect[A] extends js.Object {
      def is[B](kind: EffectType[B]): Boolean = js.native

      val value: A = js.native
    }

    @js.native trait EffectType[A] extends js.Object {
      def of(value: A): Effect[A] = js.native
    }

    @js.native trait Field[A] extends js.Object {
      def init(create: js.Function1[State, A]): Extension = js.native
    }

    @js.native trait Facet[A] extends js.Object {
      def of(value: A): Extension = js.native
    }

    @js.native trait AnnotationType[A] extends js.Object {
      def of(value: A): js.Object = js.native
    }

    @js.native trait SelectionRange extends js.Object {
      val from: Int = js.native
      val to: Int = js.native
      val head: Int = js.native
      val empty: Boolean = js.native
    }

    @js.native trait Selection extends js.Object {
      val main: SelectionRange = js.native
      val ranges: js.Array[SelectionRange] = js.native
    }

    @js.native trait State extends js.Object {
      val doc: Text = js.native
      val selection: Selection = js.native
      val readOnly: Boolean = js.native

      def field[A](field: Field[A]): A = js.native

      def update(specs: js.Object*): Transaction = js.native

      /** The word around `position`, if there is one. */
      def wordAt(position: Int): SelectionRange | Null = js.native
    }

    /** What a completion source is asked at: the state and the cursor's position in it. */
    @js.native trait CompletionContext extends js.Object {
      val state: State = js.native
      val pos: Int = js.native
      val explicit: Boolean = js.native

      /** The text before the cursor matching `pattern` (anchored at the cursor) as `{from, to, text}`, if it matches. */
      def matchBefore(pattern: js.RegExp): SelectionRange | Null = js.native
    }

    @js.native trait Transaction extends js.Object {
      val startState: State = js.native
      val state: State = js.native
      val newDoc: Text = js.native
      val changes: Changes = js.native
      val effects: js.Array[Effect[js.Any]] = js.native
      val docChanged: Boolean = js.native
      val reconfigured: Boolean = js.native

      def isUserEvent(event: String): Boolean = js.native
    }

    @js.native trait ViewUpdate extends js.Object {
      val startState: State = js.native
      val state: State = js.native
      val view: View = js.native
      val docChanged: Boolean = js.native
      val viewportChanged: Boolean = js.native
      val selectionSet: Boolean = js.native
      val focusChanged: Boolean = js.native
      val heightChanged: Boolean = js.native
      val geometryChanged: Boolean = js.native
      val transactions: js.Array[Transaction] = js.native
    }

    @js.native trait VisibleRange extends js.Object {
      val from: Int = js.native
      val to: Int = js.native
    }

    /** A line's vertical extent: measured where it was drawn, estimated elsewhere. A line with block widgets is
      * a composite whose `type` lists its parts: the text (type 0) and each widget.
      */
    @js.native trait BlockInfo extends js.Object {
      val top: Double = js.native
      val height: Double = js.native
      val `type`: Int | js.Array[BlockInfo] = js.native
      val widget: WidgetType | Null = js.native
    }

    @js.native trait View extends js.Object {
      val state: State = js.native
      val dom: Div = js.native
      val visibleRanges: js.Array[VisibleRange] = js.native
      val hasFocus: Boolean = js.native

      def lineBlockAt(position: Int): BlockInfo = js.native

      /** The document position at the screen coordinates `{x, y}`, if they are within the text. */
      def posAtCoords(coordinates: js.Object): Int | Null = js.native

      val defaultLineHeight: Double = js.native

      def dispatch(spec: js.Object): Unit = js.native

      def dispatch(transactions: js.Array[Transaction]): Unit = js.native

      def focus(): Unit = js.native

      def requestMeasure(): Unit = js.native

      def destroy(): Unit = js.native
    }

    @js.native trait DecorationSet extends js.Object {
      def map(changes: Changes): DecorationSet = js.native

      /** The number of decorations in the set. */
      def size: Int = js.native
    }

    @js.native trait Decoration extends js.Object {
      def range(from: Int): js.Object = js.native

      def range(from: Int, to: Int): js.Object = js.native
    }

    @js.native trait SyntaxNode extends js.Object {
      val name: String = js.native
      val from: Int = js.native
      val to: Int = js.native
      val parent: SyntaxNode | Null = js.native
    }

    @js.native trait SyntaxTree extends js.Object {
      def resolveInner(pos: Int, side: Int): SyntaxNode = js.native

      def iterate(config: js.Object): Unit = js.native
    }

    @js.native
    @JSGlobal("EduSquirrelCodeMirrorLibraries.Compartment")
    class Compartment extends js.Object {
      def of(extension: Extension): Extension = js.native

      def reconfigure(extension: Extension): js.Object = js.native
    }

    @js.native
    @JSGlobal("EduSquirrelCodeMirrorLibraries.EditorView")
    class EditorView(config: js.Object) extends View

    @js.native
    @JSGlobal("EduSquirrelCodeMirrorLibraries")
    object Libraries extends js.Object {
      val EditorState: StateFactory = js.native
      val EditorView: ViewFactory = js.native
      val StateEffect: EffectFactory = js.native
      val StateField: FieldFactory = js.native
      val Text: TextFactory = js.native
      val MapMode: MapModeFactory = js.native
      val Transaction: TransactionFactory = js.native
      val Decoration: DecorationFactory = js.native
      val ViewPlugin: PluginFactory = js.native
      val invertedEffects: Facet[js.Function1[Transaction, js.Array[js.Object]]] = js.native
      val keymap: Facet[js.Array[js.Object]] = js.native
      val indentUnit: Facet[String] = js.native
      val defaultKeymap: js.Array[js.Object] = js.native
      val historyKeymap: js.Array[js.Object] = js.native
      val foldKeymap: js.Array[js.Object] = js.native
      val searchKeymap: js.Array[js.Object] = js.native
      val closeBracketsKeymap: js.Array[js.Object] = js.native
      val defaultHighlightStyle: js.Object = js.native
      val oneDark: Extension = js.native
      val MySQL: js.Object = js.native

      def history(): Extension = js.native

      def indentLess(target: js.Object): Boolean = js.native

      def indentMore(target: js.Object): Boolean = js.native

      def lineNumbers(config: js.Object = js.native): Extension = js.native

      def highlightActiveLineGutter(): Extension = js.native

      def drawSelection(): Extension = js.native

      def foldGutter(): Extension = js.native

      def indentOnInput(): Extension = js.native

      def closeBrackets(): Extension = js.native

      /** Completion as typed, from the sources in `config.override`, with its own keymap (Enter, arrows, Escape). */
      def autocompletion(config: js.Object): Extension = js.native

      def bracketMatching(): Extension = js.native

      def highlightActiveLine(): Extension = js.native

      def highlightSelectionMatches(): Extension = js.native

      def indentationMarkers(config: js.Object): Extension = js.native

      def syntaxHighlighting(style: js.Object, config: js.Object): Extension = js.native

      def syntaxTree(state: State): SyntaxTree = js.native

      def python(): Extension = js.native

      def cpp(): Extension = js.native

      def javascript(): Extension = js.native

      def java(): Extension = js.native

      /** The line-by-line mode for Scala, which has no parser of its own in CodeMirror. */
      val scala: js.Object = js.native

      val StreamLanguage: StreamLanguageFactory = js.native
      /** Ranges to fold, asked for a line's start and end, in languages whose mode builds no tree. */
      val foldService: Facet[js.Function3[State, Int, Int, js.Any]] = js.native

      /** The bracket that closes or opens the one at `position`, searching in direction `dir`. */
      def matchBrackets(state: State, position: Int, dir: Int): BracketMatch | Null = js.native

      def sql(config: js.Object): Extension = js.native

      def gutter(config: js.Object): Extension = js.native
    }

    @js.native trait StateFactory extends js.Object {
      def create(config: js.Object): State = js.native

      val tabSize: Facet[Int] = js.native

      val readOnly: Facet[Boolean] = js.native

      /** Filters of document changes: `true` keeps a transaction's changes, `false` drops them, an array `[from, to, …]`
        * drops those within its ranges.
        */
      val changeFilter: Facet[js.Function1[Transaction, js.Any]] = js.native

      /** Filters of transactions: return the transaction itself, or it and further specs (`sequential` ones refer to
        * the document after it), which skip the change filters.
        */
      val transactionFilter: Facet[js.Function1[Transaction, js.Any]] = js.native
    }

    @js.native trait StreamLanguageFactory extends js.Object {
      def define(mode: js.Object): Extension = js.native
    }

    @js.native trait BracketMatch extends js.Object {
      val end: js.UndefOr[VisibleRange] = js.native
    }

    @js.native trait ViewFactory extends js.Object {
      val decorations: DecorationsFacet = js.native
      val editorAttributes: Facet[js.Object] = js.native
      val updateListener: Facet[js.Function1[ViewUpdate, Unit]] = js.native
      val inputHandler: Facet[js.Function4[View, Int, Int, String, Boolean]] = js.native
      val editable: Facet[Boolean] = js.native
    }

    @js.native trait DecorationsFacet extends js.Object {
      def from(field: Field[DecorationSet]): Extension = js.native
    }

    @js.native trait EffectFactory extends js.Object {
      def define[A](config: js.Object = js.native): EffectType[A] = js.native
    }

    @js.native trait FieldFactory extends js.Object {
      def define[A](config: js.Object): Field[A] = js.native
    }

    @js.native trait TextFactory extends js.Object {
      def of(lines: js.Array[String]): Text = js.native
    }

    @js.native trait MapModeFactory extends js.Object {
      val TrackAfter: Int = js.native
    }

    @js.native trait TransactionFactory extends js.Object {
      val addToHistory: AnnotationType[Boolean] = js.native
    }

    @js.native trait DecorationFactory extends js.Object {
      val none: DecorationSet = js.native

      def line(config: js.Object): Decoration = js.native

      def mark(config: js.Object): Decoration = js.native

      def widget(config: js.Object): Decoration = js.native

      def set(ranges: js.Array[js.Object], sort: Boolean): DecorationSet = js.native
    }

    @js.native trait PluginFactory extends js.Object {
      def define(create: js.Function1[View, js.Object], config: js.Object): Extension = js.native
    }

    def available: Boolean = {
      val value = js.Dynamic.global.globalThis.selectDynamic("EduSquirrelCodeMirrorLibraries")
      !js.isUndefined(value) && value != null
    }
  }

  @js.native
  trait CodeMirrorHandle extends js.Object {
    def setDoc(value: String): Unit = js.native

    def getDoc(): String = js.native

    def setDiagnostics(diagnostics: js.Array[js.Object]): Unit = js.native

    /** Marks of uncommitted changes, each `{from, to, kind}` with `kind` `added`, `removed` or `changed`. */
    def setChangeMarks(marks: js.Array[js.Object]): Unit = js.native

    /** Ranges the reader may not change, each `{from, to}`, shown as locked; programmatic changes ([[setDoc]]) apply. */
    def setLockedRanges(ranges: js.Array[js.Object]): Unit = js.native

    /** Notes in the marker gutter, each `{line, message}`; a line's notes share one warning sign. */
    def setLineNotes(notes: js.Array[js.Object]): Unit = js.native

    /** Green flags in the marker gutter, each `{line, title, label, icon, description, warning, disabled}`: a button
      * carrying its line as `data-line`, whose clicks the host handles, first on its line; a nonempty `warning` joins the
      * line's notes.
      */
    def setRunFlags(flags: js.Array[js.Object]): Unit = js.native

    /** The word at the screen point (`clientX`, `clientY`) as `{from, to, name}`, if there is one there. */
    def nameAt(x: Double, y: Double): js.UndefOr[js.Dynamic] = js.native

    /** Marks `[from, to)` as a link, its class `cm-edusquirrel-link`; an empty range removes the mark. */
    def setLink(from: Int, to: Int): Unit = js.native

    /** The 1-based line at the screen point (`clientX`, `clientY`), if the point lies on the document's text. */
    def lineAt(x: Double, y: Double): js.UndefOr[Int] = js.native

    /** Marks statements on their whole lines, each `{startLine, endLine, kind}` with `kind` `hovered`, `chosen` or
      * `executed` (class `cm-edusquirrel-statement--<kind>`); the set replaces the previous marks.
      */
    def setStatementMarks(marks: js.Array[js.Object]): Unit = js.native

    /** The focused range `{from, to}`: lines outside it are shown faint (`cm-edusquirrel-unfocused`); `null` shows all
      * lines alike. It moves with the text until the next set.
      */
    def setFocus(range: js.Any): Unit = js.native

    /** Folds within each extent `{from, to}` (a function) the first range CodeMirror folds there, as its fold gutter does. */
    def fold(extents: js.Array[js.Object]): Unit = js.native

    /** Unfolds the folded ranges meeting `[from, to]`. */
    def unfold(from: Int, to: Int): Unit = js.native

    def unfoldAll(): Unit = js.native

    def setFirstLineNumber(value: Int): Unit = js.native

    /** Whether the reader can change the document; programmatic changes ([[setDoc]]) apply either way. */
    def setReadOnly(readOnly: Boolean): Unit = js.native

    def focus(): Unit = js.native

    def hasFocus(): Boolean = js.native

    /** The main cursor's offset in the document. */
    def cursor(): Int = js.native

    /** Moves the cursor to `offset` (within the document), scrolls it into view and focuses the editor. */
    def placeCursor(offset: Int): Unit = js.native

    /** Scrolls line `number` (within the document) into view without moving the focus. */
    def revealLine(number: Int): Unit = js.native

    def destroy(): Unit = js.native
  }

  final case class FlowchartSlice(image: String, width: Double, height: Double,
      top: Double, span: Double, x: Double = 0) derives ReadWriter

  final case class FlowchartRow(slices: List[FlowchartSlice], title: String = "") derives ReadWriter

  /** `minLineHeights`: the height in pixels each line (0: the header line) needs at least for its rows. */
  final case class Flowchart(width: Double, rows: Map[Int, FlowchartRow], minLineHeights: Map[Int, Double] = Map.empty)
    derives ReadWriter

  object Flowchart {
    val empty: Flowchart = Flowchart(1, Map.empty)
  }

  final case class EditorConfig(
      parent: dom.Element,
      doc: String = "",
      onDocChange: String => Unit = _ => (),
      language: ProgrammingLanguage = AppLanguage.Python,

      /** The chart of a source drawn for its lines' heights in pixels: line `n` at index `n`, and at index 0 the
        * non-editable header line above the first, shown while the chart draws on it.
        */
      flowchart: Option[(String, Seq[Double]) => Future[Flowchart]] = None,
      firstLineNumber: Int = 1,

      /** Shows the document without letting the reader change it, until [[CodeMirrorHandle.setReadOnly]] allows it. */
      readOnly: Boolean = false,

      /** The members offered at an offset of the document as written (its source, [[CodeMirrorHandle.getDoc]]); offered
        * as typed and on Ctrl+Space, for the word before the cursor.
        */
      completions: Option[(String, Int) => Future[Seq[CodeCompletion]]] = None,

      /** Where the reader moves the focus: the start of a range they unfold, or the cursor they place. */
      onFocusAt: Int => Unit = _ => (),

      /** Whether any range is folded, each time that changes. */
      onFolded: Boolean => Unit = _ => ()
  )

  /** Only the external browser API crosses this JavaScript boundary. */
  private[facades] trait JavaScriptEditorConfig extends js.Object {
    val parent: dom.Element
    val doc: js.UndefOr[String]
    val language: js.UndefOr[String]
    val onDocChange: js.UndefOr[js.Function1[String, Unit]]
    val flowchart: js.UndefOr[js.Function2[String, js.Array[Double], js.Promise[js.Object]]]
    val firstLineNumber: js.UndefOr[Int]
  }

  private[evadid] def inBackground[A](work: => A): Future[A] = {
    val result = Promise[A]()
    setTimeout(0) {
      result.complete(Try(work))
    }
    result.future
  }

  /** The vendored module: its exports become the libraries the runtime reads. A slow import that missed its deadline
    * stays in the browser's module cache, so the next attempt is quick.
    */
  private lazy val runtime = NativeRuntime(
    Seq(NativeResource.Module(FetchFromRemote.resourceUrl("programs/20270102CodeMirror/codemirror.js"), deadlineMillis = 15000)),
    () => Api.available, results => results.headOption.filter(_ => !Api.available).foreach { module =>
      val libraries = js.Dynamic.literal()
      js.Object.keys(module.asInstanceOf[js.Object]).foreach(key => libraries.updateDynamic(key)(module.asInstanceOf[js.Dynamic].selectDynamic(key)))
      js.Dynamic.global.globalThis.updateDynamic("EduSquirrelCodeMirrorLibraries")(libraries)
      CodeMirrorRuntime.publish()
    })

  def preload(): Future[Unit] = runtime.preload()

  def editor(config: => EditorConfig): ExternalDependency[CodeMirrorHandle] =
    runtime.dependency(CodeMirrorRuntime.createEditor(config))

  private[evadid] def view(config: js.Object): ExternalDependency[Api.View] =
    runtime.dependency(new Api.EditorView(config))


}
