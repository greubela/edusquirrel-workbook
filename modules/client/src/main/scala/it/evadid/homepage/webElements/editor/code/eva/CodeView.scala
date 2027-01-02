package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.facades.CodeMirror
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.snap.{BlockPicking, SnapBlockPicker, SnapCodeEditorConfig, SnapMorphicSession, SnapPreviewEditor}
import it.evadid.homepage.webElements.editor.codemirror.{CodeMirrorEditor, StatementPicking}
import it.evadid.vm.state.ProgrammingState
import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.workbook.interactions.programming.forms.{ProgramForms, ShownCode}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Code in one programming language: Snap! as a block preview, any other language highlighted read-only. */
object CodeView {

  /** `state` in the chosen language when `offered` includes it, otherwise in the first offered language. The
    * language is chosen elsewhere, such as in the workbook's navigation; the view offers no choice itself. The
    * previous view stays until the next one is ready ([[ProgramForms.code]]); one that cannot be made says why.
    */
  def selectedProgram(state: Signal[ProgrammingState], choice: Signal[ProgrammingLanguage], offered: Signal[Seq[ProgrammingLanguage]],
      humanLanguage: Signal[HumanLanguage], flowchart: Signal[Boolean], snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig(),
      fullProject: Boolean = false, forms: ProgramForms = PageWorkers.programForms): Element = {
    val latest = state.combineWith(shownLanguage(choice, offered)).distinct.flatMapSwitch((current, target) =>
      LoadableSignals.fromFuture(forms.code(current, target, whole = fullProject)))
      .scanLeft(identity)((previous, next) => if next == Loadable.Pending then previous else next)
    apply(latest.map { case Loadable.Ready(code) => Some(code); case _ => None }, humanLanguage, flowchart, snapConfig)
      .amend(child.maybe <-- latest.map { case failed: Loadable.Failed => Some(p(role := "status", failed.message)); case _ => None })
  }

  /** The language [[selectedProgram]] shows for `choice` among `offered`: the chosen one when it is offered and
    * previewable, otherwise the first offered one that is.
    */
  def shownLanguage(choice: Signal[ProgrammingLanguage], offered: Signal[Seq[ProgrammingLanguage]]): Signal[ProgrammingLanguage] =
    choice.combineWith(previewed(offered)).map { (language, available) =>
      if available.contains(language) then language else available.headOption.getOrElse(SnapLanguage)
    }.distinct

  private def previewed(offered: Signal[Seq[ProgrammingLanguage]]): Signal[Seq[ProgrammingLanguage]] =
    offered.map(_.filter(ShownCode.languages.contains)).distinct

  /** The view of `shown` (nothing until it is known), without a choice of language.
    * Its view is created once per language, so edits update it in place.
    * Code follows the workbook's light style, with the flowchart gutter while `flowchart` holds (the reader's setting
    * for the editors, [[it.evadid.homepage.control.info.HomepageSignalInfo.flowchartShown]]). Where `picking` gives a
    * [[StatementPicking]] for a language, the reader chooses statements of its source by clicking them; with `blockPicking`, Snap's blocks and the custom blocks'
    * definitions are shown and chosen by clicking them ([[SnapBlockPicker]]).
    */
  def apply(shown: Signal[Option[ShownCode]], humanLanguage: Signal[HumanLanguage], flowchart: Signal[Boolean], snapConfig: SnapCodeEditorConfig,
      picking: ProgrammingLanguage => Option[StatementPicking] = _ => None, blockPicking: Option[BlockPicking] = None): Element = {
    // The mounted view, whose height a Snap view keeps while it draws (`Panel.height`).
    val mounted = Var(Option.empty[org.scalajs.dom.Element])
    val panel = Panel(shown.map(_.getOrElse(ShownCode.Source(Python, ""))), humanLanguage, flowchart, snapConfig, picking, blockPicking,
      () => mounted.now().map(_.getBoundingClientRect().height).filter(_ > 0))
    div(cls := "code-view editor-appearance", dataAttr("editor-theme") := "light",
      div(onMountUnmountCallback(ctx => mounted.set(Some(ctx.thisNode.ref)), _ => mounted.set(None)),
        child <-- shown.map(_.map(_.language)).distinct.map(_.fold(div())(view(_, panel).getDomElement()))))
  }

  /** What a code view shows in every language: the current program, in that language once it is converted. `height`
    * is the view's height as the previous language left it: a Snap view keeps it until its image is drawn, so switching
    * a view to blocks does not shrink the page for a moment and scroll it.
    */
  private final case class Panel(shown: Signal[ShownCode], humanLanguage: Signal[HumanLanguage], flowchart: Signal[Boolean], snapConfig: SnapCodeEditorConfig,
      picking: ProgrammingLanguage => Option[StatementPicking], blockPicking: Option[BlockPicking], height: () => Option[Double])

  /** The mark of the chosen statement or block in a rendered code view (`view` or an element around it), if one shows. */
  def chosenMark(view: org.scalajs.dom.Element): Option[org.scalajs.dom.Element] =
    Option(view.querySelector(s".${CodeMirror.statementMarkClass("chosen")}, .${SnapBlockPicker.markClass("chosen")}"))

  private def view(language: ProgrammingLanguage, panel: Panel): HtmlAppElement =
    if ShownCode.blocks(language) then {
      val project = panel.shown.map {
        case ShownCode.Blocks(projectXml) => projectXml
        case _: ShownCode.Source => None
      }
      val reserved = panel.height()
      panel.blockPicking.fold[HtmlAppElement](SnapPreviewEditor(project, panel.snapConfig, SnapMorphicSession(), panel.humanLanguage, reserved))(
        picking => SnapBlockPicker(project.map(_.getOrElse("")), picking, panel.snapConfig, panel.humanLanguage, reserved))
    }
    else CodeMirrorEditor(CodeMirrorEditor.Content.Shown(panel.shown.map {
      case ShownCode.Source(_, code, _) => code
      case ShownCode.Blocks(_) => ""
    }, panel.flowchart), language, picking = panel.picking(language), dependencies = panel.shown.map {
      case ShownCode.Source(_, _, dependencies) => dependencies
      case ShownCode.Blocks(_) => Set.empty
    }.distinct)
}
