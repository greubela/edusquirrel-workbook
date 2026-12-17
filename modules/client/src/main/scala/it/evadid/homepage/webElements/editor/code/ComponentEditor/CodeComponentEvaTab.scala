package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditorContext, EvaEditorTab, ProgrammingStateView}
import it.evadid.vm.editing.commits.{CodeComponentEditorState, TemplateFunctions}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The Eva tab of a [[CodeComponentEditor]]'s language (Java or Python): it edits Eva's answer's modules of that
  * language ([[shownModules]]) with the language's [[CodeComponentLanguage]], and writes commits that leave drafts to
  * the same view of Eva's partial answer. The exercise's starting answer in that language, computed in a Future, is the
  * template the diagram resets functions to ([[TemplateFunctions.of]]).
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
      componentLanguage: EvaEditorContext => CodeComponentLanguage): EvaEditorTab = new EvaEditorTab {
    private def view(answer: Var[ProgrammingState]): Var[ProgrammingStateTextBased] =
      ProgrammingStateView(answer, inactive = ProgrammingStateTextBased.empty(tabLanguage))(shownModules(tabLanguage))(withShownModules(tabLanguage))

    override val language: ProgrammingLanguage = tabLanguage
    override val css: String = tabCss

    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      val context = binding.context
      val environment = context.environment
      CodeComponentEditor(componentLanguage(context), context.logger, view(binding.answer), context.loading,
        appearance = Some(context.appearance), config = binding.fractionalConfig, diagnostics = context.conversionDiagnostics,
        analyzer = context.analyzer, conversion = context.conversion,
        humanLanguage = environment.humanLanguage,
        partialAnswer = environment.partialAnswer.map(view), temporaryAnswer = environment.temporaryAnswer.map(view),
        commitRequests = context.commitRequests,
        runMain = context.runMain, runState = context.run,
        mode = context.mode,
        central = Some(CodeComponentEditor.Central(binding.answer, environment.partialAnswer, environment.temporaryAnswer,
          context.labels.stateDialogs)),
        target = context.target.map(_.collect { case EvaEditorContext.ShownIn(language, path) if language == tabLanguage => path }),
        template = environment.startingAnswer.fold(Val(Option.empty[ProgrammingStateTextBased]))(start =>
          EventStream.fromFuture(Future(TemplateFunctions.of(start, tabLanguage))).toSignal(None)))
    }
  }
}
