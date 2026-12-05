package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EditorAppearance, ProgrammingStateView}
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaCommitControls, EvaConfigControls, EvaConversionController, EvaEditorContext, EvaEditorTab, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.{CodeEditorClicks, CodeMirrorEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramAnalyzer, ProgramRunState}
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{structureButtonsShownVar, codeMirrorConfigVar, modeVar, privateMembersShownVar}
import it.evadid.util.logging.Logger
import it.evadid.vm.conversion.{ConversionChange, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState}
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaStateDialogTexts, EvaStateDialogs}
import it.evadid.vm.conversion.ConvertedState
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.{ModuleId, TextBasedProgramModule}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}


/** Edits a structured answer of `language` (Java or Python) by its components in three modes: Function and Class Mode
  * show the selection in the language's function editor or class editor, UML Mode the class diagram of the whole
  * program, where choosing a class or member opens it in the mode that edits it. The editors and the diagram observe
  * the editor's own [[state]]. Its modes are Eva toolbar controls, the diagram's contents Eva settings; both and the
  * CodeMirror settings are `config`.
  *
  * The editors change only the drafts of [[state]] ([[CodeComponentEditorState]]); nothing reaches the central
  * `answer` until [[CodeComponentCommits]] commits them, which switching the mode or entry also does first. The mode
  * and selection follow the committed program ([[CodeComponentNavigation]]). The worker's analysis
  * ([[CodeComponentAnalysis]]) and [[UncommittedMarks]] give what the code editors show over the program text
  * ([[ProgramOverlays]]) and the diagram's notes and flags.
  *
  * Its modules in `language` are edited one at a time: the diagram shows all their classes and module code, and the
  * selection's module is the focused one ([[CodeComponentCommits.focusOn]]); the editors show the selection once it is
  * ([[shown]]).
  *
  * Bound to a `central` answer, the editor shows only its modules in `language`; for each module of another language
  * it asks whether to convert it (the pipeline's [[ProgrammingStateConverter.convertModule]], what it reports and the
  * dependencies it yields): «Convert and display» writes the converted module as a MINOR change, «Show in original
  * language» requests its owner's tab of that language ([[EditorMode.switchLanguageCallback]]), «Cancel» (when the
  * owner has no such tab) leaves it unshown. It is opened on the drafts a pseudo answer of its own state holds
  * ([[CodeComponentEditorState.opened]]).
  */
