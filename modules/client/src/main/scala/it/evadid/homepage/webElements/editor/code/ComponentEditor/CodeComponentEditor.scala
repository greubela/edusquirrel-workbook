package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.homepage.webElements.editor.commits.DraftCommits
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey, UmlEntityKind}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EditorAppearance, CommitPreview, EvaCommitControls, EvaConfigControls, EvaConversionController, EvaStateDialogTexts, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.{CodeEditorClicks, CodeMirrorEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramAnalyzer, ProgramRunState}
import it.evadid.core.datastructures.user.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.{codeMirrorConfigVar, modeVar}
import it.evadid.core.util.logging.Logger
import it.evadid.vm.conversion.Normalization
import it.evadid.vm.conversion.layer.{SourceSpan, StructurePath}
import it.evadid.vm.editing.commits.{CodeComponentEditorState, ProgramCommits}
import it.evadid.workbook.interactions.programming.{AllowedChanges, ProgrammingExercise}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

/** Edits a structured answer of `language` (Java or Python) by its components in three modes: Function and Class Mode
  * show the selection in the language's function editor or class editor, UML Mode the class diagram of the whole
  * program, where choosing a class or member opens it in the mode that edits it. The editors and the diagram observe
  * the editor's own [[state]]. Its modes are Eva toolbar controls, the diagram's contents Eva settings; both and the
  * CodeMirror settings are `config` ([[CodeComponentControls]]).
  *
  * The editors change only the drafts of [[state]] ([[CodeComponentEditorState]]); nothing reaches the central
  * `answer` until [[CodeComponentCommits]] commits them, which switching the mode or entry also does first. The mode
  * and selection follow the committed program ([[CodeComponentNavigation]]). The worker's analysis
  * ([[CodeComponentAnalysis]]) and [[UncommittedMarks]] give what the code editors show over the program text
  * ([[ProgramOverlays]]) and the diagram's notes and flags.
  *
  * Its modules in `language` are edited one at a time: the diagram ([[CodeComponentDiagram]]) shows all their classes
  * and module code, and the selection's module is the focused one ([[CodeComponentSelection]]).
  *
  * Bound to a `central` answer, the editor shows only its modules in `language` and asks about each module of another
  * language ([[ForeignModuleDialog]]); «Show in original language» requests its owner's tab of that language
  * ([[EditorMode.switchLanguageCallback]]). It is opened on the drafts a pseudo answer of its own state holds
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
    runState: Signal[ProgramRunState.Shown] = Val(ProgramRunState.Shown.ready),

    /** Told the answer the commit button normalized and how ([[CodeComponentCommits.normalize]]), e.g. Eva's notices row. */
    normalized: (ProgrammingState, Normalization) => Unit = (_, _) => (),

    /** The pause in typing after which readable drafts commit; tests shorten it. */
    commitDelay: Int = DraftCommits.commitDelayMillis,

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
    target: Signal[Option[StructurePath]] = Val(None),

    /** The exercise's starting program in this language ([[it.evadid.vm.editing.commits.TemplateFunctions.of]]), to
      * which the diagram resets each function that differs from it, as a MINOR change; without one, nothing is reset.
      */
    template: Signal[Option[ProgrammingStateTextBased]] = Val(None),

    /** Tabs of its owner's other views after the mode tabs, such as Debug ([[CodeComponentControls]]). */
    viewTabs: Seq[Element] = Nil
) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls with EvaCommitControls {

  import CodeComponentEditor.*
  import CodeComponentNavigation.isFunction

  private val labels = language.labels

  private given sources: FragmentSource = language.sources

  /** The editor's own state: the committed answer, what it shows and its drafts. Released (its drafts dropped) once the
    * editor is unmounted.
    */
  val state: Var[CodeComponentEditorState] = Var(CodeComponentCommits.opened(answer, central))

  private[code] val analysis = CodeComponentAnalysis(state.signal, analyzer, labels.messages)
  private val structureReady = analysis.structureReady
  private val marking = UncommittedMarks(state.signal, conversion, labels.messages,
    labels(Key.Unreadable), labels(Key.Intrinsics), config.signal.map(_.showSilentWarnings).distinct)
  /** The green flags on the first shown line of each main method in the shown program, none without `runMain`. */
  private[code] val printedFlags: Signal[Seq[CodeMirrorEditor.RunFlag]] =
    if runMain.isEmpty then Val(Nil)
    else analysis.mains.combineWith(marking.shownLines(analysis.located.map(_._2).distinct), labels.uml.runMain, runState)
      .map((found, line, label, run) => found.map(main => CodeMirrorEditor.RunFlag(line(main.span.startLine), main.path, label, run))).distinct

  /** The class diagram of the committed program, which the mode, the selection and what the editor shows follow. */
  private val committedDiagram: StrictSignal[UmlClassDiagram] = state.signal.mapLazy(_.committedDiagram)
  private val navigation = CodeComponentNavigation(config.modeVar, language.entryPoint(state.now()), committedDiagram,
    key => keptFromFunction(state.now(), key))
  /** Says why the editor shows a class where Function Mode was chosen, while the drafts or unreadable code that kept it
    * are left.
    */
  private val functionRefused: Signal[Boolean] = navigation.refused.combineWith(navigation.mode, state.signal.map(_.pending).distinct,
    analysis.unreadable).map((refused, mode, pending, unreadable) => refused && mode == Mode.Class && (pending || unreadable)).distinct

  /** The definitions of the shown program text that the exercise locks ([[AllowedChanges.lockedSpans]]). */
  private def lockingExercise: Option[ProgrammingExercise] = mode.configuredExercise.collect {
    case exercise: ProgrammingExercise if exercise.editorConfig.allowedChanges.restricts => exercise
  }

  private def lockedSpans: Signal[Seq[SourceSpan]] = lockingExercise.fold[Signal[Seq[SourceSpan]]](Val(Nil))(exercise => state.signal.map(current => (current.focused, current.written.text)).distinct
    .map((focused, text) => exercise.editorConfig.allowedChanges.lockedSpans(exercise.initProgram, focused.withModuleText(text).state)))

  /** Whether a class diagram's entry is a function the exercise locks: the diagram offers no action changing it. */
  private val lockedEntry: UmlEntityKey => Boolean = {
    val locked = lockingExercise.toSeq.flatMap(exercise => exercise.editorConfig.allowedChanges.lockedFunctions(exercise.initProgram))
    key => key.member.exists(member => locked.exists(AllowedChanges.isMember(_, member.name, key.className)))
  }
  /** What every code editor shows over the shown program text. */
  private val overlays = ProgramOverlays(
    diagnostics = diagnostics.combineWith(analysis.warnings, marking.unreadable).map(_ ++ _ ++ _),
    changes = marking.changes, lineNotes = marking.notes, runFlags = printedFlags, definitions = navigation.definitions,
    locked = lockedSpans)
  private val editorConfig = config.codeMirrorConfigVar
  private val functionEditor = language.functionEditor(logger, state, loadingLabel, editorConfig, overlays)
  private val classEditor = language.classEditor(logger, state, loadingLabel, editorConfig, overlays)

  /** Whether committing the drafts switches what the editor shows: in Function Mode, a function's draft that holds
    * another declaration widens to its class ([[widen]]). Automatic commits wait for an explicit one meanwhile.
    */
  private val switchesView: Signal[Boolean] = navigation.mode.combineWith(functionEditor.widened)
    .map((current, scope) => current == Mode.Function && scope.contains(Scope.Owner)).distinct

  private val commits = CodeComponentCommits(state, answer, partialAnswer, temporaryAnswer, commitRequests, commitDelay,
    switchesView, central, conversion.map(_.flatMap(found => found.analysis.normalization.map(found.state -> _))).distinct,
    normalized)

  override def commitPreview: Signal[CommitPreview] = commits.commitPreview

  private val selection = CodeComponentSelection(state, navigation, commits, committedDiagram, target)
  private val umlConfig = config.signal.map(_.umlConfig).distinct
  /** The structure dialogs reveal what they add as an entry of the module they change, which is the diagram's. */
  private val structure = language.structure(state, navigation.choose.contramap(key => state.now().inDiagram(key)),
    umlConfig.map(_.showStructureButtons).distinct, commits.addModule)

  /** The diagram's requests to reset a function to the template, which the editor's binders commit. */
  private val resetRequests = EventBus[UmlEntityKey]()
  /** The diagram's functions that the template defines differently, as shown (drafts included). */
  private val templateResets = UmlStructureSelector.Resets(
    state.signal.distinctBy(_.whole).combineWith(template).map((current, found) => found.fold(Set.empty[UmlEntityKey])(current.differingFrom)).distinct,
    resetRequests.writer)

  private val diagram = CodeComponentDiagram(state.signal, sources.language, labels, navigation.highlighted, selection.choose,
    structure, focusOn = _.module.foreach(commits.focusOn), structureReady, umlConfig, marking, analysis,
    runMain.map(run => UmlStructureSelector.MainFlags(analysis.allMains, Observer(run), runState)), templateResets, lockedEntry)

  /** The code editors, whose flags and Ctrl/Cmd+clicks act alike. */
  private val codeEditors: Seq[CodeEditorClicks] = Seq(functionEditor, classEditor)

  private val controls = CodeComponentControls(labels, navigation.mode, selection,
    selection.reachable(structureReady), commits, config, viewTabs)

  /** The question about a module of another language; «Show in original language» commits, then asks the owner. */
  private val moduleDialog: Signal[Option[Element]] = central.fold(Val(Option.empty[Element]))(found =>
    ForeignModuleDialog(found, sources.language, humanLanguage, moduleLanguage =>
      mode.switchLanguageCallback.get(moduleLanguage).map(show => () => {
        commits.forceCommit();
        show(StructurePath.program)
      })).element)

  private val presentation = appearance.getOrElse(new EditorAppearance)

  /** What the workspace shows: UML Mode's diagram, or the editor of the shown selection once it is located. */
  private val panel: Signal[Panel] =
    navigation.mode.combineWith(selection.shown, functionEditor.located.combineWith(classEditor.located)).map {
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
  private def onCommit[E <: FragmentCodeEditor[?], A](editor: E)(value: E => Signal[Option[A]]): Signal[Option[A]] =
    value(editor).combineWith(editor.committed).map((found, committed) => found.filter(_ => committed)).distinct

  /** Shows a committed function that outgrew the function editor in its class's editor, continuing at the same place. */
  private def widen(scope: Scope): Unit = {
    // The class editor receives the cursor before the switch mounts it.
    if scope == Scope.Owner then functionEditor.printedCursor.foreach(classEditor.placeCursor)
    navigation.widen(Mode.Function, scope)
  }

  /** The heading of `view` showing `key`; a box of module code is named as it is. */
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
          child.text <-- panel.combineWith(selection.shown, labels.all, labels.diagramHeading, committedDiagram).map(heading))),
        span(cls := "java-function-editor__sync sr-only", role := "status", aria.live := "polite",
          child.text <-- labels.select(panel)(_.status)),
        child.maybe <-- functionRefused.map(Option.when(_)(span(cls := "java-function-editor__module-clash", role := "status",
          child.text <-- labels(Key.FunctionViewRefused)))),
        // A rename whose module path another module has keeps the module's path.
        child.maybe <-- state.signal.map(_.clashing).distinct.combineWith(labels(Key.ModuleClash)).map((clash, text) =>
          clash.map(path => span(cls := "java-function-editor__module-clash", role := "status", text.filledIn(Seq(path)))))),
      div(cls := "java-function-editor__editor-panel",
        child <-- panel.map {
          case Panel.Uml => div(cls := "java-function-editor__uml", diagram.element)
          case Panel.Function => functionEditor.getDomElement()
          case Panel.Class => classEditor.getDomElement()
          case Panel.Empty => div(cls := "java-function-editor__editor-placeholder",
            strong(child.text <-- labels(Key.ChooseEntry)),
            span(child.text <-- labels(Key.ChooseEntryHint)))
        },
        span(cls <-- structureReady.map(if _ then "java-function-editor__draft-warning java-function-editor__draft-warning--hidden"
        else "java-function-editor__draft-warning"),
          child.text <-- labels(Key.DraftWarning)),
        // A draft whose commit would switch the view waits for an explicit commit, which this says.
        span(cls <-- switchesView.map(if _ then "java-function-editor__draft-warning"
        else "java-function-editor__draft-warning java-function-editor__draft-warning--hidden"),
          role := "status", child.text <-- labels(Key.CommitSwitchesViewHint))))

  override lazy val toolbarControls: Element = controls.toolbar

  override def configControls: Element = controls.settings

  /** The commits, the selection's focus, and the editors following it: they open what it shows. Once their fragment is
    * committed ([[FragmentCodeEditor.committed]]), the selection follows the function edited in Function Mode and a
    * function holding several declarations widens to its class; while drafts are left, the edited fragment stays.
    */
  private val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(ctx => presentation.watch(ctx.owner)),
    commits.binders,
    selection.binders,
    runMain.fold(emptyMod)(run => EventStream.merge(codeEditors.map(_.mainRuns) *) --> (run(_))),
    resetRequests.events.withCurrentValueOf(template).collect { case (key, Some(found)) => (key, found) } -->
      ((key, found) => commits.resetFunction(found, key)),
    selection.shown --> (_.foreach(open)),
    selection.targeting,
    // Ctrl/Cmd+click on a name chooses its definition, as a click in the diagram does.
    EventStream.merge(codeEditors.map(_.definitionClicks) *) --> (selection.goTo(_)),
    onCommit(functionEditor)(_.targetInAnswer) --> (_.foreach((function, program) => navigation.follow(language.functionKey(program, function)))),
    onCommit(functionEditor)(_.widened).changes.collect { case Some(scope) => scope } --> (widen(_)),
    // An editor opened on an empty program (a pseudo answer before it is converted) opens at the entry point of the
    // program it then gets, as opening that program does.
    committedDiagram.map(_.editable.classes.isEmpty).distinct.changes.filterNot(identity) -->
      (_ => navigation.opened(language.entryPoint(state.now()))),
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
  /** Whether `current` holds code outside the function of the committed diagram's entry `key` (in another definition,
    * or in its class or program as a whole) that is drafted or that the grammar cannot read
    * ([[ProgramCommits.unreadableOutside]]): Function Mode, which shows only the function, then shows its class instead
    * ([[CodeComponentNavigation]]).
    */
  private[ComponentEditor] def keptFromFunction(current: CodeComponentEditorState, key: UmlEntityKey): Boolean =
    current.committedDiagram.pathOf(key).exists(function => ProgramCommits.unreadableOutside(current.focused, function) ||
      current.uncommittedChanges.exists { (path, text) =>
        !path.startsWith(function) && ProgramCommits.pending(current.focused, Map(path -> text))
      })

  /** The central answer an editor in Eva shows (part of): `answer`, written as `partial` (MINOR) and `temporary`
    * (TEMPORARY) changes, and the texts of the dialogs about what it does not show as it is.
    */
  final case class Central(answer: Var[ProgrammingState], partial: Option[Var[ProgrammingState]],
      temporary: Option[Var[ProgrammingState]], texts: Signal[EvaStateDialogTexts])

  /** What the workspace shows, with the status announcing it. */
  private enum Panel(val status: Key) {
    case Function extends Panel(Key.ViewFunction)
    case Class extends Panel(Key.ViewClass)
    case Uml extends Panel(Key.ViewUml)
    case Empty extends Panel(Key.ViewEmpty)
  }
}
