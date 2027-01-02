package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ClickToEdit, ElementCard}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{TaskEditorShell, TaskSidePanel}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.sync.UpdateImportance

/** How an interaction shows an answer, built on an [[AnswerBinding]]: the workbook line binds it to the page's answers,
  * the class overview to a copy of a learner's answer that nothing saves ([[AnswerPreview]]).
  */
enum AnswerView {
  /** Controls shown in the line itself; `lineClass` styles the line around them. With an `editor`, the
    * content only shows the answer, such as an assignment board in brief: a click on it opens the editor, as does the
    * editor's button after it.
    */
  case Inline(content: DomElementCollection, lineClass: String = "", editor: Option[AnswerView.EditorButton] = None)

  /** A card headed `headline` with `preview`, whose button opens `editor` in full screen. The task's `modules` (views
    * the answer does not change, such as the drawing a find-line task asks about; built anew for each place) are cards
    * before it in the line and stand beside the editor on the page, where `checks` says the checks stand
    * ([[it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskSidePanel]]). The preview can be shown large while
    * `enlargeable`. A click on it opens the editor too, as far as [[AnswerView.Preview]] says.
    */
  case Card(headline: LanguageMapContentId, preview: AnswerView.Preview, editor: () => Editor[?],
      modules: () => Seq[ElementCard] = () => Nil, checks: TaskSidePanel.Checks = TaskSidePanel.Checks.OwnTab,
      enlargeable: Signal[Boolean] = Val(true))
}

object AnswerView {
  /** A card's preview and where a click on it opens the editor ([[ClickToEdit]]). */
  enum Preview {
    /** `content` only shows the answer: a click anywhere on it opens the editor. */
    case Shown(content: DomElementCollection)

    /** A preview that is operated itself, such as the program a find-line task picks its line in or the mailbox whose
      * folders can be switched: only the part `content` passes to its argument opens the editor.
      */
    case Operated(content: (Element => Element) => DomElementCollection)
  }

  /** The button named `label` that opens `open`'s editor in full screen. */
  final case class EditorButton(label: LanguageMapContentId, open: () => Editor[?])

  /** A renderer whose line is its [[AnswerView]] on the page's answer to the interaction: inline controls as a basic
    * line, a card as an editor card line. Renderers of interactions whose answer has a view of its own implement this.
    */
  trait Factory[F <: InteractionFormat, T <: WorkbookInteractionElement[F]] extends LineBasedRenderingFactory[T] {
    /** How much a change of the answer matters for syncing it. */
    protected def importance: UpdateImportance = UpdateImportance.MAJOR

    def answerView(fullInfo: FullInfo, element: T, answer: AnswerBinding[InteractionFormat.State[F]]): AnswerView

    /** Another person's answers in brief, read from their `history`, where a compact view tells more than their answer
      * in [[answerView]] (how far a slideshow got); the class overview and the submission review show it
      * ([[AnswerPreview]]) in place of [[answerView]] on a copy, without its editor. None by default.
      */
    def overview(fullInfo: FullInfo, element: T, history: InteractionHistory[F]): Option[Element] = None

    override protected def createRendering(fullInfo: FullInfo, element: T): AtomarLineRendering = {
      val view = answerView(fullInfo, element, AnswerBinding.page(fullInfo, element, importance))
      val (lineClass, shell): (String, Editor[?] => HtmlAppElement) = view match {
        case Inline(_, lineClass, _) => (lineClass, TaskEditorShell.of(fullInfo, element, _))
        case Card(_, _, _, modules, checks, _) =>
          (AtomarLineRendering.CardLineClass, TaskEditorShell.of(fullInfo, element, _, modules(), checks))
      }
      AtomarLineRendering.basicLine(fullInfo, element, content(fullInfo, element, view, Some(shell)), lineClass)
    }
  }

