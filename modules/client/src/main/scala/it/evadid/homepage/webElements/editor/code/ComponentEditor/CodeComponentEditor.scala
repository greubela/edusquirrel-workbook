package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.EditorAppearance
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaClassDiagramControls, EvaConfigControls, EvaEditorContext, EvaEditorTab, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{structureButtonsShownVar, codeMirrorConfigVar, modeVar, privateMembersShownVar}
import it.evadid.util.logging.Logger
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.vm.editing.{CommitSize, SourceDiff, UncommittedChanges}
import it.evadid.workbook.interactions.programming.ProgramTransformations
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Edits a structured answer of `language` (Java or Python) by its components: its classes as a UML diagram in Eva's
  * class diagram tab, and the selection in the language's function editor or class editor, or the full source. The
  * editors and the diagram observe the same answer Var. Its modes are Eva toolbar controls, the diagram's contents
  * Eva settings; both and the CodeMirror settings are `config`.
  *
  * The editors edit the answer's sources as shown ([[state]]); the answer commits them by size
  * ([[it.evadid.vm.editing.CommitSize]]): what reads completely about a second after the last change, everything up to
  * unreadable statements when the editor is left or the page hidden (Eva also commits before switching language or
  * running). Until then the changes are a TEMPORARY answer, which grading and syncing skip.
  */
