package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.facades.internal.CodeMirrorStatementMarks
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.snap.{BlockPicking, SnapBlockPicker, SnapCodeEditorConfig, SnapMorphicSession, SnapPreviewEditor}
import it.evadid.homepage.webElements.editor.codemirror.{CodeMirrorEditor, StatementPicking}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{LanguageProfile, ProgramView, ProgrammingStateConverter}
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

    /** Source text of one language other than Snap!, whose programs are always [[Blocks]], read as a program
      * depending on `dependencies` (the flowchart gutter charts it so).
      */
    case Source(sourceLanguage: ProgrammingLanguage, code: String, dependencies: Set[BeDependency] = Set.empty)

    def language: ProgrammingLanguage = this match {
      case Blocks(_) => SnapLanguage
      case Source(language, _, _) => language
    }
  }

  /** The languages a program preview shows: blocks or converted source, from its entry point
    * ([[ProgramEntryPoint.source]]).
    */
  val previewLanguages: Seq[ProgrammingLanguage] = LanguageProfile.all.map(_.language)
    .filter(language => blocks(language) || ProgramEntryPoint.source(language).isDefined)

  /** Whether programs of `language` are shown as Snap's blocks ([[LanguageProfile.view]]). */
  private def blocks(language: ProgrammingLanguage): Boolean = LanguageProfile.view(language) == ProgramView.SnapBlocks

  /** Where `state` starts ([[ProgramEntryPoint]]) in `language`: its `main` method or class, or its green-flag
    * scripts, never a whole larger program. A draft without that form is shown in its own language.
    */
  def program(state: ProgrammingState, language: ProgrammingLanguage): Shown =
    if blocks(language) then Shown.Blocks(greenFlag(state))
    else sourceIn(state, language).getOrElse(own(state))

  /** A complete read-only project, including helper definitions and detached scripts rather than just its entry point. */
  def project(state: ProgrammingState, language: ProgrammingLanguage): Shown =
    ProgrammingStateConverter.convertToLanguage(state, language).toOption match {
      case Some(snap: ProgrammingStateSnapStructured) => Shown.Blocks(snap)
      case Some(source: ProgrammingStateTextBased) => Shown.Source(language, source.toString, source.availableDependencies)
      case _ => Shown.Blocks(state)
    }

  private def greenFlag(state: ProgrammingState): ProgrammingState =
    ProgrammingStateConverter.convertToLanguage(state, SnapLanguage).toOption.collect { case snap: ProgrammingStateSnapStructured => snap }
      .fold(state)(snap => snap.copy(model = ProgramEntryPoint.snap(snap.model)))

  /** Code written for one language; Snap! code is a project shown as blocks. */
  def authored(code: LanguageMapContent.Code): Shown =
    if blocks(code.programmingLanguage) then Shown.Blocks(ProgrammingState.fromRaw(code.code, code.programmingLanguage))
    else Shown.Source(code.programmingLanguage, code.code)

  /** The entry point's source in `language`, if programs are converted to it and the conversion succeeds. */
  private def sourceIn(state: ProgrammingState, language: ProgrammingLanguage): Option[Shown] =
    ProgramEntryPoint.source(language).flatMap(entry => ProgrammingStateConverter.convertToLanguage(state, language).toOption.collect {
      case converted: ProgrammingStateTextBased => Try(Shown.Source(language, entry(converted), converted.availableDependencies))
    }.flatMap(_.toOption))

  private def own(state: ProgrammingState): Shown =
    sourceIn(state, state.associatedLanguage).getOrElse(Shown.Blocks(greenFlag(state)))

  /** `state` in the chosen language when `offered` includes it, otherwise in the first offered language. The
    * language is chosen elsewhere, such as in the workbook's navigation; the view offers no choice itself. The
    * conversion runs asynchronously; the previous view stays until the next one is ready.
    */
  def selectedProgram(state: Signal[ProgrammingState], choice: Signal[ProgrammingLanguage], offered: Signal[Seq[ProgrammingLanguage]],
      humanLanguage: Signal[HumanLanguage], flowchart: Signal[Boolean], snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig(),
      fullProject: Boolean = false): Element = {
    val shown = state.combineWith(shownLanguage(choice, offered)).distinct.flatMapSwitch { (current, target) =>
      EventStream.fromFuture(Future(if fullProject then project(current, target) else program(current, target)))
    }.map(Option(_)).toSignal(None)
    apply(shown, humanLanguage, flowchart, snapConfig)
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

  /** The view of `shown` (nothing until it is known), without a choice of language.
    * Its view is created once per language, so edits update it in place.
    * Code follows the workbook's light style, with the flowchart gutter while `flowchart` holds (the reader's setting
    * for the editors, [[it.evadid.homepage.control.info.HomepageSignalInfo.flowchartShown]]). Where `picking` gives a
    * [[StatementPicking]] for a language, the reader chooses statements of its source by clicking them; with `blockPicking`, Snap's blocks and the custom blocks'
    * definitions are shown and chosen by clicking them ([[SnapBlockPicker]]).
    */
  def apply(shown: Signal[Option[Shown]], humanLanguage: Signal[HumanLanguage], flowchart: Signal[Boolean], snapConfig: SnapCodeEditorConfig,
      picking: ProgrammingLanguage => Option[StatementPicking] = _ => None, blockPicking: Option[BlockPicking] = None): Element = {
    // The mounted view, whose height a Snap view keeps while it draws (`Panel.height`).
    val mounted = Var(Option.empty[org.scalajs.dom.Element])
    val panel = Panel(shown.map(_.getOrElse(Shown.Source(Python, ""))), humanLanguage, flowchart, snapConfig, picking, blockPicking,
      () => mounted.now().map(_.getBoundingClientRect().height).filter(_ > 0))
    div(cls := "code-view editor-appearance", dataAttr("editor-theme") := "light",
      div(onMountUnmountCallback(ctx => mounted.set(Some(ctx.thisNode.ref)), _ => mounted.set(None)),
        child <-- shown.map(_.map(_.language)).distinct.map(_.fold(div())(view(_, panel).getDomElement()))))
  }

  /** What a code view shows in every language: the current program, in that language once it is converted. `height`
    * is the view's height as the previous language left it: a Snap view keeps it until its image is drawn, so switching
    * a view to blocks does not shrink the page for a moment and scroll it.
    */
  private final case class Panel(shown: Signal[Shown], humanLanguage: Signal[HumanLanguage], flowchart: Signal[Boolean], snapConfig: SnapCodeEditorConfig,
      picking: ProgrammingLanguage => Option[StatementPicking], blockPicking: Option[BlockPicking], height: () => Option[Double])

  /** The mark of the chosen statement or block in a rendered code view (`view` or an element around it), if one shows. */
  def chosenMark(view: org.scalajs.dom.Element): Option[org.scalajs.dom.Element] =
    Option(view.querySelector(s".${CodeMirrorStatementMarks.lineClass("chosen")}, .${SnapBlockPicker.markClass("chosen")}"))

  private def view(language: ProgrammingLanguage, panel: Panel): HtmlAppElement =
    if blocks(language) then {
      val state = panel.shown.map {
        case Shown.Blocks(state) => state
        case Shown.Source(language, code, _) => ProgrammingStateConverter.readState(code, language).toOption.getOrElse(ProgrammingStateSnapStructured.empty)
      }
      val reserved = panel.height()
      panel.blockPicking.fold[HtmlAppElement](SnapPreviewEditor(state, panel.snapConfig, SnapMorphicSession(), panel.humanLanguage, reserved))(
        picking => SnapBlockPicker(state.map(current => Try(current.toSnapXml).getOrElse("")), picking, panel.snapConfig,
          panel.humanLanguage, reserved))
    }
    else CodeMirrorEditor(CodeMirrorEditor.Content.Shown(panel.shown.map {
      case Shown.Source(_, code, _) => code
      case Shown.Blocks(_) => ""
    }, panel.flowchart), language, picking = panel.picking(language), dependencies = panel.shown.map {
      case Shown.Source(_, _, dependencies) => dependencies
      case Shown.Blocks(_) => Set.empty
    }.distinct)
}
