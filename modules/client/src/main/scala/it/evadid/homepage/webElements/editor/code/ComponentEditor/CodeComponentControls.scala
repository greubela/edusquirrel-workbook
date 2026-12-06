package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConfigControls, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.{codeMirrorConfigVar, privateMembersShownVar, structureButtonsShownVar}

import java.util.UUID

/** A [[CodeComponentEditor]]'s controls in Eva: the mode tabs and the commit button on Eva's toolbar
  * ([[EvaToolbarControls]]), and its settings ([[EvaConfigControls]]) over `config`. Modes are switched through the
  * `selection` (drafts committed first) while `reachable`; the commit button follows the `commits`' status.
  */
final class CodeComponentControls(labels: CodeComponentLabels, humanLanguage: Signal[HumanLanguage], mode: Signal[Mode],
    selection: CodeComponentSelection, reachable: Mode => Signal[Boolean], commits: CodeComponentCommits,
    config: Var[FractionalCodeEditorConfig]) {
  import CodeComponentControls.*

  /** What committing does beyond writing the drafts, which the commit button's tooltip and description say: switching
    * what the editor shows, and what it rewrites, listed as Run and the tabs do.
    */
  private val commitWarning: Signal[Option[String]] =
    commits.status.combineWith(labels.conversion, humanLanguage, labels(Key.CommitSwitchesViewHint)).map {
      case (CodeComponentCommits.Status.Rewriting(found), texts, human, _) => texts.committing(found, human)
      case (CodeComponentCommits.Status.SwitchesView(found), texts, human, switching) =>
        Some((switching +: texts.committing(found, human).toSeq).mkString("\n\n"))
      case _ => None
    }.distinct
  private val commitWarningId = s"commit-warning-${UUID.randomUUID()}"

  /** The mode tabs and the commit button, which says what committing does and is enabled while drafts change the
    * program; a click while the drafts are analysed commits them as Ctrl+S does.
    */
  def toolbar: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.segments(labels.modes, "tablist", Mode.values.toSeq.map { choice =>
      button(typ := "button", role := "tab", modeIcon(choice).element, span(child.text <-- labels(modeLabel(choice))),
        aria.selected <-- mode.map(_ == choice),
        disabled <-- reachable(choice).map(!_),
        onClick --> (_ => selection.switchTo(choice))) }),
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
  def settings: Element = {
    def shownOrHidden(name: String, key: Key, value: Var[Boolean]) =
      EvaConfigControls.switch(name, labels(key), value, labels(Key.Shown), labels(Key.Hidden))
    div(
      EvaConfigControls.choice("mode", labels.modes, mode, Mode.values.toSeq.map(choice => choice -> labels(modeLabel(choice))),
        selection.switchTo, reachable),
      shownOrHidden("private-members", Key.PrivateMembers, config.privateMembersShownVar),
      shownOrHidden("structure-buttons", Key.StructureButtons, config.structureButtonsShownVar),
      shownOrHidden("flowchart", Key.FlowchartGutter,
        config.codeMirrorConfigVar.zoomLazy(_.showFlowchartGutter)((current, shown) => current.copy(showFlowchartGutter = shown))))
  }
}

object CodeComponentControls {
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
}
