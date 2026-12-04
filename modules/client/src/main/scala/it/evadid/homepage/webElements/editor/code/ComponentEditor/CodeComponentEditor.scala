package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.EditorAppearance
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaClassDiagramControls, EvaCommitControls, EvaConfigControls, EvaConversionController, EvaEditorContext, EvaEditorTab, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramAnalyzer, ProgramRunState}
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{structureButtonsShownVar, codeMirrorConfigVar, modeVar, privateMembersShownVar}
import it.evadid.util.logging.Logger
import it.evadid.vm.conversion.{ConversionChange, MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.vm.editing.commits.ProgramCommits
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue


/** Edits a structured answer of `language` (Java or Python) by its components: its classes as a UML diagram in Eva's
  * class diagram tab, and the selection in the language's function editor or class editor, or the full source. The
  * editors and the diagram observe the editor's own [[state]]. Its modes are Eva toolbar controls, the diagram's
  * contents Eva settings; both and the CodeMirror settings are `config`.
  *
  * The editors change only the drafts of [[state]] ([[CodeComponentEditorState]]); nothing reaches the central
  * `answer` until a commit ([[ProgramCommits]]): automatically `commitDelay` (a second) after the last change,
  * for the drafts that read completely without rewriting code, and forced, up to unreadable statements, on Ctrl+S, the
  * commit button, switching the mode or entry, `commitRequests` (running, grading, switching languages), hiding the page
  * and unmounting. A commit is written as `answer` (MAJOR) when no drafts are left, else as `partialAnswer` (MINOR),
  * and only while the answer is still the one the drafts were made on; an outside change of the answer rebases the
  * drafts. An opened Python answer is written once in definition order as `temporaryAnswer` where that changes it
  * ([[definitionOrder]]), only with one. [[UncommittedMarks]] marks the drafts and what committing or switching languages changes.
  */
final class CodeComponentEditor(
    language: CodeComponentLanguage[CodeComponentEditorState],
    logger: Logger,
    answer: Var[ProgrammingStateInternalRepresentation],
    loadingLabel: Signal[String],
    reference: Option[() => Element] = None,
    appearance: Option[EditorAppearance] = None,
    config: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig.Default),
    diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] = Val(Nil),
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    /** The latest conversion analysis of what a forced commit writes: what reading it into the shared tree changes. */
    conversion: Signal[Option[EvaConversionController.Analysed]] = Val(None),
    humanLanguage: Signal[HumanLanguage] = Val(English),
    /** The central answer written as a MINOR change, for commits that leave drafts; `answer` without one. */
    partialAnswer: Option[Var[ProgrammingStateInternalRepresentation]] = None,
    /** The central answer written as a TEMPORARY change, for the opened answer's definition order; without one, the
      * opened answer is not reordered (a reorder on opening never writes a MAJOR change).
      */
    temporaryAnswer: Option[Var[ProgrammingStateInternalRepresentation]] = None,
    /** Requests to commit the drafts up to unreadable statements at once, e.g. before running or switching languages. */
    commitRequests: EventStream[Unit] = EventStream.empty,
    /** Runs the answer from its main method at a path ([[EvaEditorContext.runMain]]); without it, no main has a flag. */
    runMain: Option[StructurePath => Unit] = None,
    /** Whether what running executes can run ([[EvaEditorContext.run]]), which the green flags follow as Run does. */
    runState: Signal[ProgramRunState] = Val(ProgramRunState.Runnable(None)),
    /** The pause in typing after which readable drafts commit; tests shorten it. */
    commitDelay: Int = CodeComponentEditor.commitDelayMillis
) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls with EvaClassDiagramControls with EvaCommitControls {
  import CodeComponentEditor.*
  import CodeComponentNavigation.isFunction
  private val labels = language.labels
  private given sources: FragmentSource[CodeComponentEditorState] = language.sources

  /** The editor's own state: the committed answer, what it shows and its drafts. Released (its drafts dropped) once the
    * editor is unmounted.
    */
  val state: Var[CodeComponentEditorState] = Var(CodeComponentEditorState.of(answer.now()))
  /** Whether the editor's element is mounted; drafts are released only while it is not. */
  private val mounted = Var(false)

  private val drafted = state.signal.map(Drafted.of).distinct

  /** Writes `commit` of `from`'s drafts while the committed program, the drafts and the answer are still those it was
    * computed from (what the editor shows may have changed): MAJOR when no drafts are left, else MINOR. A stale commit
    * (newer drafts, an outside change) is dropped.
    */
  private def write(from: CodeComponentEditorState, commit: ProgramCommits.Commit): Unit = {
    val current = state.now()
    if current.fullProgram == from.fullProgram && current.uncommittedChanges == from.uncommittedChanges &&
        answer.now() == from.fullProgram && (commit.program != from.fullProgram || commit.drafts != from.uncommittedChanges) then {
      val next = current.committed(commit)
      state.set(next)
      if commit.program != from.fullProgram then (if next.pending then partialAnswer.getOrElse(answer) else answer).set(commit.program)
    }
  }

  /** The opened answer in definition order where it changes ([[ProgrammingStateInternalRepresentation.inDefinitionOrder]]),
    * with the answer it was computed from: computed once per editor with a `temporaryAnswer`, in a Future, and written
    * once as it; none without one.
    */
  private val definitionOrder: EventStream[(ProgrammingStateInternalRepresentation, ProgrammingStateInternalRepresentation)] =
    temporaryAnswer.fold(EventStream.empty) { _ =>
      val opened = answer.now()
      EventStream.fromFuture(Future(opened.inDefinitionOrder.map(opened -> _)), emitOnce = true).collect { case Some(found) => found }
    }

  /** Commits every draft up to unreadable statements now ([[ProgramCommits.forced]]); impossible drafts stay. */
  def forceCommit(): Unit = {
    val from = state.now()
    if from.uncommittedChanges.nonEmpty then write(from, ProgramCommits.forced(from.fullProgram, from.uncommittedChanges))
  }

  /** Forces a commit once the fragment editors have written what they still buffer (they write in a Future). */
  private def forceCommitSoon(): Future[Unit] = Future.unit.flatMap(_ => Future(forceCommit()))

  /** The automatic commits: a second after the drafts last changed, computed in a Future; a newer change drops it. */
  private val automaticCommits: EventStream[(CodeComponentEditorState, ProgramCommits.Commit)] =
    drafted.changes.filter(_.drafts.nonEmpty).debounce(commitDelay).flatMapSwitch { _ =>
      val from = state.now()
      EventStream.fromFuture(Future(from -> ProgramCommits.automatic(from.fullProgram, from.uncommittedChanges)))
    }

  /** What a forced commit would write, computed in a Future, with the drafts it was computed from: the last result
    * stays while the next one is computed.
    */
  private val forced: Signal[ForcedCommit] =
    drafted.changes.flatMapSwitch(from => EventStream.fromFuture(Future(ForcedCommit.of(from))))
      .startWith(ForcedCommit.of(Drafted.of(state.now())))
  override def forcedAnswer: Signal[ProgrammingState] = forced.map(_.commit.program).distinct
  override def forcedRewrites: Signal[Seq[ConversionChange]] = forced.map(_.rewrites).distinct
  override def forcedLeft: Signal[Option[Seq[StructurePath]]] =
    drafted.combineWith(forced).map((current, analysed) => Option.when(analysed.from == current)(analysed.left)).distinct

  /** Whether the drafts change the committed program, for the commit button. */
  private val pending = state.signal.map(_.pending).distinct
  /** What the commit button says committing does: nothing without drafts changing the program, else what the forced
    * commit of the current drafts writes, once it is computed; until then (it is of earlier drafts) they are analysed.
    */
  private val commitStatus: Signal[CommitStatus] = pending.combineWith(drafted, forced).map {
    case (false, _, _) => CommitStatus.Committed
    case (_, current, analysed) if analysed.from != current => CommitStatus.Analysing
    case (_, _, analysed) =>
      if analysed.rewrites.isEmpty then CommitStatus.Ready else CommitStatus.Rewriting(analysed.rewrites)
  }.distinct
  /** What committing rewrites, which the commit button's tooltip and description list as Run and the tabs do. */
  private val commitWarning: Signal[Option[String]] = commitStatus.combineWith(labels.conversion, humanLanguage).map {
    case (CommitStatus.Rewriting(found), texts, human) => texts.committing(found, human)
    case _ => None
  }.distinct
  private val commitWarningId = s"commit-warning-${java.util.UUID.randomUUID()}"

  private val diagramModel = state.signal.map(language.diagram)
  private val analysis = analyzer.statusOf(state.signal.map(_.program).distinct)
  /** The «library» boxes of the answer's own dependencies, shown also while the program does not compile. */
  private val libraryClasses = state.signal.map(_.availableDependencies).distinct.map(language.libraries)
  /** The «unknown» boxes of what the program uses without defining it, from the worker's analysis: the last result
    * stays, marked pending, while the next is analysed.
    */
  private val unknownClasses = ProgramAnalyzer.latest(analysis, Option.empty[BeUnknownDependency])(_.unknownDependency)
    .combineWith(analysis.map(_ == ProgramAnalyzer.Status.Pending))
    .map((unknown, pending) => UmlStructureSelector.Unknown(unknown.fold(UmlClassDiagram(Nil))(ProgrammingStateConverter.unknownUmlDiagram), pending))
  /** Located warnings (unknown dependencies, unreadable statements), only while the analysis describes the current source. */
  private[code] val warnings = analysis.combineWith(labels.warnings.all).map {
    case (ProgramAnalyzer.Status.Ready(result), texts) => result.warnings.map(warning =>
      CodeMirrorEditor.mark(warning, texts(warning.kind).replace("{name}", warning.subject)))
    case _ => Nil
  }
  private val marking = UncommittedMarks(state.signal, () => state.now(), language.diagram, conversion, humanLanguage,
    labels(Key.Unreadable), labels(Key.Transformation), labels(Key.Intrinsics))
  /** The green flags on the first shown line of each main method in the printed program, none without `runMain`; the
    * fragment editors show those within their fragment.
    */
  private[code] lazy val printedFlags: Signal[Seq[CodeMirrorEditor.RunFlag]] =
    if runMain.isEmpty then Val(Nil)
    else mains.combineWith(marking.shownLines(located.map(_._2).distinct), labels.uml.runMain, runState).map((found, line, label, run) =>
      found.map(main => CodeMirrorEditor.RunFlag(line(main.span.startLine), main.path, label, run))).distinct
  /** Marks of the printed program; the fragment editors show those within their fragment. */
  private lazy val marks = diagnostics.combineWith(warnings, marking.unreadable).map(_ ++ _ ++ _)
  /** Whether every source closes its brackets, strings and comments, so that its declarations can be read. */
  private val structureReady = state.signal.map(current => sources.sources(current).forall((_, code) => sources.balanced(code))).distinct

  /** The shown program's main methods ([[ProgrammingStateConverter.mainEntries]]) from the worker's analysis, with the
    * text they were found in: the last ones stay while the next is analysed and while the source has unfinished brackets,
    * strings or comments (in which none are found). Their green flags in the diagram and the gutters run them.
    */
  private val located: Signal[(Vector[MainEntry], String)] = ProgramAnalyzer.latest(
    analysis.combineWith(state.signal.map(_.program).distinct, structureReady).map {
      case (ProgramAnalyzer.Status.Ready(result), program, true) => ProgramAnalyzer.Status.Ready(result.mains -> program.text)
      case (ProgramAnalyzer.Status.Failed(reason), _, true) => ProgramAnalyzer.Status.Failed(reason)
      case _ => ProgramAnalyzer.Status.Pending
    }, (Vector.empty[MainEntry], ""))(identity).distinct
  private val mains: Signal[Vector[MainEntry]] = located.map(_._1).distinct

  private val umlConfig = config.signal.map(_.umlConfig).distinct
  private val structureButtonsShown = umlConfig.map(_.showStructureButtons).distinct
  private val editorConfig = config.codeMirrorConfigVar

  /** The class diagram of the committed program: the mode, the selection and what the editor shows follow it, so
    * drafts alone, read or not, never change them.
    */
  private def committedDiagramOf(current: CodeComponentEditorState): UmlClassDiagram =
    language.diagram(CodeComponentEditorState.of(current.fullProgram)).editable
  private val committedDiagram: StrictSignal[UmlClassDiagram] = state.signal.mapLazy(committedDiagramOf)
  private val navigation = CodeComponentNavigation(config.modeVar, language.entryPoint(state.now()), committedDiagram)
  private val structure = language.structure(state, navigation.choose, structureButtonsShown)

  /** Switching the editor (its mode or entry) commits the drafts first. */
  private def switchTo(mode: Mode): Unit = { forceCommit(); navigation.switchTo(mode) }
  private val choose: Observer[UmlEntityKey] = Observer(key => { forceCommit(); navigation.choose.onNext(key) })

  /** The definition the editor shows of `current`: what the navigation highlights in its committed program, or the
    * whole program.
    */
  private def showing(current: CodeComponentEditorState): StructurePath = {
    val diagram = committedDiagramOf(current)
    navigation.position.highlight(diagram).flatMap(diagram.pathOf).getOrElse(StructurePath.program)
  }
  /** Changes of what the editor shows; each writes [[showing]] of the state as it is then, so the last one wins. */
  private val currentlyShowing: Signal[StructurePath] = navigation.highlighted.combineWith(committedDiagram)
    .map((key, diagram) => key.flatMap(diagram.pathOf).getOrElse(StructurePath.program)).distinct

  private def actionButton(action: CodeComponentLanguage.Action, modifiers: Modifier[HtmlElement]*): Element =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- action.label, onClick --> (_ => action.run()), modifiers)

  private val diagram = UmlStructureSelector(diagramModel.combineWith(libraryClasses).map(_.including(_)), navigation.highlighted, choose,
    classFooter = umlClass => div(
      children <-- navigation.highlighted.map(_.filter(key => key.className == umlClass.name && isFunction(key))).combineWith(structureButtonsShown)
        .map((selected, shown) => if shown then selected.toSeq.flatMap(structure.functionActions(umlClass, _))
          .map(actionButton(_, disabled <-- structureReady.map(!_))) else Nil),
      children <-- structureButtonsShown.map(shown => if shown then structure.addMembers(umlClass).map(actionButton(_, disabled <-- structureReady.map(!_))) else Nil)),
    trailing = child.maybe <-- structureButtonsShown.map(shown => Option.when(shown)(
      actionButton(structure.addClass, cls := "uml-add-class", disabled <-- structureReady.map(!_)))),
    showPrivateMembers = umlConfig.map(_.shouldShowPrivateMembers),
    labels = labels.uml,
    notes = marking.diagramNotes,
    information = marking.diagramInformation,
    unknown = unknownClasses,
    editable = structureReady,
    mainFlags = runMain.map(run => UmlStructureSelector.MainFlags(mains.map(_.map(_.path).toSet).distinct, Observer(run), runState)))
  private val functionEditor = language.functionEditor(logger, state, loadingLabel, editorConfig, marks)
  private val classEditor = language.classEditor(logger, state, loadingLabel, editorConfig, marks)
  private val source = state.zoomLazy(_.text)((current, text) => language.parse(text, current)).distinct
  /** Where the full source continues after a draft widened into it. */
  private val sourceCaret = Var(Option.empty[Int])
  private lazy val sourceEditor = CodeMirrorEditor(logger, source, language = sources.language, config = editorConfig,
    diagnostics = marks, loadingLabel = loadingLabel, caret = sourceCaret,
    lineNotes = marking.notes,
    changeMarks = marking.changeMarks,
    runFlags = printedFlags, dependencies = state.signal.map(_.availableDependencies).distinct,
    definitions = navigation.definitions,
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

  /** What `editor` reports in `value` while its fragment is committed ([[FragmentCodeEditor.committed]]), else nothing. */
  private def onCommit[E <: FragmentCodeEditor[CodeComponentEditorState, ?], A](editor: E)(value: E => Signal[Option[A]]): Signal[Option[A]] =
    value(editor).combineWith(editor.committed).map((found, committed) => found.filter(_ => committed)).distinct

  /** Shows a committed fragment that outgrew the editor of `mode` in the next wider mode, continuing at the same place. */
  private def widen(from: FragmentCodeEditor[CodeComponentEditorState, ?], mode: Mode, scope: Scope): Unit = {
    // The next editor receives the cursor before the switch mounts it.
    from.printedCursor.foreach(offset => if mode == Mode.Function && scope == Scope.Owner then classEditor.placeCursor(offset)
      else sourceCaret.set(Some(offset)))
    navigation.widen(mode, scope)
  }

  /** The class diagram for Eva's class diagram tab, its classes on top of each other; choosing an entry opens it here. */
  override def classDiagram: Element =
    navTag(aria.label <-- labels.navigation, cls := "class-diagram-tab",
      p(cls := "java-function-editor__section-hint", child.text <-- labels(Key.ClassDiagramHint)),
      // While the source has unfinished brackets or comments, the diagram's entries and buttons wait (`editable`); its
      // green flags follow Run (`runState`), whether what running commits first can run.
      fieldSet(cls := "java-component-editor__diagram", diagram.getDomElement()),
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
            child.text <-- panel.combineWith(navigation.selection, labels.all, labels.sourceHeading).map(heading))),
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

  /** The mode tabs and the commit button, which says what committing does and is enabled while drafts change the
    * program; a click while the drafts are analysed commits them as Ctrl+S does.
    */
  override lazy val toolbarControls: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.segments(labels.modes, "tablist", Mode.values.toSeq.map { choice =>
      button(typ := "button", role := "tab", modeIcon(choice).element, span(child.text <-- labels(modeLabel(choice))),
        aria.selected <-- navigation.mode.map(_ == choice),
        disabled <-- structureReady.map(ready => !ready && choice != Mode.Program),
        onClick --> (_ => { switchTo(choice); modeChoices.emit(()) })) }),
    EvaToolbarControls.segments(labels(Key.Commit), "toolbar", Seq(
      button(typ := "button", cls := "eva-editor__commit", cls("eva-editor__commit--pending") <-- pending,
        child.maybe <-- commitStatus.map(_.icon).distinct.map(_.map(icon =>
          icon.element.amend(cls("eva-editor__commit-warning") := icon == UiIcon.Warning))),
        span(child.text <-- labels.select(commitStatus)(_.label)),
        title <-- commitWarning.combineWith(labels(Key.CommitHint)).map((warning, hint) => warning.getOrElse(hint)),
        aria.describedBy := commitWarningId,
        disabled <-- commitStatus.map(_ == CommitStatus.Committed),
        onClick --> (_ => forceCommitSoon())),
      span(idAttr := commitWarningId, cls := "sr-only", child.text <-- commitWarning.map(_.getOrElse(""))))))

  /** Every option of `config`: the mode (as the toolbar sets it, but without leaving the settings), the class
    * diagram's private members and adding buttons, and the fragment editors' flowchart.
    */
  override def configControls: Element = {
    def shownOrHidden(name: String, key: Key, value: Var[Boolean]) =
      EvaConfigControls.switch(name, labels(key), value, labels(Key.Shown), labels(Key.Hidden))
    div(
      EvaConfigControls.choice("mode", labels.modes, navigation.mode, Mode.values.toSeq.map(mode => mode -> labels(modeLabel(mode))),
        switchTo, mode => structureReady.map(_ || mode == Mode.Program)),
      shownOrHidden("private-members", Key.PrivateMembers, config.privateMembersShownVar),
      shownOrHidden("structure-buttons", Key.StructureButtons, config.structureButtonsShownVar),
      shownOrHidden("flowchart", Key.FlowchartGutter,
        editorConfig.zoomLazy(_.showFlowchartGutter)((current, shown) => current.copy(showFlowchartGutter = shown))))
  }

  /** The commits, the state's sync with the answer, and the editors following the selection. Once their fragment is
    * committed ([[FragmentCodeEditor.committed]]), the selection follows the function edited in Function Mode and the
    * mode widens to show a fragment that holds several declarations; while drafts are left, the edited fragment stays.
    */
  private val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback { ctx =>
      mounted.set(true)
      presentation.watch(ctx.owner)
    },
    answer.signal --> (next => if next != state.now().fullProgram then state.update(_.rebasedOn(next))),
    definitionOrder --> ((from, ordered) => if answer.now() == from then temporaryAnswer.foreach(_.set(ordered))),
    automaticCommits --> ((from, commit) => write(from, commit)),
    commitRequests --> (_ => forceCommit()),
    documentEvents(_.onVisibilityChange).filter(_ => dom.document.hidden) --> (_ => forceCommitSoon()),
    onKeyDown.filter(CodeMirrorEditor.isSaveShortcut) --> { event => event.preventDefault(); forceCommitSoon() },
    // After the fragment editors have written what they still buffer; a remounted editor keeps its drafts.
    onUnmountCallback { _ =>
      mounted.set(false)
      forceCommitSoon().foreach(_ => if !mounted.now() then state.set(CodeComponentEditorState.of(answer.now())))
    },
    // A committed rename keeps the mode, on the renamed entry.
    committedDiagram.distinct.scanLeft(diagram => (diagram, diagram))((pair, next) => (pair._2, next)).changes -->
      ((previous, next) => navigation.rename(previous, next)),
    currentlyShowing --> (_ => if state.now().currentlyShowing != showing(state.now()) then
      state.update(current => current.copy(currentlyShowing = showing(current)))),
    marking.changes --> functionEditor.uncommitted.writer,
    marking.changes --> classEditor.uncommitted.writer,
    marking.notes --> functionEditor.lineNotes.writer,
    marking.notes --> classEditor.lineNotes.writer,
    printedFlags --> functionEditor.runFlags.writer,
    printedFlags --> classEditor.runFlags.writer,
    runMain.fold(emptyMod)(run => EventStream.merge(sourceEditor.mainRuns, functionEditor.mainRuns, classEditor.mainRuns) --> (run(_))),
    navigation.selection --> (_.foreach(open)),
    navigation.definitions --> functionEditor.definitions.writer,
    navigation.definitions --> classEditor.definitions.writer,
    // Ctrl/Cmd+click on a name chooses its definition, as a click in the diagram does.
    EventStream.merge(sourceEditor.definitionClicks, functionEditor.definitionClicks, classEditor.definitionClicks) --> { name =>
      forceCommit()
      navigation.goTo(name)
    },
    onCommit(functionEditor)(_.targetInAnswer) --> (_.foreach((function, program) => navigation.follow(language.functionKey(program, function)))),
    onCommit(functionEditor)(_.widened).changes.collect { case Some(scope) => scope } --> (widen(functionEditor, Mode.Function, _)),
    onCommit(classEditor)(_.widened).changes.collect { case Some(scope) => scope } --> (widen(classEditor, Mode.Class, _)),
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
  /** The pause in typing after which drafts that read completely without rewriting code commit. */
  val commitDelayMillis: Int = 1000

  /** The committed program and its drafts, which commits are computed from. */
  private final case class Drafted(program: ProgrammingStateInternalRepresentation, drafts: ProgramCommits.Drafts)
  private object Drafted {
    def of(state: CodeComponentEditorState): Drafted = Drafted(state.fullProgram, state.uncommittedChanges)
  }

  /** What a forced commit of `from` writes ([[ProgramCommits.forced]]). */
  private final case class ForcedCommit(from: Drafted, commit: ProgramCommits.Commit) {
    /** What reading the drafts it commits rewrites. */
    lazy val rewrites: Seq[ConversionChange] = commit.rewritten.values.flatten.toSeq.distinct
    /** The definitions of the drafts it leaves that change the program (not only the whitespace around an owner),
      * computed with the commit.
      */
    val left: Seq[StructurePath] = commit.drafts.filter(draft => ProgramCommits.pending(commit.program, Map(draft))).keys.toSeq.sortBy(_.label)
  }
  private object ForcedCommit {
    def of(from: Drafted): ForcedCommit = ForcedCommit(from,
      if from.drafts.isEmpty then ProgramCommits.Commit(from.program, from.drafts, Map.empty)
      else ProgramCommits.forced(from.program, from.drafts))
  }

  /** What committing the drafts does, as the commit button shows it with `label` and `icon`: the check mark only
    * while everything is committed.
    */
  private enum CommitStatus(val label: Key, val icon: Option[UiIcon]) {
    /** No draft changes the program: the button is disabled. */
    case Committed extends CommitStatus(Key.Committed, Some(UiIcon.Commit))
    /** What the forced commit writes is still computed for the current drafts. */
    case Analysing extends CommitStatus(Key.CommitAnalysing, None)
    /** The forced commit rewrites code: `found`. */
    case Rewriting(found: Seq[ConversionChange]) extends CommitStatus(Key.CommitWithChanges, Some(UiIcon.Warning))
    /** The forced commit writes the drafts as typed, until the automatic commit does. */
    case Ready extends CommitStatus(Key.Commit, None)
  }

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

  /** The Eva tab of `tabLanguage`, editing the answer as Java or Python (its `view` of Eva's answer) with
    * `componentLanguage`; commits that leave drafts are written to the view of Eva's partial answer.
    */
  def evaTab(tabLanguage: ProgrammingLanguage, tabCss: String,
      view: Var[ProgrammingState] => Var[ProgrammingStateInternalRepresentation],
      componentLanguage: EvaEditorContext => CodeComponentLanguage[CodeComponentEditorState]): EvaEditorTab = new EvaEditorTab {
    override val language: ProgrammingLanguage = tabLanguage
    override val css: String = tabCss
    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      val context = binding.context
      CodeComponentEditor(componentLanguage(context), context.logger, view(binding.answer), context.loading,
        appearance = Some(context.appearance), config = binding.fractionalConfig, diagnostics = context.conversionDiagnostics,
        analyzer = context.analyzer, conversion = context.conversion,
        humanLanguage = context.environment.humanLanguage,
        partialAnswer = context.environment.partialAnswer.map(view), temporaryAnswer = context.environment.temporaryAnswer.map(view),
        commitRequests = context.commitRequests,
        runMain = context.runMain, runState = context.run)
    }
  }
}