final class CodeComponentEditor(
    language: CodeComponentLanguage,
    logger: Logger,
    answer: Var[ProgrammingStateTextBased],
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
    partialAnswer: Option[Var[ProgrammingStateTextBased]] = None,
    /** The central answer written as a TEMPORARY change, for the opened answer's definition order; without one, the
      * opened answer is not reordered (a reorder on opening never writes a MAJOR change).
      */
    temporaryAnswer: Option[Var[ProgrammingStateTextBased]] = None,
    /** Requests to commit the drafts up to unreadable statements at once, e.g. before running or switching languages. */
    commitRequests: EventStream[Unit] = EventStream.empty,
    /** Runs the answer from its main method at a path ([[EvaEditorContext.runMain]]); without it, no main has a flag. */
    runMain: Option[StructurePath => Unit] = None,
    /** Whether what running executes can run ([[EvaEditorContext.run]]), which the green flags follow as Run does. */
    runState: Signal[ProgramRunState] = Val(ProgramRunState.Runnable(None)),
    /** The pause in typing after which readable drafts commit; tests shorten it. */
    commitDelay: Int = CodeComponentEditor.commitDelayMillis,
    /** How the editor is used: its exercise, and its owner's language switches, which «Show in original language»
      * requests. These are outward requests to the owner (Eva switches its tab), not editor-listener callbacks.
      */
    mode: EditorMode = EditorMode.Standalone(),
    /** The central answer `answer` shows (part of); without one, the editor neither asks about modules of other
      * languages nor keeps drafts as a pseudo answer.
      */
    central: Option[CodeComponentEditor.Central] = None,
    /** The definition to select once shown (`StructurePath.program`: the whole program), e.g. after its owner showed
      * the answer in this language for «Show in original language».
      */
    target: Signal[Option[StructurePath]] = Val(None)
) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls with EvaCommitControls {
  import CodeComponentEditor.*
  import CodeComponentNavigation.isFunction
  private val labels = language.labels
  private given sources: FragmentSource[CodeComponentEditorState] = language.sources

  /** The editor's own state: the committed answer, what it shows and its drafts. Released (its drafts dropped) once the
    * editor is unmounted.
    */
  val state: Var[CodeComponentEditorState] = Var(central.fold(CodeComponentEditorState.of(answer.now()))(found =>
    CodeComponentEditorState.opened(found.answer.now(), answer.now())))

  private val commits = CodeComponentCommits(state, answer, partialAnswer, temporaryAnswer, commitRequests, commitDelay, central)
  override def forcedAnswer: Signal[ProgrammingState] = commits.forcedAnswer
  override def forcedRewrites: Signal[Seq[ConversionChange]] = commits.forcedRewrites
  override def forcedLeft: Signal[Option[Seq[StructurePath]]] = commits.forcedLeft

  /** What committing rewrites, which the commit button's tooltip and description list as Run and the tabs do. */
  private val commitWarning: Signal[Option[String]] = commits.status.combineWith(labels.conversion, humanLanguage).map {
    case (CodeComponentCommits.Status.Rewriting(found), texts, human) => texts.committing(found, human)
    case _ => None
  }.distinct
  private val commitWarningId = s"commit-warning-${java.util.UUID.randomUUID()}"

  private val diagramModel = state.signal.map(_.diagram)
  private[code] val analysis = CodeComponentAnalysis(state.signal, analyzer, labels.warnings.all)
  private val structureReady = analysis.structureReady
  /** The «library» boxes of the answer's own dependencies, shown also while the program does not compile. */
  private val libraryClasses = state.signal.map(_.availableDependencies).distinct
    .map(ProgrammingStateConverter.libraryUmlDiagram(sources.language, _))
  private val marking = UncommittedMarks(state.signal, conversion, humanLanguage,
    labels(Key.Unreadable), labels(Key.Transformation), labels(Key.Intrinsics))
  /** The green flags on the first shown line of each main method in the shown program, none without `runMain`. */
  private[code] val printedFlags: Signal[Seq[CodeMirrorEditor.RunFlag]] =
    if runMain.isEmpty then Val(Nil)
    else analysis.mains.combineWith(marking.shownLines(analysis.located.map(_._2).distinct), labels.uml.runMain, runState)
      .map((found, line, label, run) => found.map(main => CodeMirrorEditor.RunFlag(line(main.span.startLine), main.path, label, run))).distinct

  private val umlConfig = config.signal.map(_.umlConfig).distinct
  private val structureButtonsShown = umlConfig.map(_.showStructureButtons).distinct
  private val editorConfig = config.codeMirrorConfigVar

  /** The class diagram of the committed program, which the mode, the selection and what the editor shows follow. */
  private val committedDiagram: StrictSignal[UmlClassDiagram] = state.signal.mapLazy(_.committedDiagram)
  private val navigation = CodeComponentNavigation(config.modeVar, language.entryPoint(state.now()), committedDiagram)
  /** The structure dialogs reveal what they add as an entry of the module they change, which is the diagram's. */
  private val structure = language.structure(state, navigation.choose.contramap(key => state.now().inDiagram(key)),
    structureButtonsShown, commits.addModule)

  /** The structure buttons of `umlClass`, acting on its module (its drafts committed first). */
  private def acting(umlClass: UmlClass, actions: Seq[CodeComponentLanguage.Action]): Seq[CodeComponentLanguage.Action] =
    actions.map(action => action.copy(run = () => { umlClass.module.foreach(commits.focusOn); action.run() }))

  /** The modules of the central answer in another language than the editor's, which it does not show. */
  private val foreignModules: Signal[Vector[TextBasedProgramModule]] = central.fold(Val(Vector.empty[TextBasedProgramModule]))(found =>
    found.answer.signal.map {
      case value: ProgrammingStateTextBased => value.modulesNotIn(sources.language)
      case _ => Vector.empty
    }.distinct)
  /** The modules the student chose not to show («Cancel»). */
  private val unshown = Var(Set.empty[ModuleId])
  /** The module of another language asked about, with what converting it reports, `None` while it is converted. */
  private val foreignModule: Signal[Option[(TextBasedProgramModule, Option[PipelineResult[ConvertedState]])]] =
    foreignModules.combineWith(unshown.signal).map((found, skipped) => found.find(module => !skipped(module.id))).distinct.flatMapSwitch {
      case None => Val(None)
      case Some(module) => central.map(_.answer.now()) match {
        case Some(program: ProgrammingStateTextBased) =>
          EventStream.fromFuture(Future(ProgrammingStateConverter.convertModule(program, module.id, sources.language)))
            .map(result => Some(module -> Some(result))).toSignal(Some(module -> None))
        case _ => Val(None)
      }
    }

  /** Writes the converted module as a MINOR change while the central answer still holds `module`. */
  private def convertModule(module: TextBasedProgramModule, result: PipelineResult[ConvertedState]): Unit = central.foreach { found =>
    found.answer.now() match {
      case program: ProgrammingStateTextBased if program.modules.contains(module) =>
        result.toOption.foreach(converted => found.partial.getOrElse(found.answer).set(converted.state))
      case _ => ()
    }
  }

  /** The dialog about the module of another language, if any. */
  private val moduleDialog: Signal[Option[Element]] = central.fold(Val(Option.empty[Element]))(found =>
    foreignModule.combineWith(found.texts, humanLanguage).map {
      case (None, _, _) => None
      case (Some((module, result)), texts, human) =>
        val moduleLanguage = module.format.kind.language
        Some(EvaStateDialogs.moduleDialog(module.id.name, moduleLanguage, result, texts, human,
          convert = () => result.foreach(convertModule(module, _)),
          original = mode.switchLanguageCallback.get(moduleLanguage).map(show => () => { commits.forceCommit(); show(StructurePath.program) }),
          cancel = () => unshown.update(_ + module.id)))
    })

  /** Whether the mode `choice` can be switched to: any while the sources read structurally; else only the shown one, so
    * an unbalanced draft keeps its editor, and from UML Mode, which shows no source, either editor.
    */
  private def reachable(choice: Mode): Signal[Boolean] = structureReady.combineWith(navigation.mode)
    .map((ready, current) => ready || choice == current || current == Mode.Uml).distinct
  /** Switching the editor (its mode or entry) commits the drafts first. */
  private def switchTo(mode: Mode): Unit = { commits.forceCommit(); navigation.switchTo(mode) }
  /** A diagram click: an entry of another module is chosen only once the focused module's drafts are committed, as
    * focusing its module needs ([[CodeComponentEditorState.focusedOn]]). The state a click's commit and focus set is
    * written after the click's transaction, so whether the module is focused is read from what focusing returns.
    */
  private val choose: Observer[UmlEntityKey] = Observer { key =>
    state.now().diagram.moduleOf(key).filter(_ != state.now().focus) match {
      case Some(module) => if commits.focusOn(module).focus == module then navigation.choose.onNext(key)
      case None =>
        commits.forceCommit()
        navigation.choose.onNext(key)
    }
  }

  /** The definition the editor shows of `current`: what the navigation shows in its committed program, or the whole
    * program.
    */
  private def showing(current: CodeComponentEditorState): StructurePath = {
    val diagram = current.committedDiagram
    navigation.position.shown(diagram).flatMap(diagram.pathOf).getOrElse(StructurePath.program)
  }
  /** Changes of what the editor shows; each writes [[showing]] of the state as it is then, so the last one wins. */
  private val currentlyShowing: Signal[StructurePath] = navigation.shown.combineWith(committedDiagram)
    .map((key, diagram) => key.flatMap(diagram.pathOf).getOrElse(StructurePath.program)).distinct

  /** What every code editor shows over the shown program text. */
  private val overlays = ProgramOverlays(
    diagnostics = diagnostics.combineWith(analysis.warnings, marking.unreadable).map(_ ++ _ ++ _),
    changes = marking.changes, lineNotes = marking.notes, runFlags = printedFlags, definitions = navigation.definitions)

  /** A class diagram button changing the structure, which waits while the source has unfinished brackets or comments. */
  private def structureButton(action: CodeComponentLanguage.Action, modifiers: Modifier[HtmlElement]*): Element =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- action.label, onClick --> (_ => action.run()),
      disabled <-- structureReady.map(!_), modifiers)

  /** Whether the program has no class or module code to choose, which only adding a class changes. */
  private val noClasses: Signal[Boolean] = diagramModel.map(_.editable.classes.isEmpty).distinct

  private val diagram = UmlStructureSelector(diagramModel.combineWith(libraryClasses).map(_.including(_)), navigation.highlighted, choose,
    classFooter = umlClass => div(
      children <-- navigation.highlighted.map(_.filter(key => key.className == umlClass.name && isFunction(key))).combineWith(structureButtonsShown)
        .map((selected, shown) => if shown then acting(umlClass, selected.toSeq.flatMap(structure.functionActions(umlClass, _))).map(structureButton(_)) else Nil),
      children <-- structureButtonsShown.map(shown => if shown then acting(umlClass, structure.addMembers(umlClass)).map(structureButton(_)) else Nil)),
    // Adding a class is offered with the structure buttons, and always while there is nothing else to start from.
    trailing = child.maybe <-- structureButtonsShown.combineWith(noClasses).map((shown, empty) =>
      Option.when(shown || empty)(structureButton(structure.addClass, cls := "uml-add-class"))),
    showPrivateMembers = umlConfig.map(_.shouldShowPrivateMembers),
    labels = labels.uml,
    notes = marking.diagramNotes,
    information = marking.diagramInformation,
    unknown = analysis.unknownClasses,
    editable = structureReady,
    mainFlags = runMain.map(run => UmlStructureSelector.MainFlags(analysis.allMains, Observer(run), runState)))
  private val functionEditor = language.functionEditor(logger, state, loadingLabel, editorConfig, overlays)
  private val classEditor = language.classEditor(logger, state, loadingLabel, editorConfig, overlays)
  /** The code editors, whose flags and Ctrl/Cmd+clicks act alike. */
  private val codeEditors: Seq[CodeEditorClicks] = Seq(functionEditor, classEditor)

  private val presentation = appearance.getOrElse(new EditorAppearance)

  /** The selection the editors show: the navigation's, once its module is the focused one (the selection's module is
    * focused as it is chosen, [[binders]]); none while it is not.
    */
  private val shown: Signal[Option[UmlEntityKey]] = navigation.selection.combineWith(state.signal)
    .map((key, current) => key.filter(found => current.diagram.moduleOf(found).forall(_ == current.focus))).distinct

  private val panel: Signal[Panel] =
    navigation.mode.combineWith(shown, functionEditor.located.combineWith(classEditor.located)).map {
      case (Mode.Uml, _, _) => Panel.Uml
      case (Mode.Function, Some(key), (true, _)) if isFunction(key) => Panel.Function
      case (Mode.Class, Some(_), (_, true)) => Panel.Class
      case _ => Panel.Empty
    }.distinct

  override def dismissOnOutsideClick: Boolean = false

  /** Points the editors at the shown selection of the focused module: its class or module code, its function, and an
    * attribute's dialog.
    */
  private def open(key: UmlEntityKey): Unit = {
    val current = state.now()
    current.diagram.sourceKey(key).foreach { owner =>
      classEditor.select(owner)
      key.member.filter(_.kind == UmlEntityKind.Attribute).foreach(member => structure.chooseAttribute(owner, member.name))
      if isFunction(key) then language.function(current, key).fold(functionEditor.clear())(functionEditor.select)
    }
  }

  /** What `editor` reports in `value` while its fragment is committed ([[FragmentCodeEditor.committed]]), else nothing. */
  private def onCommit[E <: FragmentCodeEditor[CodeComponentEditorState, ?], A](editor: E)(value: E => Signal[Option[A]]): Signal[Option[A]] =
    value(editor).combineWith(editor.committed).map((found, committed) => found.filter(_ => committed)).distinct

  /** Shows a committed function that outgrew the function editor in its class's editor, continuing at the same place. */
  private def widen(scope: Scope): Unit = {
    // The class editor receives the cursor before the switch mounts it.
    if scope == Scope.Owner then functionEditor.printedCursor.foreach(classEditor.placeCursor)
    navigation.widen(Mode.Function, scope)
  }

  /** UML Mode's class diagram, its classes side by side; choosing an entry opens it in Class or Function Mode. */
  private def classDiagram: Element =
    navTag(aria.label <-- labels.navigation, cls := "class-diagram",
      p(cls := "java-function-editor__section-hint", child.text <-- labels(Key.ClassDiagramHint)),
      // While the source has unfinished brackets or comments, the diagram's entries and buttons wait (`editable`); its
      // green flags follow Run (`runState`), whether what running commits first can run.
      fieldSet(cls := "java-component-editor__diagram", diagram.getDomElement()),
      child.maybe <-- noClasses.map(empty => Option.when(empty)(
        div(cls := "java-function-editor__empty-diagram",
          strong(child.text <-- labels(Key.NoClasses)), span(child.text <-- labels(Key.NoClassesHint))))))

  private def heading(view: Panel, key: Option[UmlEntityKey], texts: Map[Key, String], diagramHeading: String,
      classes: UmlClassDiagram): String = {
    def moduleCode(found: UmlEntityKey) = classes.pathOf(UmlEntityKey(found.className, None)).contains(StructurePath.moduleCode)
    view match {
      case Panel.Uml => diagramHeading
      case Panel.Function => key.fold("")(found => language.heading(found, ofFunction = true, moduleCode(found)))
      case Panel.Class => key.fold("")(found => language.heading(found, ofFunction = false, moduleCode(found)))
      case Panel.Empty => texts(Key.SelectionHeading)
    }
  }

  private def renderWorkspace(): Element =
    div(cls := "java-function-editor__workspace",
      div(cls := "java-function-editor__workspace-heading",
        div(h3(cls := "java-function-editor__section-title",
            child.text <-- panel.combineWith(shown, labels.all, labels.diagramHeading, committedDiagram).map(heading))),
        span(cls := "java-function-editor__sync sr-only", role := "status", aria.live := "polite",
          child.text <-- labels.select(panel)(_.status)),
        // A rename whose module path another module has keeps the module's path.
        child.maybe <-- state.signal.map(_.clashing).distinct.combineWith(labels(Key.ModuleClash)).map((clash, text) =>
          clash.map(path => span(cls := "java-function-editor__module-clash", role := "status", text.replace("{path}", path))))),
      div(cls := "java-function-editor__editor-panel",
        child <-- panel.map {
          case Panel.Uml => div(cls := "java-function-editor__uml", classDiagram)
          case Panel.Function => functionEditor.getDomElement()
          case Panel.Class => classEditor.getDomElement()
          case Panel.Empty => div(cls := "java-function-editor__editor-placeholder",
            strong(child.text <-- labels(Key.ChooseEntry)),
            span(child.text <-- labels(Key.ChooseEntryHint)))
        },
        span(cls <-- structureReady.map(if _ then "java-function-editor__draft-warning java-function-editor__draft-warning--hidden"
            else "java-function-editor__draft-warning"),
          child.text <-- labels(Key.DraftWarning))))

  /** The mode tabs and the commit button, which says what committing does and is enabled while drafts change the
    * program; a click while the drafts are analysed commits them as Ctrl+S does.
    */
  override lazy val toolbarControls: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.segments(labels.modes, "tablist", Mode.values.toSeq.map { choice =>
      button(typ := "button", role := "tab", modeIcon(choice).element, span(child.text <-- labels(modeLabel(choice))),
        aria.selected <-- navigation.mode.map(_ == choice),
        disabled <-- reachable(choice).map(!_),
        onClick --> (_ => switchTo(choice))) }),
    EvaToolbarControls.segments(labels(Key.Commit), "toolbar", Seq(
      button(typ := "button", cls := "eva-editor__commit", cls("eva-editor__commit--pending") <-- commits.pending,
        child.maybe <-- commits.status.map(_.icon).distinct.map(_.map(icon =>
          icon.element.amend(cls("eva-editor__commit-warning") := icon == UiIcon.Warning))),
        span(child.text <-- labels.select(commits.status)(_.label)),
        title <-- commitWarning.combineWith(labels(Key.CommitHint)).map((warning, hint) => warning.getOrElse(hint)),
        aria.describedBy := commitWarningId,
        disabled <-- commits.status.map(_ == CodeComponentCommits.Status.Committed),
        onClick --> (_ => commits.save())),
      span(idAttr := commitWarningId, cls := "sr-only", child.text <-- commitWarning.map(_.getOrElse(""))))))

  /** Every option of `config`: the mode (as the toolbar sets it, but without leaving the settings), the class
    * diagram's private members and adding buttons, and the fragment editors' flowchart.
    */
  override def configControls: Element = {
    def shownOrHidden(name: String, key: Key, value: Var[Boolean]) =
      EvaConfigControls.switch(name, labels(key), value, labels(Key.Shown), labels(Key.Hidden))
    div(
      EvaConfigControls.choice("mode", labels.modes, navigation.mode, Mode.values.toSeq.map(mode => mode -> labels(modeLabel(mode))),
        switchTo, reachable),
      shownOrHidden("private-members", Key.PrivateMembers, config.privateMembersShownVar),
      shownOrHidden("structure-buttons", Key.StructureButtons, config.structureButtonsShownVar),
      shownOrHidden("flowchart", Key.FlowchartGutter,
        editorConfig.zoomLazy(_.showFlowchartGutter)((current, shown) => current.copy(showFlowchartGutter = shown))))
  }

  /** The commits, and the editors following the selection: a chosen entry's module is focused (its drafts committed
    * first), and the editors open what [[shown]] holds once it is. Once their fragment is committed
    * ([[FragmentCodeEditor.committed]]), the selection follows the function edited in Function Mode and a function
    * holding several declarations widens to its class; while drafts are left, the edited fragment stays.
    */
  private val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(ctx => presentation.watch(ctx.owner)),
    commits.binders,
    // A committed rename keeps the mode, on the renamed entry.
    committedDiagram.distinct.scanLeft(diagram => (diagram, diagram))((pair, next) => (pair._2, next)).changes -->
      ((previous, next) => navigation.rename(previous, next)),
    currentlyShowing --> (_ => if state.now().currentlyShowing != showing(state.now()) then
      state.update(current => current.copy(currentlyShowing = showing(current)))),
    runMain.fold(emptyMod)(run => EventStream.merge(codeEditors.map(_.mainRuns)*) --> (run(_))),
    navigation.selection --> (_.foreach(key => state.now().diagram.moduleOf(key).foreach(commits.focusOn))),
    shown --> (_.foreach(open)),
    // The definition its owner selected for it: the whole program's diagram, or the entry of its path.
    target --> (_.foreach(path => if path.isProgram then navigation.switchTo(Mode.Uml)
      else committedDiagram.now().entityOf(path).foreach(navigation.choose.onNext))),
    // Ctrl/Cmd+click on a name chooses its definition, as a click in the diagram does.
    EventStream.merge(codeEditors.map(_.definitionClicks)*) --> { name =>
      commits.forceCommit()
      navigation.goTo(name)
    },
    onCommit(functionEditor)(_.targetInAnswer) --> (_.foreach((function, program) => navigation.follow(language.functionKey(program, function)))),
    onCommit(functionEditor)(_.widened).changes.collect { case Some(scope) => scope } --> (widen(_)),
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
      structure.dialog,
      child.maybe <-- moduleDialog)
}

