package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest, RunnableProgram}

import it.evadid.vm.state.GdpDeployedProgram

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.homepage.webElements.download.ProjectDownloadButton
import it.evadid.homepage.webElements.editor.abstractions.{Editor, EditorSettings}
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorContext.ShownIn
import it.evadid.homepage.webElements.editor.code.eva.live.LiveSession
import it.evadid.homepage.webElements.editor.code.eva.program.{ProgramRunState, ProgrammingExecutionPanel}
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.conversion.{Consequence, ConversionChange}
import it.evadid.vm.conversion.layer.{Messages, StructurePath}
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.vm.state.{ProgrammingState, PseudoProgrammingState}
import it.evadid.workbook.interactions.programming.GdpDeployedData

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** One language editor bound to the answer, in an [[HtmlTabbedElement]] of the configured languages. Its toolbar
  * above the editor is one row: the language tabs at the left and the editor's view tabs ([[EvaToolbarControls]]) at
  * the right. Its footer below the editor holds the answer's history and project transfers ([[EvaProjectControls]])
  * at the left, the editor's commit button at the right and, between them, the only place for notices (a language
  * switch's failure or warnings, [[EvaPseudoDialog]]): a change notice is a closed line that opens above the footer. Beside it, Eva adds the
  * console ([[EditorProgramOutputSideTab]]); its settings are the user's, on the settings page
  * ([[EvaEditorEnvironment.openSettings]]).
  *
  * Each typing editor publishes after a pause, focus loss, page hiding or unmount; the structure editors keep drafts
  * until they commit them ([[EvaCommitControls]]). The selected tab follows the answer's representation; choosing
  * another one is [[EvaConversionController]]'s conversion, after the editor's drafts are committed. An answer whose
  * modules are written in several languages shows its first module's language, or the one chosen for it
  * ([[showLanguage]], a tab click or an editor's «Show in original language»), without converting. A pseudo answer
  * ([[PseudoProgrammingState]]) is converted only when the student
  * asks: [[EvaPseudoDialog]] above the editor, a save, or a tab click; the workbook's language does not convert it. Any
  * other answer in another language than the workbook's is converted to it at once where that changes nothing;
  * otherwise Eva asks whether to convert it, listing every change, or to choose the answer's language for the
  * workbook ([[languageDialog]]). The other tabs
  * are disabled while `forms` analyses what converting the answer (as that commit writes it)
  * does, at first and on every change (a click meanwhile converts once it arrives), then follow that analysis: a blocked
  * language stays disabled with its reason, one converting with changes is marked with a warning listing them. Run, the green flags and `runMain` follow one [[ProgramRunState]] of what running
  * executes, the answer as that commit writes it: disabled while it is analysed, disabled with the reason while drafts
  * stay behind or it cannot run, warned with what running changes ([[EvaConversionController.Analysed.running]]).
  * Committing itself never warns: it stores the text as typed. The configured
  * languages and Snap's configuration determine the tabs, whose change rebuilds the tabs and the editor; the
  * structure editors observe and change their part of the configuration without being rebuilt.
  */
final case class EvaEditor(
    answer: Var[ProgrammingState],
    config: Var[EvaEditorConfig],
    environment: EvaEditorEnvironment,
    choices: Option[Seq[EvaEditorTab]] = None,

    /** The workbook's programming language, which its tabs of the workbook's languages set. While the answer is in
      * another of the workbook's languages, Eva converts it at once where that changes nothing, and otherwise asks
      * ([[languageDialog]]). Without one, a tab converts the answer directly.
      */
    language: Option[WorkbookLanguage] = None,
    forms: ProgramForms = PageWorkers.programForms
) extends Editor[ProgrammingState] {

  override def showsHistory: Boolean = environment.history.isDefined

  val appearance: EditorAppearance = EditorAppearance()

  /** The structure editors' configuration, which they observe and change while they are shown. */
  private val fractionalConfig = environment.structureEditorConfig

  private def tabsFor(current: EvaEditorConfig): Seq[EvaEditorTab] =
    choices.getOrElse(EvaEditorConfig.tabs(current.enabledLanguages, current.snapConfig)).distinctBy(_.language)

  /** For lookups by language; the rendered tabs come from `tabsSignal`, whose identity selects the editor. */
  private def tabs: Seq[EvaEditorTab] = tabsFor(config.now())

  private val tabsSignal = config.signal.distinctBy(current => (current.enabledLanguages, current.snapConfig)).map(tabsFor)

  /** The selected editor's drafts, once mounted: the tabs creating it need the conversion that observes it. */
  private def committing: Signal[Option[EvaCommitControls]] =
    Val(()).flatMapSwitch(_ => editor.map(_.collect { case controls: EvaCommitControls => controls }))

  /** How committing the selected editor's drafts behaves; none for editors without drafts. */
  private val preview: Signal[Option[CommitPreview]] = committing.flatMapSwitch(_.fold(Val(None))(_.commitPreview.map(Some(_))))
  /** The answer as committing the selected editor's drafts writes it: what switching languages converts and what
    * running executes.
    */
  private val forcedAnswer: Signal[ProgrammingState] =
    preview.combineWith(answer.signal).map((found, answer) => found.fold(answer)(_.written)).distinct
  private val conversion = EvaConversionController(answer, forcedAnswer, tabsSignal.map(_.map(_.language)), forms)
  /** Whether what running executes can run, which Run, the green flags and `runMain` follow: the forced commit's answer,
    * unless it leaves drafts, warned with what running changes; shown with the code each change changes.
    */
  private val run: Signal[ProgramRunState.Shown] = ProgramRunState.shown(ProgramRunState.of(forcedAnswer,
    preview.map(_.fold(Option(Seq.empty[StructurePath]))(_.leftOnceAnalysed)).distinct,
    conversion.analysed.map(analysed => ProgramRunState.running(analysed.toVector.flatMap(_.running))).distinct, forms),
    environment.labels, conversion.analysed.map(analysed => (change: ConversionChange) => analysed.flatMap(_.code(change))))
  /** Main methods chosen in the editor (their green flags), run while what running executes can run. */
  private val mainRequests = new EventBus[StructurePath]
  /** Runs of a main method chosen in the editor, which the program output tab then shows. */
  private val mainRuns = new EventBus[StructurePath]
  /** Requested downloads, in the language Eva shows. */
  private val downloadRequests = new EventBus[ProgrammingLanguage]
  /** The language chosen to show an answer of several languages in, with the definition to select there
    * ([[showLanguage]]); it applies while the answer has modules of that language.
    */
  private val shown = Var(Option.empty[ShownIn])
  /** Which view the selected tab shows ([[EditorViews]]); choosing a tab shows its editor. */
  private val view = Var(EditorView.Edit)
  /** The live mode's session, which ends when this editor closes. */
  private val live = environment.runProgram.map(LiveSession(_))
  private val context = EvaEditorContext(environment, appearance, conversion.marker, conversion.analysed,
    conversion.commitRequests.mergeWith(environment.commitRequests),
    runMain = environment.trace.map(_ => mainRequests.writer.onNext),
    run = run, normalized = conversion.normalized, forms = forms,
    languageSwitches = () => tabs.map(tab => tab.language -> ((target: StructurePath) => showLanguage(tab.language, target))).toMap,
    target = shown.signal,
    views = EvaEditorContext.Views(view.signal, view.set, environment.steps, live))
  private val selected = answer.signal.combineWith(tabsSignal, shown.signal).map((source, current, view) =>
    view.map(_.language).filter(source.associatedLanguages).flatMap(chosen => current.find(_.language == chosen))
      .orElse(current.find(_.language == source.associatedLanguage))).distinct

  /** Asks before a pseudo answer is converted. */
  private val pseudoDialog = EvaPseudoDialog(answer, environment.labels.stateDialogs, environment.humanLanguage)

  private val languageTabs = HtmlTabbedElement[EvaEditorTab.Binding, EvaEditorTab](
    tabsSignal, EvaEditorTab.Binding(answer, fractionalConfig, context), selected, choose, environment.labels.languages,
    availability = tab => conversion.target(tab.language).combineWith(conversion.analysed, environment.labels.conversion)
      .map((target, analysed, texts) => texts.availability(target, change => analysed.flatMap(_.code(change)))).distinct,
    placeholder = () => div(child.text <-- environment.labels.unavailable))

  /** The selected tab's editor, created once per selection and shared by the toolbar, the workspace and the
    * configuration tab; of a tab with several views, the one it shows.
    */
  private val editor: Signal[Option[HtmlAppElement]] = languageTabs.selectedContent.flatMapSwitch {
    case Some(views: EditorViews) => views.shown.map(Some(_))
    case other => Val(other)
  }

  /** The console's Debug: available while the selected tab has a debugger and what running executes can run. */
  private val debug = ProgrammingExecutionPanel.Debug(
    languageTabs.selectedContent.map(_.exists(_.isInstanceOf[EditorViews])).combineWith(run).map(_ && _.runnable).distinct,
    () => view.set(EditorView.Debug))

  def selectedLanguage: Option[ProgrammingLanguage] = {
    val current = answer.now()
    val language = shown.now().map(_.language).filter(current.associatedLanguages).getOrElse(current.associatedLanguage)
    tabs.find(_.language == language).map(_.language)
  }

  /** Shows the answer in `language` with `target` selected (an editor's «Show in original language»): an answer with
    * modules of that language is shown as it is, any other converted as a tab click converts it.
    */
  def showLanguage(language: ProgrammingLanguage, target: StructurePath): Unit =
    tabs.find(_.language == language).foreach { tab =>
      shown.set(Some(ShownIn(language, target)))
      if !answer.now().associatedLanguages(language) then conversion.switchTo(tab)
    }

  def error: Option[Diagnostic] = conversion.error

  /** Convert the bound answer; its resulting representation determines the active editor. */
  def setActiveTab(language: ProgrammingLanguage): Future[Unit] =
    tabs.find(_.language == language).fold(Future.unit)(conversion.switchTo(_))

  /** A tab click shows an answer with modules of the tab's language in it ([[showLanguage]]); otherwise it converts
    * the answer and makes the tab's language the workbook's.
    */
  private def choose(tab: EvaEditorTab): Unit =
    if answer.now().associatedLanguages.size > 1 && answer.now().associatedLanguages(tab.language) then
      showLanguage(tab.language, StructurePath.program)
    else {
      // The click asks for the conversion, whose changes the tab lists: no question follows.
      conversion.switchTo(tab)
      language.foreach(_.choose(tab.language))
    }

  /** The workbook's language `chosen`, shown where the answer has modules of it besides others. */
  private def follow(chosen: ProgrammingLanguage): Unit = answer.now() match {
    case _: PseudoProgrammingState => ()
    case answer if answer.associatedLanguages.size > 1 && answer.associatedLanguages(chosen) => showLanguage(chosen, StructurePath.program)
    case _ => ()
  }

  /** The tab of the workbook's language while the answer has no modules of it (a pseudo answer has its own dialog) and
    * no switch is converting it, with what converting it there does.
    */
  private val differing: Signal[Option[(EvaEditorTab, Loadable[Consequence])]] = language.fold(Val(None))(workbook =>
    // One combination, so the workbook's language and the answer are always seen together.
    workbook.chosen.signal.combineWith(workbook.offered, answer.signal, tabsSignal, conversion.switching, conversion.analysis).map {
      case (_, _, _: PseudoProgrammingState, _, _, _) | (_, _, _, _, true, _) => None
      // An answer in a language the workbook does not offer (Eva's blocks) is a view the workbook does not choose.
      case (_, offered, answer, _, _, _) if !answer.associatedLanguages.forall(offered.contains) => None
      case (chosen, _, answer, current, _, analysis) => current.find(_.language == chosen).filterNot(tab => answer.associatedLanguages(tab.language))
        .map(tab => tab -> EvaConversionController.targetOf(tab.language, analysis, answer.associatedLanguages))
    }).distinct

  /** Eva's question while the answer is in another language than the workbook's and converting it changes something:
    * convert it, or choose its language for the workbook.
    */
  private val languageDialog: Signal[Option[Element]] = differing.combineWith(answer.signal.map(_.associatedLanguage).distinct,
    environment.labels.stateDialogs, environment.labels.conversion, conversion.analysed).map {
    case (Some((tab, target)), answerLanguage, texts, conversionTexts, analysed) if target != Loadable.Ready(Consequence.Unchanged) =>
      Some(EvaStateDialogs.languageDialog(answerLanguage, tab.language, target, texts, conversionTexts,
        change => analysed.flatMap(_.code(change)), () => conversion.switchTo(tab), () => language.foreach(_.choose(answerLanguage))))
    case _ => None
  }

  /** The language of each deployed GdP answer converted («Convert» or a save) that Eva offers: the language the student
    * wrote it in, which becomes the workbook's, so opening the editor again does not convert it to another one.
    */
  private def deployedConversions: EventStream[ProgrammingLanguage] =
    answer.signal.distinct.scanLeft(state => (state, state))((pair, next) => (pair._2, next)).changes.collect {
      case (previous, next) if GdpDeployedProgram.isDeployed(previous) && !next.isInstanceOf[PseudoProgrammingState] &&
        tabs.exists(_.language == next.associatedLanguage) => next.associatedLanguage
    }

  /** The language Eva shows, which follows the workbook's language: downloads are in it. */
  private def downloadLanguage: Signal[ProgrammingLanguage] =
    selected.combineWith(answer.signal).map((tab, answer) => tab.fold(answer.associatedLanguage)(_.language)).distinct

  /** Saves the answer in each requested language once the editor's drafts are committed, as running and switching commit
    * them; while drafts stay behind nothing is saved, as the file would not hold what the editor shows.
    */
  private def downloads: Modifier[HtmlElement] = downloadRequests.events
    .flatMapSwitch(language => EventStream.fromFuture(conversion.committed()).map(_ -> language))
    .withCurrentValueOf(preview.map(_.exists(_.pending)).distinct) --> { (source, language, left) =>
    conversion.downloaded(source, if left then Some(Messages("DraftsLeft"))
    else ProjectDownloadButton.save(source, language, environment.mode.projectName, inputs = environment.mode.inputs))
  }

  /** Running a main method shows the program output. */
  override def sideTabRequests: EventStream[String] = mainRuns.events.mapTo(EditorProgramOutputSideTab.key)

  override def settings: Option[EditorSettings] = Some(EditorSettings.Programming(environment.structureEditorConfig))

  override def sideTabs: Signal[Seq[HtmlTabElement[Any]]] = Val(
    environment.trace.toSeq.map(EditorProgramOutputSideTab(environment, _, run,
      Observer(path => selectedLanguage.foreach(showLanguage(_, path))),
      Option.when(environment.steps.isDefined)(debug),
      Some(ProgrammingExecutionPanel.Mains(answer.signal.distinct.map(state => RunnableProgram.mainsOf(state).map(_.path)).distinct,
        mainRequests.writer.onNext)))))

  /** The last language switch's, normalization's or failed download's outcome as one line, until the answer changes or the student closes
    * it ([messages](../../../../../../../../../../docs/lookandfeel/messages.md#notices-row-after-an-action)): a failure says why
    * and where; a switch or normalization that changed code names the changes, which the line expands to, each as the
    * action listed it before.
    */
  private def conversionNotice: Signal[Option[Element]] =
    conversion.lastOutcome.combineWith(environment.labels.switchFailed, environment.labels.downloadFailed, environment.labels.conversion).map {
      case (Some(switched: EvaConversionController.Switched), prefix, _, texts) => switched.result.failure match {
        case Some(failure) => Some(failed(prefix, texts.describe(failure)))
        case None => switched.consequence match {
          case Consequence.Changes(found) =>
            changed(texts.lines(found, switched.code), texts.switchedTo(LanguageProfile.displayName(switched.language), _))
          case _ => None
        }
      }
      case (Some(download: EvaConversionController.NotDownloaded), _, prefix, texts) => Some(failed(prefix, texts.message(download.reason)))
      case (Some(normalized: EvaConversionController.Normalized), _, _, texts) =>
        Option.when(normalized.done.changes.nonEmpty)(normalized.done.changes)
          .flatMap(found => changed(texts.lines(found, normalized.code), texts.normalizedWith))
      case _ => None
    }

  /** A notice of an action that failed: what failed (`prefix`) and why. */
  private def failed(prefix: String, reason: String): Element =
    div(cls := "eva-editor__error", role := "alert", dismissButton, span(s"$prefix: $reason"))

  /** A notice of an action that changed code: one closed line, `summary` of the number of `listed` changes, expanding
    * to them.
    */
  private def changed(listed: Seq[String], summary: Int => String): Option[Element] =
    Some(div(cls := "eva-editor__error eva-editor__error--warning eva-editor__error--changes", role := "status", dismissButton,
      detailsTag(cls := "eva-editor__notice", summaryTag(UiIcon.Warning.element, summary(listed.size)), ul(listed.map(li(_))))))

  private def dismissButton: Element = button(typ := "button", cls := "eva-editor__dismiss", title <-- environment.labels.dismissNotice,
    aria.label <-- environment.labels.dismissNotice, "×", onClick --> (_ => conversion.dismiss()))

  override def getDomElement(): Element = languageTabs.element(
    root = Seq(
      cls <-- selected.map(tab => "eva-editor" + tab.fold("")(_.css)),
      appearance.shell,
      conversion.binders,
      downloads,
      environment.trace.fold(emptyMod)(trace => mainRequests.events.withCurrentValueOf(run).collect { case (main, state) if state.runnable => main } --> {
        main =>
          trace.run(AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main)), recordCalls = true)))
          mainRuns.emit(main)
      }),
      language.map(_.chosen.signal.distinct --> (follow(_))),
      // Converting changes nothing: no question, and a starting program stays no answer of the student's.
      differing --> {
        case Some((tab, Loadable.Ready(Consequence.Unchanged))) =>
          conversion.switchTo(tab, environment.convertedAnswer.getOrElse(answer))
        case _ => ()
      },
      selected.changes --> (_ => view.set(EditorView.Edit)),
      onUnmountCallback(_ => live.foreach(_.reset())),
      language.map(workbook => deployedConversions --> (converted => workbook.choose(converted)))),
    // Above the editor the language tabs and the shown editor's view tabs; below it the answer's history and
    // transfers, the notices between them and the editor's commit button.
    header = Seq(cls := "eva-editor__toolbar",
      div(cls := "eva-editor__view-controls",
        child.maybe <-- editor.map(_.collect { case controls: EvaToolbarControls => controls.toolbarControls }))),
    footer = Seq(cls := "eva-editor__footer",
      EvaProjectControls(answer, downloadLanguage, environment, config.signal,
        downloadLanguage.flatMapSwitch(conversion.download).combineWith(environment.labels.conversion).map((found, texts) => texts.download(found)),
        downloadRequests.writer),
      div(cls := "eva-editor__notices", child.maybe <-- conversionNotice, child.maybe <-- pseudoDialog.element,
        child.maybe <-- languageDialog),
      child.maybe <-- editor.map(_.collect { case controls: EvaToolbarControls => controls.footerControls }.flatten)),
    panelModifiers = Seq(cls := "eva-editor__content"),
    // An editor for a single language offers no language choice.
    onlyWithChoice = true)

  override def dismissOnOutsideClick: Boolean = false
}
