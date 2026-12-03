package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.EditorAppearance
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaClassDiagramControls, EvaConfigControls, EvaConversionController, EvaEditorContext, EvaEditorTab, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{structureButtonsShownVar, codeMirrorConfigVar, modeVar, privateMembersShownVar}
import it.evadid.util.logging.Logger
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.code.defining.BeUnknownDependency
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}


/** Edits a structured answer of `language` (Java or Python) by its components: its classes as a UML diagram in Eva's
  * class diagram tab, and the selection in the language's function editor or class editor, or the full source. The
  * editors and the diagram observe the same answer Var. Its modes are Eva toolbar controls, the diagram's contents
  * Eva settings; both and the CodeMirror settings are `config`.
  *
  * The editors edit the answer's sources as shown, which [[CommittedAnswer]] commits by size; [[UncommittedMarks]]
  * marks what is not committed yet and what switching editors or languages changes.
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
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    /** The latest conversion analysis of the answer: what reading it into the shared tree changes. */
    conversion: Signal[Option[EvaConversionController.Analysed]] = Val(None),
    humanLanguage: Signal[HumanLanguage] = Val(English),
    /** Runs the answer from its main method at a path ([[EvaEditorContext.runMain]]); without it, no main has a flag. */
    runMain: Option[StructurePath => Unit] = None
)(using programming: S <:< ProgrammingState) extends HtmlAppElement with EvaToolbarControls with EvaConfigControls with EvaClassDiagramControls {
  import CodeComponentEditor.*
  import CodeComponentNavigation.isFunction
  private val labels = language.labels
  private val sources = language.sources

  private val committed = CommittedAnswer(answer)(using sources)

  /** The answer's sources as the editors show and change them ([[CommittedAnswer.shown]]). */
  val state: Var[S] = committed.shown

  private val diagramModel = state.signal.map(language.diagram)
  private val analysis = analyzer.statusOf(state.signal.map(programming))
  /** The «library» boxes of the answer's own dependencies, shown also while the program does not compile. */
  private val libraryClasses = state.signal.map(current => programming(current).availableDependencies).distinct.map(language.libraries)
  /** The «unknown» boxes of what the program uses without defining it, from the worker's analysis: the last result
    * stays, marked pending, while the next is analysed.
    */
  private val unknownClasses = ProgramAnalyzer.latest(analysis, Option.empty[BeUnknownDependency])(_.unknownDependency)
    .combineWith(analysis.map(_ == ProgramAnalyzer.Status.Pending))
    .map((unknown, pending) => UmlStructureSelector.Unknown(unknown.fold(UmlClassDiagram(Nil))(ProgrammingStateConverter.unknownUmlDiagram), pending))
  /** The committed program's main methods ([[ProgrammingStateConverter.mainEntries]]) from the worker's analysis, the
    * last ones kept while the next is analysed: their green flags run them.
    */
  private val mains: Signal[Vector[MainEntry]] = ProgramAnalyzer.latest(analysis, Vector.empty[MainEntry])(_.mains).distinct
  /** Located warnings (unknown dependencies, unreadable statements), only while the analysis describes the current source. */
  private[code] val warnings = analysis.combineWith(labels.warnings.all).map {
    case (ProgramAnalyzer.Status.Ready(result), texts) => result.warnings.map(warning =>
      CodeMirrorEditor.mark(warning, texts(warning.kind).replace("{name}", warning.subject)))
    case _ => Nil
  }
  private val marking = UncommittedMarks(answer.signal, () => answer.now(), language.diagram, conversion, humanLanguage,
    labels(Key.Unreadable), labels(Key.Transformation))(using sources)
  /** Marks of the program; the fragment editors show those within their fragment, the full source its own layout's. */
  private lazy val marks = diagnostics.combineWith(warnings, marking.joinedUnreadable).map(_ ++ _ ++ _)
  private lazy val printedMarks = diagnostics.combineWith(warnings, marking.printedUnreadable).map(_ ++ _ ++ _)
  /** Whether every source closes its brackets, strings and comments, so that its declarations can be read. */
  private val structureReady = state.signal.map(current => sources.sources(current).forall((_, code) => sources.balanced(code))).distinct

  private val umlConfig = config.signal.map(_.umlConfig).distinct
  private val structureButtonsShown = umlConfig.map(_.showStructureButtons).distinct
  private val editorConfig = config.codeMirrorConfigVar

  private def editableDiagram(): UmlClassDiagram = language.diagram(state.now()).editable
  private val navigation = CodeComponentNavigation(config.modeVar, language.entryPoint(state.now()), () => editableDiagram())
  private val structure = language.structure(committed.committingActions, navigation.choose, structureButtonsShown)

  private def actionButton(action: CodeComponentLanguage.Action, modifiers: Modifier[HtmlElement]*): Element =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- action.label, onClick --> (_ => action.run()), modifiers)

  private val diagram = UmlStructureSelector(diagramModel.combineWith(libraryClasses).map(_.including(_)), navigation.highlighted, navigation.choose,
    classFooter = umlClass => div(
      children <-- navigation.highlighted.map(_.filter(key => key.className == umlClass.name && isFunction(key))).combineWith(structureButtonsShown)
        .map((selected, shown) => if shown then selected.toSeq.flatMap(structure.functionActions(umlClass, _)).map(actionButton(_)) else Nil),
      children <-- structureButtonsShown.map(shown => if shown then structure.addMembers(umlClass).map(actionButton(_, disabled <-- structureReady.map(!_))) else Nil)),
    trailing = child.maybe <-- structureButtonsShown.map(shown => Option.when(shown)(
      actionButton(structure.addClass, cls := "uml-add-class", disabled <-- structureReady.map(!_)))),
    showPrivateMembers = umlConfig.map(_.shouldShowPrivateMembers),
    labels = labels.uml,
    notes = marking.diagramNotes,
    unknown = unknownClasses,
    mainFlags = runMain.map(run => UmlStructureSelector.MainFlags(mains.map(_.map(_.path).toSet).distinct, Observer(run))))
  private val functionEditor = language.functionEditor(logger, state, loadingLabel, editorConfig, marks)
  private val classEditor = language.classEditor(logger, state, loadingLabel, editorConfig, marks)
  private val source = state.zoomLazy(sources.printed)((current, text) => language.parse(text, current)).distinct
  /** Where the full source continues after a draft widened into it. */
  private val sourceCaret = Var(Option.empty[Int])
  private lazy val sourceEditor = CodeMirrorEditor(logger, source, language = sources.language, config = editorConfig,
    diagnostics = printedMarks, loadingLabel = loadingLabel, caret = sourceCaret,
    lineNotes = marking.printedNotes,
    changeMarks = marking.printedChangeMarks,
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
    committed.binders,
    marking.joinedChanges --> functionEditor.uncommitted.writer,
    marking.joinedChanges --> classEditor.uncommitted.writer,
    marking.joinedNotes --> functionEditor.lineNotes.writer,
    marking.joinedNotes --> classEditor.lineNotes.writer,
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
        conversion = context.conversion,
        humanLanguage = context.environment.humanLanguage,
        runMain = context.runMain)
    }
  }
}