object CodeComponentEditor {
  /** The central answer an editor in Eva shows (part of): `answer`, written as `partial` (MINOR) and `temporary`
    * (TEMPORARY) changes, and the texts of the dialogs about what it does not show as it is.
    */
  final case class Central(answer: Var[ProgrammingState], partial: Option[Var[ProgrammingState]],
      temporary: Option[Var[ProgrammingState]], texts: Signal[EvaStateDialogTexts])

  /** The pause in typing after which drafts that read completely without rewriting code commit. */
  val commitDelayMillis: Int = 1000

  private enum Panel(val status: Key) {
    case Function extends Panel(Key.ViewFunction)
    case Class extends Panel(Key.ViewClass)
    case Uml extends Panel(Key.ViewUml)
    case Empty extends Panel(Key.ViewEmpty)
  }

  private def modeIcon(mode: Mode): UiIcon = mode match {
    case Mode.Function => UiIcon.Function
    case Mode.Class => UiIcon.Classes
    case Mode.Uml => UiIcon.ClassDiagram
  }

  private def modeLabel(mode: Mode): Key = mode match {
    case Mode.Function => Key.ModeFunction
    case Mode.Class => Key.ModeClass
    case Mode.Uml => Key.ModeUml
  }

  /** The modules of `language` in `state`: a text-based answer's, or those of the committed program of an editor's
    * state held as a pseudo answer. A deployed answer is shown once converted ([[EvaEditor.EvaPseudoDialog]]).
    */
  private[code] def shownModules(language: ProgrammingLanguage): PartialFunction[ProgrammingState, ProgrammingStateTextBased] =
    Function.unlift {
      case value: ProgrammingStateTextBased => value.modulesIn(language)
      case PseudoProgrammingState(editor: it.evadid.vm.editing.commits.CodeComponentEditorState, _) => editor.fullProgram.modulesIn(language)
      case _ => None
    }

