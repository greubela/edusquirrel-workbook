package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConfigControls, EvaToolbarControls}
import it.evadid.core.datastructures.user.{FractionalCodeEditorConfig, FractionalEditorMode as Mode}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.{flowchartShownVar, privateMembersShownVar, silentWarningsShownVar, structureButtonsShownVar}

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}

import java.util.UUID

/** A [[CodeComponentEditor]]'s controls in Eva: the mode tabs, followed by its owner's `viewTabs` (such as Debug), and
  * the commit button on Eva's toolbar ([[EvaToolbarControls]]), and its settings ([[EvaConfigControls]]) over `config`. Modes are switched through the
  * `selection` (drafts committed first) while `reachable`; the commit button follows the `commits`' status.
  */
final class CodeComponentControls(labels: CodeComponentLabels, mode: Signal[Mode],
    selection: CodeComponentSelection, reachable: Mode => Signal[Boolean], commits: CodeComponentCommits,
    config: Var[FractionalCodeEditorConfig], humanLanguage: Signal[HumanLanguage] = Val(English), viewTabs: Seq[Element] = Nil) {

  import CodeComponentControls.*

  /** What committing changes, which the commit button's tooltip and description say: switching what the editor shows,
    * or, when it normalizes, each change normalizing makes, one per line; committing stores the text as typed.
    */
  private val commitWarning: Signal[Option[String]] = commits.status
    .combineWith(labels(Key.CommitSwitchesViewHint), labels(Key.NormalizeHint), commits.normalizable, humanLanguage).map {
      case (CodeComponentCommits.Status.SwitchesView, switching, _, _, _) => Some(switching)
      case (CodeComponentCommits.Status.Normalize, _, hint, found, human) =>
        Some((hint +: found.toSeq.flatMap(_.changes).map(change => "• " + change.message.getInLanguage(human)).distinct).mkString("\n"))
      case _ => None
    }.distinct
  /** The commit button's caption, also leading its tooltip, as the toolbar may show only its icon. */
  private val commitLabel: Signal[String] = labels.select(commits.status)(_.label)
  private val commitWarningId = s"commit-warning-${UUID.randomUUID()}"

  /** The mode tabs (folder tabs like the language tabs, beside them) and the commit button, which says what committing does and is enabled while drafts change the
    * program; a click while the drafts are analysed commits them as Ctrl+S does.
    */
  def toolbar: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.tabs(labels.modes, Mode.values.toSeq.map(choice =>
      modeTab(labels, choice, mode.map(_ == choice), reachable(choice), () => selection.switchTo(choice))) ++ viewTabs),
    EvaToolbarControls.segments(labels(Key.Commit), "toolbar", Seq(
      button(typ := "button", cls := "eva-editor__commit", cls("eva-editor__commit--pending") <-- commits.pending,
        child <-- commits.status.map(_.icon).distinct.map(_.element),
        span(child.text <-- commitLabel),
        title <-- commitLabel.combineWith(commitWarning, labels(Key.CommitHint))
          .map((label, warning, hint) => s"$label – ${warning.getOrElse(hint)}"),
        aria.describedBy := commitWarningId,
        disabled <-- commits.status.map(_ == CodeComponentCommits.Status.Committed),
        onClick.compose(_.sample(commits.status, commits.normalizable)) --> {
          case (CodeComponentCommits.Status.Normalize, Some(normalized)) => commits.normalize(normalized)
          case _ => commits.save()
        }),
      span(idAttr := commitWarningId, cls := "sr-only", child.text <-- commitWarning.map(_.getOrElse(""))))))

  /** Every option of `config`: the mode (as the toolbar sets it, but without leaving the settings), the class
    * diagram's private members and adding buttons, the fragment editors' flowchart and whether their gutter warns of
    * silent behavior differences too.
    */
  def settings: Element = {
    def shownOrHidden(name: String, key: Key, value: Var[Boolean]) =
      EvaConfigControls.switch(name, labels(key), value, labels(Key.Shown), labels(Key.Hidden))

    div(
      EvaConfigControls.choice("mode", labels.modes, mode, Mode.values.toSeq.map(choice => choice -> labels(modeLabel(choice))),
        selection.switchTo, reachable),
      shownOrHidden("private-members", Key.PrivateMembers, config.privateMembersShownVar),
      shownOrHidden("structure-buttons", Key.StructureButtons, config.structureButtonsShownVar),
      shownOrHidden("flowchart", Key.FlowchartGutter, config.flowchartShownVar),
      shownOrHidden("silent-warnings", Key.SilentWarnings, config.silentWarningsShownVar))
  }
}

object CodeComponentControls {
  /** The tab of the mode `choice` ([[EvaToolbarControls.tab]]). */
  def modeTab(labels: CodeComponentLabels, choice: Mode, selected: Signal[Boolean], enabled: Signal[Boolean], choose: () => Unit): Element =
    EvaToolbarControls.tab(modeIcon(choice), labels(modeLabel(choice)), selected, enabled, choose)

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
