package it.evadid.homepage.webElements.editor.code

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.webElements.editor.code.SnapEditor.{SnapCodeEditorConfig, SnapMorphicSession, SnapPreviewEditor}
import it.evadid.homepage.webElements.editor.code.codemirror.CodeMirrorDisplay
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateRaw}

import scala.util.Try

/** Code in one programming language: Snap! as a block preview, any other language highlighted read-only. */
object CodeView {

  /** What a code view shows. */
  enum Shown {
    /** A program as Snap! blocks. */
    case Blocks(state: ProgrammingState)

    /** Source text of one language. */
    case Source(sourceLanguage: ProgrammingLanguage, code: String)

    def language: ProgrammingLanguage = this match {
      case Blocks(_) => SnapLanguage
      case Source(language, _) => language
    }
  }

  /** `state` in `language`; a draft without that form is shown in its own language. */
  def program(state: ProgrammingState, language: ProgrammingLanguage, environment: ProgrammingEnvironment): Shown =
    if language == SnapLanguage then Shown.Blocks(state)
    else sourceIn(state, language, environment).getOrElse(own(state, environment))

  /** Code written for one language; Snap! code is a project shown as blocks. */
  def authored(code: LanguageMapContent.Code): Shown =
    if code.programmingLanguage == SnapLanguage then Shown.Blocks(ProgrammingStateRaw(SnapLanguage, code.code))
    else Shown.Source(code.programmingLanguage, code.code)

  private def sourceIn(state: ProgrammingState, language: ProgrammingLanguage, environment: ProgrammingEnvironment): Option[Shown] =
    Try(language match {
      case Python => state.inEnvironment(environment).python.code
      case Java => state.inEnvironment(environment).java.code
      case other => throw UnsupportedOperationException(s"Programs are not converted to $other")
    }).toOption.map(Shown.Source(language, _))

  private def own(state: ProgrammingState, environment: ProgrammingEnvironment): Shown = state match {
    case ProgrammingStateRaw(language, code) if language != SnapLanguage => Shown.Source(language, code)
    case other => sourceIn(other, other.associatedLanguage, environment).getOrElse(Shown.Blocks(other))
  }

  /** `state` in the `selected` language when `allowed` offers it, otherwise in the first allowed language. */
  def selectedProgram(state: Signal[ProgrammingState], selected: Signal[ProgrammingLanguage], allowed: Signal[Seq[ProgrammingLanguage]],
                      environment: ProgrammingEnvironment, humanLanguage: Signal[HumanLanguage],
                      snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig()): Element =
    apply(state.combineWith(selected, allowed).map { (current, language, offered) =>
      program(current, if offered.contains(language) then language else offered.headOption.getOrElse(SnapLanguage), environment)
    }, humanLanguage, snapConfig)

  /** The view of `shown`; it is rebuilt only when the kind or language changes, so edits update it in place. */
  def apply(shown: Signal[Shown], humanLanguage: Signal[HumanLanguage], snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig()): Element =
    div(
      cls := "code-view",
      div(cls := "code-view__language", child.text <-- shown.map(_.language.name)),
      child <-- shown.map {
        case Shown.Blocks(_) => None
        case Shown.Source(language, _) => Some(language)
      }.distinct.map {
        case None => SnapPreviewEditor(shown.map {
          case Shown.Blocks(state) => state
          case Shown.Source(language, code) => ProgrammingStateRaw(language, code)
        }, snapConfig, SnapMorphicSession(), humanLanguage).getDomElement()
        case Some(language) => CodeMirrorDisplay(shown.map {
          case Shown.Source(_, code) => code
          case Shown.Blocks(_) => ""
        }, language).getDomElement()
      }
    )
}
