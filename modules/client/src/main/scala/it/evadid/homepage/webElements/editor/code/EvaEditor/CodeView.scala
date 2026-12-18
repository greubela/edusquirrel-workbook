package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabbedElement
import it.evadid.homepage.webElements.editor.code.SnapEditor.{BlockPicking, SnapBlockPicker, SnapCodeEditorConfig, SnapMorphicSession, SnapPreviewEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.{CodeMirrorEditor, StatementPicking}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.editing.text.ProgramEntryPoint
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased, ProgrammingStateSnapStructured}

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

  /** The accessible name of a code view's language tabs, as in the editor. */
  val tabsLabel: LanguageMapContentId = InteractionEditorLabel.EvaEditor("Languages")

  /** The languages a program preview shows: blocks or converted source. */
  val previewLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java)

  /** Where `state` starts ([[ProgramEntryPoint]]) in `language`: its `main` method or class, or its green-flag
    * scripts, never a whole larger program. A draft without that form is shown in its own language.
    */
  def program(state: ProgrammingState, language: ProgrammingLanguage): Shown =
    if language == SnapLanguage then Shown.Blocks(greenFlag(state))
    else sourceIn(state, language).getOrElse(own(state))

  /** A complete read-only project, including helper definitions and detached scripts rather than just its entry point. */
  def project(state: ProgrammingState, language: ProgrammingLanguage): Shown =
    ProgrammingStateConverter.convertToLanguage(state, language).toOption match {
      case Some(snap: ProgrammingStateSnapStructured) => Shown.Blocks(snap)
      case Some(source: ProgrammingStateTextBased) => Shown.Source(language, source.toString)
      case _ => Shown.Blocks(state)
    }

  private def greenFlag(state: ProgrammingState): ProgrammingState =
    ProgrammingStateConverter.convertToLanguage(state, SnapLanguage).toOption.collect { case snap: ProgrammingStateSnapStructured => snap }
      .fold(state)(snap => snap.copy(model = ProgramEntryPoint.snap(snap.model)))

  /** Code written for one language; Snap! code is a project shown as blocks. */
  def authored(code: LanguageMapContent.Code): Shown =
    if code.programmingLanguage == SnapLanguage then Shown.Blocks(ProgrammingState.fromRaw(code.code, SnapLanguage))
    else Shown.Source(code.programmingLanguage, code.code)

  /** The entry point's source in `language`, if programs are converted to it and the conversion succeeds. */
  private def sourceIn(state: ProgrammingState, language: ProgrammingLanguage): Option[Shown] =
    Option.when(language == Python || language == Java)(ProgrammingStateConverter.convertToLanguage(state, language).toOption).flatten.collect {
      case converted: ProgrammingStateTextBased =>
        Try(if language == Python then ProgramEntryPoint.pythonSource(converted) else ProgramEntryPoint.javaSource(converted))
    }.flatMap(_.toOption).map(Shown.Source(language, _))

  private def own(state: ProgrammingState): Shown =
    sourceIn(state, state.associatedLanguage).getOrElse(Shown.Blocks(greenFlag(state)))

  /** `state` in the chosen language when `offered` includes it, otherwise in the first offered language. The
    * conversion runs asynchronously; the previous view stays until the next one is ready.
    */
  def selectedProgram(state: Signal[ProgrammingState], choice: Var[ProgrammingLanguage], offered: Signal[Seq[ProgrammingLanguage]],
      label: Signal[String], humanLanguage: Signal[HumanLanguage],
      snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig(), fullProject: Boolean = false): Element = {
    val languages = previewed(offered)
    val shown = state.combineWith(shownLanguage(choice.signal, offered)).distinct.flatMapSwitch { (current, target) =>
      EventStream.fromFuture(Future(if fullProject then project(current, target) else program(current, target)))
    }.map(Option(_)).toSignal(None)
    apply(shown, languages, choice, label, humanLanguage, snapConfig)
  }

  /** The language [[selectedProgram]] shows for `choice` among `offered`: the chosen one when it is offered and
    * previewable, otherwise the first offered one that is.
    */
  def shownLanguage(choice: Signal[ProgrammingLanguage], offered: Signal[Seq[ProgrammingLanguage]]): Signal[ProgrammingLanguage] =
    choice.combineWith(previewed(offered)).map { (language, available) =>
      if available.contains(language) then language else available.headOption.getOrElse(SnapLanguage)
    }.distinct

  private def previewed(offered: Signal[Seq[ProgrammingLanguage]]): Signal[Seq[ProgrammingLanguage]] =
    offered.map(_.filter(previewLanguages.contains)).distinct

  /** The view of `shown` (nothing until it is known) with tabs for `languages`, named `label`, that set `choice`;
    * a single language has no tabs.
    * The tab of the shown language is selected; its view is created once per language, so edits update it in place.
    * Code follows the workbook's light style. Where `picking` gives a [[StatementPicking]] for a language, the reader
    * chooses statements of its source by clicking them; with `blockPicking`, Snap's blocks and the custom blocks'
    * definitions are shown and chosen by clicking them ([[SnapBlockPicker]]).
    */
  def apply(shown: Signal[Option[Shown]], languages: Signal[Seq[ProgrammingLanguage]], choice: Var[ProgrammingLanguage],
      label: Signal[String], humanLanguage: Signal[HumanLanguage], snapConfig: SnapCodeEditorConfig,
      picking: ProgrammingLanguage => Option[StatementPicking] = _ => None, blockPicking: Option[BlockPicking] = None): Element = {
    // The mounted panel, whose height a Snap view keeps while it draws (`Panel.height`).
    val mountedPanel = Var(Option.empty[org.scalajs.dom.Element])
    val tabs = HtmlTabbedElement[Panel, LanguageTab](languages.map(_.map(LanguageTab(_))),
      Panel(shown.map(_.getOrElse(Shown.Source(Python, ""))), humanLanguage, snapConfig, picking, blockPicking,
        () => mountedPanel.now().map(_.getBoundingClientRect().height).filter(_ > 0)),
      shown.map(_.map(value => LanguageTab(value.language))), tab => choice.set(tab.language), label)
    div(cls := "code-view editor-appearance", dataAttr("editor-theme") := "light",
      tabs.tabListIfChoice,
      tabs.panel(onMountUnmountCallback(ctx => mountedPanel.set(Some(ctx.thisNode.ref)), _ => mountedPanel.set(None))))
  }

  /** What every tab of a code view shows: the current program, in the tab's language once it is converted. `height` is
    * the panel's height as the previous tab left it: a Snap view keeps it until its image is drawn, so switching a view
    * to blocks does not shrink the page for a moment and scroll it.
    */
  private final case class Panel(shown: Signal[Shown], humanLanguage: Signal[HumanLanguage], snapConfig: SnapCodeEditorConfig,
      picking: ProgrammingLanguage => Option[StatementPicking], blockPicking: Option[BlockPicking], height: () => Option[Double])

  private final case class LanguageTab(language: ProgrammingLanguage) extends ProgrammingLanguageTab[Panel] {
    override def content(panel: Panel): HtmlAppElement =
      if language == SnapLanguage then {
        val state = panel.shown.map {
          case Shown.Blocks(state) => state
          case Shown.Source(language, code) => ProgrammingStateConverter.readState(code, language).toOption.getOrElse(ProgrammingStateSnapStructured.empty)
        }
        val reserved = panel.height()
        panel.blockPicking.fold[HtmlAppElement](SnapPreviewEditor(state, panel.snapConfig, SnapMorphicSession(), panel.humanLanguage, reserved))(
          picking => SnapBlockPicker(state.map(current => Try(current.toSnapXml).getOrElse("")), picking, panel.snapConfig,
            panel.humanLanguage, reserved))
      }
      else CodeMirrorEditor(CodeMirrorEditor.Content.Shown(panel.shown.map {
        case Shown.Source(_, code) => code
        case Shown.Blocks(_) => ""
      }), language, picking = panel.picking(language))
  }
}
