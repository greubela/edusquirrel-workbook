package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement}
import it.evadid.homepage.webElements.editor.abstractions.SimpleWebEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.Future

/** One language editor bound to the answer, in an [[HtmlTabbedElement]] of the configured languages: the language
  * tabs, then the editor's [[EvaToolbarControls]], form one toolbar line above it. Beside it, Eva adds its settings
  * ([[EditorConfigSideTab]]), the class diagram ([[EditorClassDiagramSideTab]]) and the console with the project
  * download ([[EditorProgramOutputSideTab]]).
  *
  * Each typing editor publishes after a pause, focus loss, page hiding or unmount; the structure editors keep drafts
  * until they commit them ([[EvaCommitControls]]). The selected tab follows the answer's representation; choosing
  * another one is [[EvaConversionController]]'s conversion, after the editor's drafts are committed. The other tabs
  * stay disabled until `analyzer` has first analysed what converting the answer (as that commit writes it) does, then
  * follow its latest analysis, kept while a newer one is pending: a blocked
  * language stays disabled with its reason, one converting with changes, or whose commit rewrites drafts, is marked
  * with a warning listing them, as are Run and the green flags while that commit would rewrite code. The configured
  * languages and Snap's configuration determine the tabs, whose change rebuilds the tabs and the editor; the
  * structure editors observe and change their part of the configuration without being rebuilt.
  */
