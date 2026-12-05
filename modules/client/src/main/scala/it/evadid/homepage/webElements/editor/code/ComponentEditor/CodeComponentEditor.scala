package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EditorAppearance, ProgrammingStateView}
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaClassDiagramControls, EvaCommitControls, EvaConfigControls, EvaConversionController, EvaEditorContext, EvaEditorTab, EvaToolbarControls}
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


/** Edits a structured answer of `language` (Java or Python) by its components: its classes as a UML diagram in Eva's
  * class diagram tab, and the selection in the language's function editor or class editor, or the full source. The
  * editors and the diagram observe the editor's own [[state]]. Its modes are Eva toolbar controls, the diagram's
  * contents Eva settings; both and the CodeMirror settings are `config`.
  *
  * The editors change only the drafts of [[state]] ([[CodeComponentEditorState]]); nothing reaches the central
  * `answer` until [[CodeComponentCommits]] commits them, which switching the mode or entry also does first. The mode
  * and selection follow the committed program ([[CodeComponentNavigation]]). The worker's analysis
  * ([[CodeComponentAnalysis]]) and [[UncommittedMarks]] give what the code editors show over the program text
  * ([[ProgramOverlays]]) and the diagram's notes and flags.
  *
  * Its modules in `language` are edited one at a time: the diagram shows all their classes, choosing one edits its
  * module ([[CodeComponentCommits.focusOn]]), and Program Mode of several modules asks before merging them into one
  * ([[ProgrammingStateConverter.mergeModules]], a MINOR change).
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
) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls with EvaClassDiagramControls with EvaCommitControls {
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
  private val structure = language.structure(state, navigation.choose, structureButtonsShown, commits.addModule)

  /** Edits the module holding the diagram class `umlClass` (its drafts committed first): the state the editor then has. */
  private def focusOn(umlClass: it.evadid.vm.naming.BeEntityName): CodeComponentEditorState =
    state.now().moduleOf(umlClass).fold(state.now())(commits.focusOn)

  /** The structure buttons of `umlClass`, acting on its module. */
  private def acting(umlClass: UmlClass, actions: Seq[CodeComponentLanguage.Action]): Seq[CodeComponentLanguage.Action] =
    actions.map(action => action.copy(run = () => { focusOn(umlClass.sourceKey); action.run() }))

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

  /** Switching the editor (its mode or entry) commits the drafts first. */
  private def switchTo(mode: Mode): Unit = { commits.forceCommit(); navigation.switchTo(mode) }
  private val choose: Observer[UmlEntityKey] = Observer(key => { commits.forceCommit(); navigation.choose.onNext(key) })

  /** The definition the editor shows of `current`: what the navigation highlights in its committed program, or the
    * whole program.
    */
  private def showing(current: CodeComponentEditorState): StructurePath = {
    val diagram = current.committedDiagram
    navigation.position.highlight(diagram).flatMap(diagram.pathOf).getOrElse(StructurePath.program)
  }
  /** Changes of what the editor shows; each writes [[showing]] of the state as it is then, so the last one wins. */
  private val currentlyShowing: Signal[StructurePath] = navigation.highlighted.combineWith(committedDiagram)
    .map((key, diagram) => key.flatMap(diagram.pathOf).getOrElse(StructurePath.program)).distinct

  /** What every code editor shows over the shown program text. */
  private val overlays = ProgramOverlays(
    diagnostics = diagnostics.combineWith(analysis.warnings, marking.unreadable).map(_ ++ _ ++ _),
    changes = marking.changes, lineNotes = marking.notes, runFlags = printedFlags, definitions = navigation.definitions)

  /** A class diagram button changing the structure, which waits while the source has unfinished brackets or comments. */
  private def structureButton(action: CodeComponentLanguage.Action, modifiers: Modifier[HtmlElement]*): Element =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- action.label, onClick --> (_ => action.run()),
      disabled <-- structureReady.map(!_), modifiers)

  private val diagram = UmlStructureSelector(diagramModel.combineWith(libraryClasses).map(_.including(_)), navigation.highlighted, choose,
    classFooter = umlClass => div(
      children <-- navigation.highlighted.map(_.filter(key => key.className == umlClass.name && isFunction(key))).combineWith(structureButtonsShown)
        .map((selected, shown) => if shown then acting(umlClass, selected.toSeq.flatMap(structure.functionActions(umlClass, _))).map(structureButton(_)) else Nil),
      children <-- structureButtonsShown.map(shown => if shown then acting(umlClass, structure.addMembers(umlClass)).map(structureButton(_)) else Nil)),
    trailing = child.maybe <-- structureButtonsShown.map(shown => Option.when(shown)(structureButton(structure.addClass, cls := "uml-add-class"))),
    showPrivateMembers = umlConfig.map(_.shouldShowPrivateMembers),
    labels = labels.uml,
    notes = marking.diagramNotes,
    information = marking.diagramInformation,
    unknown = analysis.unknownClasses,
    editable = structureReady,
    mainFlags = runMain.map(run => UmlStructureSelector.MainFlags(analysis.mains.map(_.map(_.path).toSet).distinct, Observer(run), runState)))
  private val functionEditor = language.functionEditor(logger, state, loadingLabel, editorConfig, overlays)
  private val classEditor = language.classEditor(logger, state, loadingLabel, editorConfig, overlays)
  /** The full source's text, written as typed ([[CodeComponentEditorState.withText]]). */
  private val source = state.zoomLazy(_.text)((current, text) => current.withText(text)).distinct
  /** Where the full source continues after a draft widened into it. */
  private val sourceCaret = Var(Option.empty[Int])
  private val sourceEditor = CodeMirrorEditor(logger, source, language = sources.language, config = editorConfig,
    diagnostics = overlays.diagnostics, loadingLabel = loadingLabel, caret = sourceCaret,
    lineNotes = overlays.lineNotes, changeMarks = overlays.changeMarks, runFlags = overlays.runFlags,
    dependencies = state.signal.map(_.availableDependencies).distinct, definitions = overlays.definitions,
    sameSource = (left, right) => left == right || { val current = state.now(); current.withText(left) == current.withText(right) })
  /** The code editors of every mode, whose flags and Ctrl/Cmd+clicks act alike. */
  private val codeEditors: Seq[CodeEditorClicks] = Seq(sourceEditor, functionEditor, classEditor)

  private val presentation = appearance.getOrElse(new EditorAppearance)

  /** Whether the editor's answer has several modules, which the full source shows only once merged. */
  private val severalModules: Signal[Boolean] = state.signal.map(_.fullProgram.modules.size > 1).distinct

  private val panel: Signal[Panel] =
    navigation.mode.combineWith(navigation.selection, functionEditor.located.combineWith(classEditor.located), severalModules).map {
      case (Mode.Program, _, _, true) => Panel.Merge
      case (Mode.Program, _, _, _) => Panel.Source
      case (Mode.Function, Some(key), (true, _), _) if isFunction(key) => Panel.Function
      case (Mode.Class, Some(_), (_, true), _) => Panel.Class
      case _ => Panel.Empty
    }.distinct

  override def dismissOnOutsideClick: Boolean = false

  /** Points the editors at a diagram selection: its class (editing its module), and the function if one is selected. */
  private def open(key: UmlEntityKey): Unit =
    state.now().diagram.sourceKey(key).foreach { className =>
      def show(): Unit = {
        val current = state.now()
        classEditor.select(className)
        key.member.filter(_.kind == UmlEntityKind.Attribute).foreach(member => structure.chooseAttribute(className, member.name))
        if isFunction(key) then language.function(current, key).fold(functionEditor.clear())(functionEditor.select)
      }
      val before = state.now()
      if before.moduleOf(className).forall(_ == before.focus) then show()
      else {
        focusOn(className)
        // Once the focused module is set (in the transaction that sets it, queued before this one).
        new com.raquo.airstream.core.Transaction(_ => show())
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

  /** What merging the editor's modules into one (the full source's text) reports, `None` while it is computed; only in
    * Program Mode with several modules.
    */
  private val merging: Signal[Option[(ProgrammingStateTextBased, PipelineResult[ConvertedState])]] =
    panel.combineWith(state.signal.map(_.fullProgram).distinct).flatMapSwitch {
      case (Panel.Merge, program) => EventStream.fromFuture(Future(program -> ProgrammingStateConverter.mergeModules(program, sources.language)))
        .map(Option(_)).toSignal(None)
      case _ => Val(None)
    }

  /** Writes the editor's modules `from` merged into one (`result`) as a MINOR change, once the drafts are committed,
    * while the editor's answer is still `from`.
    */
  private def merge(from: ProgrammingStateTextBased, result: PipelineResult[ConvertedState]): Unit = {
    commits.forceCommit()
    result.toOption.map(_.state).foreach {
      case merged: ProgrammingStateTextBased if state.now().fullProgram == from && answer.now() == from && !state.now().pending =>
        partialAnswer.getOrElse(answer).set(merged)
      case _ => ()
    }
  }

  /** The question before the full source of several modules: what merging them reports, «Merge and display» or showing
    * the classes instead.
    */
  private def mergeQuestion: Element = div(cls := "java-function-editor__merge",
    child <-- merging.combineWith(state.signal.map(_.fullProgram.modules.map(_.id.name)).distinct, labels.all, labels.stateDialogs, humanLanguage)
      .map { (result, modules, texts, dialogTexts, human) =>
        EvaStateDialogs.dialog(texts(Key.MergeTitle), texts(Key.MergeDescription).replace("{count}", modules.size.toString)
            .replace("{modules}", modules.mkString(", ")),
          result.fold(Seq[Modifier[HtmlElement]](p(dialogTexts.analysing)))((_, found) => EvaStateDialogs.report(found, dialogTexts, human)),
          Seq(button(typ := "button", cls := "eva-state-dialog__convert", texts(Key.MergeConvert),
              disabled := !result.exists(_._2.toOption.nonEmpty), onClick --> (_ => result.foreach(merge))),
            button(typ := "button", cls := "eva-state-dialog__cancel", texts(Key.MergeCancel), onClick --> (_ => switchTo(Mode.Class)))))
      })

  private def heading(view: Panel, key: Option[UmlEntityKey], texts: Map[Key, String], sourceHeading: String): String = view match {
    case Panel.Source | Panel.Merge => sourceHeading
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
          child.text <-- labels.select(panel)(_.status)),
        // A rename whose module path another module has keeps the module's path.
        child.maybe <-- state.signal.map(_.clashing).distinct.combineWith(labels(Key.ModuleClash)).map((clash, text) =>
          clash.map(path => span(cls := "java-function-editor__module-clash", role := "status", text.replace("{path}", path))))),
      div(cls := "java-function-editor__editor-panel",
        child <-- panel.map {
          case Panel.Source => div(cls := "java-function-editor__source", sourceEditor.getDomElement())
          case Panel.Merge => mergeQuestion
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
        switchTo, mode => structureReady.map(_ || mode == Mode.Program)),
      shownOrHidden("private-members", Key.PrivateMembers, config.privateMembersShownVar),
      shownOrHidden("structure-buttons", Key.StructureButtons, config.structureButtonsShownVar),
      shownOrHidden("flowchart", Key.FlowchartGutter,
        editorConfig.zoomLazy(_.showFlowchartGutter)((current, shown) => current.copy(showFlowchartGutter = shown))))
  }

  /** The commits, and the editors following the selection. Once their fragment is committed
    * ([[FragmentCodeEditor.committed]]), the selection follows the function edited in Function Mode and the mode widens
    * to show a fragment that holds several declarations; while drafts are left, the edited fragment stays.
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
    navigation.selection --> (_.foreach(open)),
    // The definition its owner selected for it: the whole program, or the entry of its path.
    target --> (_.foreach(path => if path.isProgram then navigation.switchTo(Mode.Program)
      else committedDiagram.now().entityOf(path).foreach(navigation.choose.onNext))),
    // Ctrl/Cmd+click on a name chooses its definition, as a click in the diagram does.
    EventStream.merge(codeEditors.map(_.definitionClicks)*) --> { name =>
      commits.forceCommit()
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
    case Source extends Panel(Key.ViewSource)
    case Merge extends Panel(Key.ViewSource)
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
