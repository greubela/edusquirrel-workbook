package it.evadid.homepage.webElements.editor.code

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.webElements.editor.code.SnapEditor.{SnapCodeEditorConfig, SnapMorphicSession, SnapPreviewEditor}
import it.evadid.homepage.webElements.editor.code.codemirror.CodeMirrorDisplay
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.editing.ProgramEntryPoint
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateRaw}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** Code in one programming language: Snap! as a block preview, any other language highlighted read-only. */
object CodeView {

  /** What a code view shows. */
  enum Shown {
    /** A program as Snap! blocks. */
    case Blocks(state: ProgrammingState)

    /** Source text of one language other than Snap!, whose programs are always [[Blocks]]. */
    case Source(sourceLanguage: ProgrammingLanguage, code: String)

    def language: ProgrammingLanguage = this match {
      case Blocks(_) => SnapLanguage
      case Source(language, _) => language
    }
  }

  /** The languages a program preview shows: blocks or converted source. */
  val previewLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java)

  /** Where `state` starts ([[ProgramEntryPoint]]) in `language`: its `main` method or class, or its green-flag
    * scripts, never a whole larger program. A draft without that form is shown in its own language.
    */
  def program(state: ProgrammingState, language: ProgrammingLanguage, environment: ProgrammingEnvironment): Shown =
    if language == SnapLanguage then Shown.Blocks(greenFlag(state, environment))
    else sourceIn(state, language, environment).getOrElse(own(state, environment))

  private def greenFlag(state: ProgrammingState, environment: ProgrammingEnvironment): ProgrammingState =
    Try(state.inEnvironment(environment).snapModel).toOption.flatMap(_.toOption)
      .fold(state)(snap => snap.copy(model = ProgramEntryPoint.snap(snap.model)))

  /** Code written for one language; Snap! code is a project shown as blocks. */
  def authored(code: LanguageMapContent.Code): Shown =
    if code.programmingLanguage == SnapLanguage then Shown.Blocks(ProgrammingStateRaw(SnapLanguage, code.code))
    else Shown.Source(code.programmingLanguage, code.code)

  /** The entry point's source in `language`, if programs are converted to it and the conversion succeeds. */
  private def sourceIn(state: ProgrammingState, language: ProgrammingLanguage, environment: ProgrammingEnvironment): Option[Shown] = {
    val converted = language match {
      case Python => Some(Try(ProgramEntryPoint.pythonSource(state.inEnvironment(environment).pythonStructured)))
      case Java => Some(Try(ProgramEntryPoint.javaSource(state.inEnvironment(environment).javaStructured)))
      case _ => None
    }
    converted.flatMap(_.toOption).map(Shown.Source(language, _))
  }

  private def own(state: ProgrammingState, environment: ProgrammingEnvironment): Shown = state match {
    case ProgrammingStateRaw(language, code) if language != SnapLanguage => Shown.Source(language, code)
    case other => sourceIn(other, other.associatedLanguage, environment).getOrElse(Shown.Blocks(greenFlag(other, environment)))
  }

  /** `state` in the chosen language when `offered` includes it, otherwise in the first offered language. The
    * conversion runs asynchronously; the previous view stays until the next one is ready.
    */
  def selectedProgram(state: Signal[ProgrammingState], choice: Var[ProgrammingLanguage], offered: Signal[Seq[ProgrammingLanguage]],
                      environment: ProgrammingEnvironment, humanLanguage: Signal[HumanLanguage],
                      snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig()): Element = {
    val languages = offered.map(_.filter(previewLanguages.contains)).distinct
    val shown = state.combineWith(choice.signal, languages).distinct.flatMapSwitch { (current, language, available) =>
      val target = if available.contains(language) then language else available.headOption.getOrElse(SnapLanguage)
      EventStream.fromFuture(Future(program(current, target, environment)))
    }.map(Option(_)).toSignal(None)
    apply(shown, languages, choice, humanLanguage, snapConfig)
  }

  /** The view of `shown` (nothing until it is known) with tabs for `languages` that set `choice`. The view is rebuilt
    * only when the kind or language changes, so edits update it in place. Code follows the workbook's light style.
    */
  def apply(shown: Signal[Option[Shown]], languages: Signal[Seq[ProgrammingLanguage]], choice: Var[ProgrammingLanguage],
            humanLanguage: Signal[HumanLanguage], snapConfig: SnapCodeEditorConfig): Element = {
    val current = shown.map(_.getOrElse(Shown.Source(Python, "")))
    div(
      cls := "code-view", dataAttr("editor-theme") := "light",
      child.maybe <-- languages.map(_.nonEmpty).distinct.map(Option.when(_)(
        ProgrammingLanguageTabs(languages, shown.combineWith(choice.signal).map((value, chosen) => value.fold(chosen)(_.language)).distinct, choice))),
      child <-- shown.map(_.map(_.language)).distinct.map {
        case None => emptyNode
        case Some(SnapLanguage) => SnapPreviewEditor(current.map {
          case Shown.Blocks(state) => state
          case Shown.Source(language, code) => ProgrammingStateRaw(language, code)
        }, snapConfig, SnapMorphicSession(), humanLanguage).getDomElement()
        case Some(language) => CodeMirrorDisplay(current.map {
          case Shown.Source(_, code) => code
          case Shown.Blocks(_) => ""
        }, language).getDomElement()
      }
    )
  }
}
