package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.session.user.FractionalEditorMode
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.{EditorView, EditorViews, EvaEditorContext, EvaEditorTab, EvaToolbarControls, ProgrammingStateView}
import it.evadid.homepage.webElements.editor.code.eva.debug.ProgramDebugger
import it.evadid.homepage.webElements.editor.code.eva.live.LiveBench
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.modeVar
import it.evadid.vm.editing.commits.{CodeComponentEditorState, TemplateFunctions}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The Eva tab of a [[CodeComponentEditor]]'s language (Java or Python): it edits Eva's answer's modules of that
  * language ([[shownModules]]) with the language's [[CodeComponentLanguage]], and writes commits that leave drafts to
  * the same view of Eva's partial answer. The exercise's starting answer in that language, computed in a Future, is the
  * template the diagram resets functions to ([[TemplateFunctions.of]]).
  *
  * A `runnable` tab (Python's, whose programs run as written) shows after the mode tabs those of the other views Eva
  * offers ([[EvaEditorContext.Views]]), each instead of the editor ([[EditorViews]]): Debug, the [[ProgramDebugger]],
  * and Live, the [[LiveBench]]. The mode tabs show the editor again in their mode.
  */
object CodeComponentEvaTab {
  /** The modules of `language` in `state`: a text-based answer's, or those of the committed program of an editor's
    * state held as a pseudo answer. A deployed answer is shown once converted ([[EvaEditor.EvaPseudoDialog]]).
    */
  private[code] def shownModules(language: ProgrammingLanguage): PartialFunction[ProgrammingState, ProgrammingStateTextBased] =
    Function.unlift {
      case value: ProgrammingStateTextBased => value.modulesIn(language)
      case PseudoProgrammingState(editor: CodeComponentEditorState, _) => editor.fullProgram.modulesIn(language)
      case _ => None
    }

  /** `current` with its modules of `language` replaced by `edited`. */
  private[code] def withShownModules(language: ProgrammingLanguage)(current: ProgrammingState, edited: ProgrammingStateTextBased): ProgrammingState =
    current match {
      case value: ProgrammingStateTextBased => value.withModulesIn(language, edited)
      case PseudoProgrammingState(editor: CodeComponentEditorState, _) => editor.fullProgram.withModulesIn(language, edited)
      case _ => edited
    }

  /** The tab of `tabLanguage`, styled `tabCss`, editing with the language `componentLanguage` gives in Eva's context. */
  def apply(tabLanguage: ProgrammingLanguage, tabCss: String,
      componentLanguage: EvaEditorContext => CodeComponentLanguage, runnable: Boolean = false): EvaEditorTab = new EvaEditorTab {
    private def view(answer: Var[ProgrammingState]): Var[ProgrammingStateTextBased] =
      ProgrammingStateView(answer, inactive = ProgrammingStateTextBased.empty(tabLanguage))(shownModules(tabLanguage))(withShownModules(tabLanguage))

    override val language: ProgrammingLanguage = tabLanguage
    override val css: String = tabCss

    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      val context = binding.context
      val views = context.views
      val offered = Option.when(runnable)(views.steps.map(_ => EditorView.Debug) ++ views.live.map(_ => EditorView.Live)).toSeq.flatten

      /** The tabs of the views besides the editor, of which `shown` is selected; from the editor they wait until the answer can run. */
      def viewTabs(shown: EditorView): Seq[Element] = offered.map { view =>
        val (icon, caption) = if view == EditorView.Live then (UiIcon.Live, context.labels.live.tab) else (UiIcon.Debug, context.labels.debugger.tab)
        EvaToolbarControls.tab(icon, caption, Val(view == shown), if shown == EditorView.Edit then context.run.map(_.runnable) else Val(true),
          () => views.show(view))
      }

      /** A view's toolbar: the mode tabs, which show the editor again in their mode, and the views' tabs. */
      def toolbar(shown: EditorView): Element = {
        val modes = componentLanguage(context).labels
        EvaToolbarControls.tabs(modes.modes, FractionalEditorMode.values.toSeq.map(choice =>
          CodeComponentControls.modeTab(modes, choice, Val(false), Val(true), () => {
            binding.fractionalConfig.modeVar.set(choice)
            views.show(EditorView.Edit)
          })) ++ viewTabs(shown))
      }

      def edit: HtmlAppElement = editor(binding, viewTabs(EditorView.Edit))

      if offered.isEmpty then edit
      else EditorViews(views.shown, {
        case EditorView.Edit => edit
        case EditorView.Debug => views.steps.fold(edit)(ProgramDebugger(_, context.analyzer, context.labels.debugger, context.labels.execution,
          binding.fractionalConfig.signal.map(_.showFlowchartGutter).distinct, toolbar(EditorView.Debug)))
        case EditorView.Live => views.live.fold(edit)(LiveBench(view(binding.answer).signal, _, context.labels.live,
          componentLanguage(context).labels.uml, context.labels.messages, context.appearance, toolbar(EditorView.Live)))
      })
    }

    private def editor(binding: EvaEditorTab.Binding, viewTabs: Seq[Element]): HtmlAppElement = {
      val context = binding.context
      val environment = context.environment
      CodeComponentEditor(componentLanguage(context), context.logger, view(binding.answer), context.loading,
        appearance = Some(context.appearance), config = binding.fractionalConfig, conversionFailure = context.conversionFailure,
        analyzer = context.analyzer, conversion = context.conversion,
        humanLanguage = environment.humanLanguage,
        partialAnswer = environment.partialAnswer.map(view), temporaryAnswer = environment.temporaryAnswer.map(view),
        commitRequests = context.commitRequests,
        runMain = context.runMain, runState = context.run, normalized = context.normalized,
        mode = context.mode,
        central = Some(CodeComponentEditor.Central(binding.answer, environment.partialAnswer, environment.temporaryAnswer,
          context.labels.stateDialogs)),
        target = context.target.map(_.collect { case EvaEditorContext.ShownIn(language, path) if language == tabLanguage => path }),
        template = environment.startingAnswer.fold(Val(Option.empty[ProgrammingStateTextBased]))(start =>
          EventStream.fromFuture(Future(TemplateFunctions.of(start, tabLanguage))).toSignal(None)),
        viewTabs = viewTabs)
    }
  }
}