final case class EvaEditor(
    underlyingVar: Var[ProgrammingState],
    config: Var[EvaEditorConfig],
    environment: EvaEditorEnvironment,
    choices: Option[Seq[EvaEditorTab]] = None,
    /** The workbook's programming language: the editor converts the answer to it when it offers that language, and
      * its tabs set it. Without one, a tab converts the answer directly.
      */
    language: Option[Var[ProgrammingLanguage]] = None,
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared
) extends SimpleWebEditor[ProgrammingState, EvaEditorConfig] {
  val appearance: EditorAppearance = EditorAppearance()

  /** The structure editors' part of the configuration, which they observe and change while they are shown. */
  private val fractionalConfig = config.zoomLazy(_.fractionalConfig)((current, fractional) => current.copy(fractionalConfig = fractional))
  /** Snap's part, which its settings change; a change rebuilds the tabs and so the Snap editor. */
  private val snapConfig = config.zoomLazy(_.snapConfig)((current, snap) => current.copy(snapConfig = snap))

  private def tabsFor(current: EvaEditorConfig): Seq[EvaEditorTab] =
    choices.getOrElse(EvaEditorConfig.tabs(current.enabledLanguages, current.snapConfig)).distinctBy(_.language)
  /** For lookups by language; the rendered tabs come from `tabsSignal`, whose identity selects the editor. */
  private def tabs: Seq[EvaEditorTab] = tabsFor(config.now())
  private val tabsSignal = config.signal.distinctBy(current => (current.enabledLanguages, current.snapConfig)).map(tabsFor)
  /** The selected editor's drafts, once mounted: the tabs creating it need the conversion that observes it. */
  private def committing: Signal[Option[EvaCommitControls]] =
    Val(()).flatMapSwitch(_ => editor.map(_.collect { case controls: EvaCommitControls => controls }))
  /** What committing the selected editor's drafts rewrites. */
  private val rewrites: Signal[Seq[it.evadid.vm.conversion.ConversionChange]] = committing.flatMapSwitch(_.fold(Val(Seq.empty))(_.forcedRewrites))
  private val conversion = EvaConversionController(underlyingVar,
    committing.flatMapSwitch(_.fold(underlyingVar.signal)(_.forcedAnswer)), tabsSignal.map(_.map(_.language)), analyzer)
  /** What committing the drafts before running rewrites, which Run and the green flags warn of. */
  private val runWarning: Signal[Option[String]] = rewrites.combineWith(environment.labels.conversion, environment.humanLanguage)
    .map((found, texts, human) => texts.committing(found, human))
  /** Runs of a main method chosen in the editor (its green flag), which the program output tab then shows. */
  private val mainRuns = new EventBus[StructurePath]
  private val context = EvaEditorContext(environment, appearance, conversion.marker, conversion.analysed,
    conversion.commitRequests.mergeWith(environment.commitRequests),
    runMain = environment.trace.map(trace => main => {
      trace.run(AnnotationRequest.RunMain(main))
      mainRuns.emit(main)
    }),
    runWarning = runWarning)
  private val selected = underlyingVar.signal.combineWith(tabsSignal).map((source, current) =>
    current.find(_.language == source.associatedLanguage)).distinct

  private val languageTabs = HtmlTabbedElement[EvaEditorTab.Binding, EvaEditorTab](
    tabsSignal, EvaEditorTab.Binding(underlyingVar, fractionalConfig, snapConfig, context), selected, choose, environment.labels.languages,
    availability = tab => conversion.target(tab.language).combineWith(environment.labels.conversion, environment.humanLanguage, rewrites)
      .map((target, texts, human, rewritten) => texts.availability(target, human, rewritten)).distinct,
    placeholder = () => div(child.text <-- environment.labels.unavailable))

  /** The selected tab's editor, created once per selection and shared by the toolbar, the workspace and the
    * configuration tab.
    */
  private val editor: Signal[Option[HtmlAppElement]] = languageTabs.selectedContent

  def selectedLanguage: Option[ProgrammingLanguage] = tabs.find(_.language == underlyingVar.now().associatedLanguage).map(_.language)

  def error: Option[EvaConversionFailure] = conversion.error

  /** Convert the bound answer; its resulting representation determines the active editor. */
  def setActiveTab(language: ProgrammingLanguage): Future[Unit] =
    tabs.find(_.language == language).fold(Future.unit)(conversion.switchTo)

  /** A tab click sets the workbook's language when there is one (which then converts the answer), else converts. */
  private def choose(tab: EvaEditorTab): Unit = language.fold(conversion.switchTo(tab))(_.set(tab.language))

  /** Choosing an editing mode shows the class diagram, which highlights what the mode edits; running a main method
    * shows the program output.
    */
  override def sideTabRequests: EventStream[String] = EventStream.merge(editor.flatMapSwitch {
    case Some(diagram: EvaClassDiagramControls) => diagram.diagramRequests.mapTo(EditorClassDiagramSideTab.key)
    case _ => EventStream.empty
  }, mainRuns.events.mapTo(EditorProgramOutputSideTab.key))

  override def sideTabs: Seq[HtmlTabElement[Any]] =
    Seq(EditorConfigSideTab(editor, environment.labels), EditorClassDiagramSideTab(editor, environment.labels)) ++
      environment.trace.map(EditorProgramOutputSideTab(underlyingVar.signal, environment, _, runWarning))

  private def conversionNotice: Signal[Option[Element]] =
    conversion.lastOutcome.combineWith(environment.labels.switchFailed, environment.labels.conversion, environment.humanLanguage).map {
      case (Some(result), prefix, texts, human) => EvaConversionFailure.of(result) match {
        case Some(failure) => Some(div(cls := "eva-editor__error", role := "alert", s"$prefix: ${texts.describe(failure, human)}"))
        // A successful switch may lose functionality: what it loses, under the heading.
        case None => Option.when(result.messages.nonEmpty)(div(cls := "eva-editor__error eva-editor__error--warning",
          role := "status", strong(texts.warnings), result.messages.map(message => div(message.message.getInLanguage(human)))))
      }
      case _ => None
    }

  override def getDomElement(): Element = languageTabs.element(
    root = Seq(
      cls <-- selected.map(tab => "eva-editor editor-appearance" + tab.fold("")(_.css)),
      dataAttr("editor-theme") <-- appearance.theme,
      conversion.binders,
      language.map(_.signal.distinct --> (chosen => tabs.find(_.language == chosen).foreach(conversion.switchTo))),
      onMountCallback(context => appearance.watch(context.owner))),
    header = Seq(cls := "eva-editor__toolbar",
      child.maybe <-- editor.map(_.collect { case controls: EvaToolbarControls => controls.toolbarControls }),
      child.maybe <-- conversionNotice),
    panelModifiers = Seq(cls := "eva-editor__content"),
    // An editor for a single language offers no language choice.
    onlyWithChoice = true)

  override def dismissOnOutsideClick: Boolean = false
}