final class CodeComponentEditor[S](
    language: CodeComponentLanguage[S],
    logger: Logger,
    answer: Var[S],
    loadingLabel: Signal[String],
    reference: Option[() => Element] = None,
    appearance: Option[EditorAppearance] = None,
    config: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil),
    environment: ProgrammingEnvironment = ProgrammingEnvironment.all,
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    /** What reading the committed answer into the shared tree changes, recorded for its last MAJOR answer. */
    transformations: Signal[Option[ProgramTransformations]] = Val(None),
    humanLanguage: Signal[HumanLanguage] = Val(English)
)(using programming: S <:< ProgrammingState) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls with EvaClassDiagramControls {
  import CodeComponentEditor.*
  import CodeComponentNavigation.isFunction
  private val labels = language.labels
  private val sources = language.sources

  /** The answer's sources as the editors show and change them, committed or not. Committing does not change them, so
    * the editors do not reload their text (which could drop keystrokes not yet written).
    */
  val state: Var[S] = answer.zoomLazy(sources.edited)((current, view) => sources.withEdited(current, view)).distinct

  /** Commits what is uncommitted up to `upTo`; an answer without such changes is left as it is. */
  private def commit(upTo: CommitSize): Unit = {
    val current = answer.now()
    val next = sources.committed(current, upTo)
    if next != current then answer.set(next)
  }

  private val diagramModel = state.signal.map(language.diagram)
  private val analysis = analyzer.statusOf(state.signal.map(programming), environment)
  /** What the program uses without defining it: the libraries are the answer's own dependencies, so they stay shown while
    * the program does not compile; its unknown dependency comes from the worker's analysis, whose last result stays
    * while the next is pending.
    */
  private val externalClasses = state.signal.map(current => KnownDependencies.providedIn(programming(current).availableDependencies, environment))
    .distinct.combineWith(ProgramAnalyzer.latest(analysis, Option.empty[BeUnknownDependency])(_.unknownDependency))
    .map(language.external)
  /** Located warnings (unknown dependencies, unreadable statements), only while the analysis describes the current source. */
  private[code] val warnings = analysis.combineWith(labels.warnings.all).map {
    case (ProgramAnalyzer.Status.Ready(result), texts) => result.warnings.map(warning =>
      CodeMirrorEditor.mark(warning, texts(warning.kind).replace("{name}", warning.subject)))
    case _ => Nil
  }
  /** The uncommitted changes and the unreadable code among them, computed in a Future at most once per second while the
    * answer changes ([[uncommittedIntervalMillis]]), the last one after the changes stop.
    */
  private val settled: Signal[Settled] = answer.signal.changes.throttle(uncommittedIntervalMillis, leading = false)
    .flatMapSwitch(current => EventStream.fromFuture(Future(settledOf(current))))
    .startWith(settledOf(answer.now()))
  private val uncommitted: Signal[UncommittedChanges] = settled.map(_.changes)
  private def settledOf(current: S): Settled = {
    val (committed, shown) = (sources.sources(current), sources.sources(sources.edited(current)))
    Settled(UncommittedChanges.of(sources.language, committed, shown),
      if committed == shown then identity else SourceDiff.shownLine(UncommittedChanges.text(committed), UncommittedChanges.text(shown)))
  }
  /** What switching editors or languages changes, in the gutter at the first shown line of each replaced element. */
  private val transformationNotes: Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    transformations.combineWith(settled, humanLanguage, labels(Key.Transformation)).map((found, current, human, text) =>
      found.toSeq.flatMap(_.transformations).map(transformation => CodeMirrorEditor.Diagnostic(current.shownLine(transformation.line),
        message = text.replace("{description}", transformation.description.getInLanguage(human)))))
  /** Unreadable code among the uncommitted changes, underlined. */
  private val unreadable = uncommitted.combineWith(labels(Key.Unreadable)).map((changes, text) => changes.unreadable.map(region =>
    CodeMirrorEditor.Diagnostic(region.start.line, Some(region.end.line), Some(region.start.column - 1), Some(region.end.column - 1), text, "error")))
  /** Marks of the printed program; the fragment editors show those within their fragment. */
  private lazy val marks = diagnostics.combineWith(warnings, unreadable).map(_ ++ _ ++ _)
  /** Whether every source closes its brackets, strings and comments, so that its declarations can be read. */
  private val structureReady = state.signal.map(current => sources.sources(current).forall((_, code) => sources.balanced(code))).distinct

  private val umlConfig = config.signal.map(_.umlConfig).distinct
  private val structureButtonsShown = umlConfig.map(_.showStructureButtons).distinct
  private val editorConfig = config.codeMirrorConfigVar

  private def editableDiagram(): UmlClassDiagram = language.diagram(state.now()).editable
  private val navigation = CodeComponentNavigation(config.modeVar, language.entryPoint(state.now()), () => editableDiagram())
  /** The dialogs' edits (adding classes and members, deleting) are single actions: what reads completely commits at once. */
  private val structured: Var[S] = answer.zoomLazy(sources.edited)((current, view) =>
    sources.committed(sources.withEdited(current, view), CommitSize.Easy))
  private val structure = language.structure(structured, navigation.choose, structureButtonsShown)

  private def actionButton(action: CodeComponentLanguage.Action, modifiers: Modifier[HtmlElement]*): Element =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- action.label, onClick --> (_ => action.run()), modifiers)

  private val diagram = UmlStructureSelector(diagramModel.combineWith(externalClasses).map(_.including(_)), navigation.highlighted, navigation.choose,
    classFooter = umlClass => div(
      children <-- navigation.highlighted.map(_.filter(key => key.className == umlClass.name && isFunction(key))).combineWith(structureButtonsShown)
        .map((selected, shown) => if shown then selected.toSeq.flatMap(structure.functionActions(umlClass, _)).map(actionButton(_)) else Nil),
      children <-- structureButtonsShown.map(shown => if shown then structure.addMembers(umlClass).map(actionButton(_, disabled <-- structureReady.map(!_))) else Nil)),
    trailing = child.maybe <-- structureButtonsShown.map(shown => Option.when(shown)(
      actionButton(structure.addClass, cls := "uml-add-class", disabled <-- structureReady.map(!_)))),
    showPrivateMembers = umlConfig.map(_.shouldShowPrivateMembers),
    labels = labels.uml)
  private val functionEditor = language.functionEditor(logger, state, loadingLabel, editorConfig, marks)
  private val classEditor = language.classEditor(logger, state, loadingLabel, editorConfig, marks)
  private val source = state.zoomLazy(sources.printed)((current, text) => language.parse(text, current)).distinct
  /** Where the full source continues after a draft widened into it. */
  private val sourceCaret = Var(Option.empty[Int])
  private lazy val sourceEditor = CodeMirrorEditor(logger, source, language = sources.language, config = editorConfig,
    diagnostics = marks, loadingLabel = loadingLabel, caret = sourceCaret,
    // The program text in the order editors locate fragments; Python's printed program may put imports first.
    lineNotes = transformationNotes,
    changeMarks = uncommitted.combineWith(state.signal).map((changes, current) =>
      if sources.printed(current) != UncommittedChanges.text(sources.sources(current)) then Nil
      else changes.spans.map(span => CodeMirrorEditor.ChangeMark(span.shown.start.offset, span.shown.end.offset, span.kind))),
    sameSource = (left, right) => left == right || { val current = state.now(); language.parse(left, current) == language.parse(right, current) })

  private val presentation = appearance.getOrElse(new EditorAppearance)

  private val panel: Signal[Panel] =
    navigation.mode.combineWith(navigation.selection, functionEditor.located.combineWith(classEditor.located)).map {
      case (Mode.Program, _, _) => Panel.Source
      case (Mode.Function, Some(key), (true, _)) if isFunction(key) => Panel.Function
      case (Mode.Class, Some(_), (_, true)) => Panel.Class
      case _ => Panel.Empty
    }.distinct

  override def dismissOnOutsideClick: Boolean = false

  /** Points the editors at a diagram selection: its class, and the function if one is selected. */
  private def open(key: UmlEntityKey): Unit = {
    val current = state.now()
    language.diagram(current).sourceKey(key).foreach { className =>
      classEditor.select(className)
      key.member.filter(_.kind == UmlEntityKind.Attribute).foreach(member => structure.chooseAttribute(className, member.name))
      if isFunction(key) then language.function(current, key).fold(functionEditor.clear())(functionEditor.select)
    }
  }

  /** Shows a draft that outgrew the editor of `mode` in the next wider mode, continuing at the same place. */
  private def widen(from: FragmentCodeEditor[S, ?], mode: Mode, scope: Scope): Unit = {
    // The next editor receives the cursor before the switch mounts it.
    from.printedCursor.foreach(offset => if mode == Mode.Function && scope == Scope.Owner then classEditor.placeCursor(offset)
      else sourceCaret.set(Some(offset)))
    navigation.widen(mode, scope)
  }

  /** The class diagram for Eva's class diagram tab, its classes on top of each other; choosing an entry opens it here. */
  override def classDiagram: Element =
    navTag(aria.label <-- labels.navigation, cls := "class-diagram-tab",
      p(cls := "java-function-editor__section-hint", child.text <-- labels(Key.ClassDiagramHint)),
      // A disabled fieldset disables the diagram's buttons while the source has unfinished brackets or comments.
      fieldSet(cls := "java-component-editor__diagram", disabled <-- structureReady.map(!_),
        diagram.getDomElement()),
      child.maybe <-- diagramModel.map(_.editable.classes.isEmpty).distinct.map(empty => Option.when(empty)(
        div(cls := "java-function-editor__empty-diagram",
          strong(child.text <-- labels(Key.NoClasses)), span(child.text <-- labels(Key.NoClassesHint))))))

  private def heading(view: Panel, key: Option[UmlEntityKey], texts: Map[Key, String], sourceHeading: String): String = view match {
    case Panel.Source => sourceHeading
    case Panel.Function => key.fold("")(language.heading(_, ofFunction = true))
    case Panel.Class => key.fold("")(language.heading(_, ofFunction = false))
    case Panel.Empty => texts(Key.SelectionHeading)
  }

  private def renderWorkspace(): Element =
    div(cls := "java-function-editor__workspace",
      div(cls := "java-function-editor__workspace-heading",
        div(h3(cls := "java-function-editor__section-title",
            child.text <-- panel.combineWith(navigation.selection, labels.all, labels.sourceHeading).map(heading)),
          p(cls := "java-function-editor__section-hint", child.text <-- labels(Key.EditsKept))),
        span(cls := "java-function-editor__sync sr-only", role := "status", aria.live := "polite",
          child.text <-- labels.select(panel)(_.status))),
      div(cls := "java-function-editor__editor-panel",
        child <-- panel.map {
          case Panel.Source => div(cls := "java-function-editor__source", sourceEditor.getDomElement())
          case Panel.Function => functionEditor.getDomElement()
          case Panel.Class => classEditor.getDomElement()
          case Panel.Empty => div(cls := "java-function-editor__editor-placeholder",
            strong(child.text <-- labels(Key.ChooseEntry)),
            span(child.text <-- labels(Key.ChooseEntryHint)))
        },
        span(cls <-- structureReady.map(if _ then "java-function-editor__draft-warning java-function-editor__draft-warning--hidden"
            else "java-function-editor__draft-warning"),
          child.text <-- labels(Key.DraftWarning))))

  /** Mode choices on the toolbar; Eva then shows the class diagram. */
  private val modeChoices = new EventBus[Unit]
  override def diagramRequests: EventStream[Unit] = modeChoices.events

  /** The mode tabs. */
  override lazy val toolbarControls: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.segments(labels.modes, "tablist", Mode.values.toSeq.map { choice =>
      button(typ := "button", role := "tab", modeIcon(choice).element, span(child.text <-- labels(modeLabel(choice))),
        aria.selected <-- navigation.mode.map(_ == choice),
        disabled <-- structureReady.map(ready => !ready && choice != Mode.Program),
        onClick --> (_ => { navigation.switchTo(choice); modeChoices.emit(()) })) }))

  /** Every option of `config`: the mode (as the toolbar sets it, but without leaving the settings), the class
    * diagram's private members and adding buttons, and the fragment editors' flowchart.
    */
  override def configControls: Element = {
    def shownOrHidden(name: String, key: Key, value: Var[Boolean]) =
      EvaConfigControls.switch(name, labels(key), value, labels(Key.Shown), labels(Key.Hidden))
    div(
      EvaConfigControls.choice("mode", labels.modes, navigation.mode, Mode.values.toSeq.map(mode => mode -> labels(modeLabel(mode))),
        navigation.switchTo, mode => structureReady.map(_ || mode == Mode.Program)),
      shownOrHidden("private-members", Key.PrivateMembers, config.privateMembersShownVar),
      shownOrHidden("structure-buttons", Key.StructureButtons, config.structureButtonsShownVar),
      shownOrHidden("flowchart", Key.FlowchartGutter,
        editorConfig.zoomLazy(_.showFlowchartGutter)((current, shown) => current.copy(showFlowchartGutter = shown))))
  }

  /** The editors follow the selection; the selection follows the function edited in Function Mode, and the mode
    * widens to show a draft that holds several declarations.
    */
  private val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(ctx => presentation.watch(ctx.owner)),
    uncommitted --> functionEditor.uncommitted.writer,
    uncommitted --> classEditor.uncommitted.writer,
    transformationNotes --> functionEditor.lineNotes.writer,
    transformationNotes --> classEditor.lineNotes.writer,
    answer.signal.changes.debounce(commitDelayMillis) --> (_ => commit(CommitSize.Easy)),
    documentEvents(_.onVisibilityChange).filter(_ => dom.document.hidden) --> (_ => commit(CommitSize.Unreadable)),
    // After the fragment editors have written what they still buffer (they write in a Future of their own unmount).
    onUnmountCallback(_ => Future.unit.flatMap(_ => Future(commit(CommitSize.Unreadable)))),
    navigation.selection --> (_.foreach(open)),
    functionEditor.targetInAnswer --> (_.foreach((function, program) => navigation.follow(language.functionKey(program, function)))),
    functionEditor.widened.changes.collect { case Some(scope) => scope } --> (widen(functionEditor, Mode.Function, _)),
    classEditor.widened.changes.collect { case Some(scope) => scope } --> (widen(classEditor, Mode.Class, _)),
  )

  override def getDomElement(): Element =
    div(
      cls := s"java-function-based-editor ${language.css} editor-appearance" +
        (if reference.isDefined then " java-function-based-editor--with-reference" else ""),
      dataAttr("editor-theme") <-- presentation.theme,
      binders,
      renderWorkspace(),
      reference.fold[Modifier[HtmlElement]](emptyMod) { renderReference =>
        asideTag(cls := "java-function-editor__reference", aria.label <-- labels(Key.TaskReference), renderReference())
      },
      structure.dialog)
}

