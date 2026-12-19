package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels.Key
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaToolbarControls
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode


import java.util.UUID

/** A [[CodeComponentEditor]]'s controls in Eva: the mode tabs, followed by its owner's `viewTabs` (such as Debug), and
  * the commit button in Eva's footer ([[EvaToolbarControls]]); its settings are on the user's settings page. Modes are switched through the
  * `selection` (drafts committed first) while `reachable`; the commit button follows the `commits`' status.
  */
final class CodeComponentControls(labels: CodeComponentLabels, mode: Signal[Mode],
    selection: CodeComponentSelection, reachable: Mode => Signal[Boolean], commits: CodeComponentCommits,
    viewTabs: Seq[Element] = Nil) {

  import CodeComponentControls.*

  /** What committing changes, which the commit button's tooltip and description say: when it normalizes, each change
    * normalizing makes, one per line; committing stores the text as typed.
    */
  private val commitWarning: Signal[Option[String]] = commits.status
    .combineWith(labels(Key.NormalizeHint), commits.normalizable, labels.messages).map {
      case (CodeComponentCommits.Status.Normalize, hint, found, message) =>
        Some((hint +: found.toSeq.flatMap(_.changes).map(change => "• " + message(change.message)).distinct).mkString("\n"))
      case _ => None
    }.distinct
  /** The commit button's caption, also leading its tooltip, as the toolbar may show only its icon. */
  private val commitLabel: Signal[String] = labels.select(commits.status)(_.label)
  private val commitWarningId = s"commit-warning-${UUID.randomUUID()}"

  /** The mode tabs: folder tabs like the language tabs, beside them. */
  def toolbar: Element = div(cls := "eva-editor__controls",
    EvaToolbarControls.tabs(labels.modes, Mode.values.toSeq.map(choice =>
      modeTab(labels, choice, mode.map(_ == choice), reachable(choice), () => selection.switchTo(choice))) ++ viewTabs))

  /** The commit button, ending Eva's footer, which says what committing does and is enabled while drafts change the
    * program; a click while the drafts are analysed commits them as Ctrl+S does.
    */
  def commit: Element = div(cls := "eva-editor__controls",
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
}

object CodeComponentControls {
  /** The tab of the mode `choice` ([[EvaToolbarControls.tab]]). */
  def modeTab(labels: CodeComponentLabels, choice: Mode, selected: Signal[Boolean], enabled: Signal[Boolean], choose: () => Unit): Element =
    EvaToolbarControls.tab(modeIcon(choice), labels(modeLabel(choice)), selected, enabled, choose)

  private def modeIcon(mode: Mode): UiIcon = mode match {
    case Mode.Class => UiIcon.Classes
    case Mode.Uml => UiIcon.ClassDiagram
  }

  private def modeLabel(mode: Mode): Key = mode match {
    case Mode.Class => Key.ModeClass
    case Mode.Uml => Key.ModeUml
  }
}