  /** `current` with its modules of `language` replaced by `edited`. */
  private[code] def withShownModules(language: ProgrammingLanguage)(current: ProgrammingState, edited: ProgrammingStateTextBased): ProgrammingState =
    current match {
      case value: ProgrammingStateTextBased => value.withModulesIn(language, edited)
      case PseudoProgrammingState(editor: it.evadid.vm.editing.commits.CodeComponentEditorState, _) => editor.fullProgram.withModulesIn(language, edited)
      case _ => edited
    }

  /** The Eva tab of `tabLanguage` (Java or Python), editing Eva's answer's modules of that language
    * ([[shownModules]]) with `componentLanguage`; commits that leave drafts are written to the same view of Eva's
    * partial answer.
    */
  def evaTab(tabLanguage: ProgrammingLanguage, tabCss: String,
      componentLanguage: EvaEditorContext => CodeComponentLanguage): EvaEditorTab = new EvaEditorTab {
    private def view(answer: Var[ProgrammingState]): Var[ProgrammingStateTextBased] =
      ProgrammingStateView(answer, inactive = ProgrammingStateTextBased.empty(tabLanguage))(shownModules(tabLanguage))(withShownModules(tabLanguage))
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
        runMain = context.runMain, runState = context.run,
        mode = context.mode,
        central = Some(Central(binding.answer, context.environment.partialAnswer, context.environment.temporaryAnswer, context.labels.stateDialogs)),
        target = context.target.map(_.collect { case (language, path) if language == tabLanguage => path }).distinct)
    }
  }
}