object CodeComponentEditor {
  /** The uncommitted changes of an answer, and where each committed line is shown. */
  private final case class Settled(changes: UncommittedChanges, shownLine: Int => Int)

  /** The pause in typing after which changes that read completely commit. */
  val commitDelayMillis: Int = 1000
  /** How often, at most, the marks of uncommitted changes follow a changing answer. */
  val uncommittedIntervalMillis: Int = 1000

  private enum Panel(val status: Key) {
    case Function extends Panel(Key.ViewFunction)
    case Class extends Panel(Key.ViewClass)
    case Source extends Panel(Key.ViewSource)
    case Empty extends Panel(Key.ViewEmpty)
  }

  private def modeIcon(mode: Mode): UiIcon = mode match {
    case Mode.Function => UiIcon.Function
    case Mode.Class => UiIcon.Classes
    case Mode.Program => UiIcon.Source
  }

  private def modeLabel(mode: Mode): Key = mode match {
    case Mode.Function => Key.ModeFunction
    case Mode.Class => Key.ModeClass
    case Mode.Program => Key.ModeFull
  }

  /** The Eva tab of `tabLanguage`, editing the answer as `S` (its `view` of Eva's answer) with `componentLanguage`. */
  def evaTab[S](tabLanguage: ProgrammingLanguage, tabCss: String, view: Var[ProgrammingState] => Var[S],
      componentLanguage: EvaEditorContext => CodeComponentLanguage[S])(using S <:< ProgrammingState): EvaEditorTab = new EvaEditorTab {
    override val language: ProgrammingLanguage = tabLanguage
    override val css: String = tabCss
    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      val context = binding.context
      CodeComponentEditor(componentLanguage(context), context.logger, view(binding.answer), context.loading,
        appearance = Some(context.appearance), config = binding.fractionalConfig, diagnostics = context.conversionDiagnostics,
        environment = context.environment.programming, transformations = context.environment.transformations,
        humanLanguage = context.environment.humanLanguage)
    }
  }
}