  /** What `view` of `interaction` shows in its line: inline controls, followed by the editor's button where there is an
    * editor, or the task's modules and the card ([[AtomarLineRendering.cardLineContent]]) whose button opens the editor. The editor opens in
    * the shell `shell` makes; without one (the grading page, which has no full screen), the view shows no editor button
    * and a card only its preview.
    */
  def content(fullInfo: FullInfo, interaction: WorkbookInteractionElement[? <: InteractionFormat], view: AnswerView,
      shell: Option[Editor[?] => HtmlAppElement]): DomElementCollection = view match {
    case Inline(controls, _, editor) => editor.zip(shell).fold(controls)((button, inShell) => {
      val open = () => inShell(button.open())
      div(cls := "editor-card", ClickToEdit(fullInfo, children <-- controls.allElementsSignal, open),
        AtomarLineRendering.editorActions(fullInfo, interaction, open, button.label))
    })
    case Card(headline, preview, editor, modules, _, enlargeable) =>
      val card = shell match {
        case None =>
          val shown = preview match {
            case Preview.Shown(content) => content
            case Preview.Operated(content) => content(identity)
          }
          ElementCard.preview(fullInfo, WorkbookContent(headline), shown, enlargeable)
        case Some(inShell) =>
          val open = () => inShell(editor())
          val (shown, clickToEdit) = preview match {
            case Preview.Shown(content) => (content, true)
            case Preview.Operated(content) => (content(ClickToEdit(fullInfo, _, open)), false)
          }
          AtomarLineRendering.editorCard(fullInfo, interaction, headline, shown, open, clickToEdit, enlargeable)
      }
      AtomarLineRendering.cardLineContent(interaction, modules() :+ card)
  }
}

/** What an answer view works on: the answer (`answer`), whether its parts are judged (`assessed`) and which of them are
  * wrong (`wrongParts`, see [[WorkbookInteractionElement.wrongParts]]), Reset back to the exercise's start (`reset`),
  * drafts of text inside the answer (`textDraft`) and recording the shown answer as given while none is
  * (`recordShown`, for a view where seeing the start answer is answering, as a slideshow's first slide). The page binds
  * them to its answers and their history ([[page]]); a copy keeps them to itself ([[copy]]).
  */
final case class AnswerBinding[S](answer: Var[S], assessed: Signal[Boolean], wrongParts: Signal[Set[Int]],
    reset: AnswerReset, textDraft: (S => String, (S, String) => S) => TextDraft[Unit], recordShown: () => Unit) {
  /** The name of a radio group `base` of this view: several views of one interaction (the class overview's tiles) each
    * need their own group.
    */
  def radioGroup(base: String): String = s"$base-${System.identityHashCode(this)}"
}

object AnswerBinding {
  /** The page's answer to `interaction`, changes recorded with `importance`; judged as its last complete assessment
    * judged it ([[it.evadid.workbook.reports.CheckReport]]).
    */
  def page[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F],
      importance: UpdateImportance): AnswerBinding[InteractionFormat.State[F]] = {
    val checks = fullInfo.reporters.reportersFor(interaction).grading.checks
    AnswerBinding(fullInfo.interactions.boundVar(interaction, importance), checks.map(_.assessed).distinct,
      checks.map(_.wrongParts).distinct,
      AnswerReset.of(fullInfo.interactions, interaction),
      (get, set) => TextDraft.ofAnswer(fullInfo.interactions, interaction, get, set),
      () => fullInfo.interactions.recordShownAnswer(interaction, importance))
  }

  /** A copy starting at `start` that nothing saves: judged by `interaction`'s own rules whenever it has graders, for a
    * teacher who reads it whether or not the learner checked; Reset returns to `interaction`'s start, showing it records
    * nothing.
    */
  def copy[F <: InteractionFormat](interaction: WorkbookInteractionElement[F],
      start: InteractionFormat.State[F]): AnswerBinding[InteractionFormat.State[F]] = {
    val answer = Var(start)
    AnswerBinding(answer, Val(interaction.gradingElements.nonEmpty), answer.signal.map(interaction.wrongParts).distinct,
      AnswerReset.toValue(answer, interaction.defaultValue),
      (get, set) => TextDraft(() => (), _ => Some(get(answer.now())), answer.signal, (_, typed, _) => answer.update(set(_, typed)),
        EventStream.empty), () => ())
  }
}
