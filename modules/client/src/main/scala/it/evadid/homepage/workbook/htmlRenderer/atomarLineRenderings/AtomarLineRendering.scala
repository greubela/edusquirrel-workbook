package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ExerciseLinkButton
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionRow
import it.evadid.workbook.elements.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskEditorShell
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.ContentFrame
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.reports.GradedPart

trait AtomarLineRendering extends HtmlAppElement {

  def getDomElement(): Element = render

  lazy val render: Element
  lazy val elementsWithoutContainer: DomElementCollection

  protected val elementCssString: String = "workbook-element"
  protected val displayCssString: String = "display-element"
  protected val interactionCssString: String = "interaction-element"
  protected val interactionContentCssString: String = "interaction-element-content"
  protected val structureCssString: String = "structure-element"

}

object AtomarLineRendering {

  /** A box's title with its task number: an exercise container's or an exercise selection's (`task`). */
  def taskTitleLine(fullInfo: FullInfo, task: WorkbookElement, title: LanguageMapContentId): AtomarLineRendering = {
    val number = fullInfo.signals.workbook.map(_.flatMap(_.loadedWorkbook.taskNumbers.get(task.elementId))).distinct
    RenderingAsContainerTitle(fullInfo.signals.textSignal(title), 1, number)
  }

  def cardLineContent(workbookElement: WorkbookElement, cards: Seq[ElementCard]): Element = {
    div(
      cls := "element-cards",
      div(cls := "element-card-line label-line",
        cards.map(_.labelElement)),
      div(cls := "element-card-line content-line",
        cards.map(_.contentElement))
    )
  }

  /** A line of `cards`. */
  def cardLine(fullInfo: FullInfo, workbookElement: WorkbookElement, cards: Seq[ElementCard]): AtomarLineRendering =
    basicLine(fullInfo, workbookElement, cardLineContent(workbookElement, cards), "element-card-grid")

  /** A card with `preview` on top of `interaction`'s [[editorActions]]. */
  def editorCard(fullInfo: FullInfo, interaction: WorkbookInteractionElement[? <: InteractionFormat], headline: LanguageMapContentId,
      preview: DomElementCollection, openEditor: () => HtmlAppElement): ElementCard =
    ElementCard(fullInfo, WorkbookContent(headline), div(cls := "editor-card", ContentFrame(fullInfo, fullInfo.signals.textSignal(headline), preview),
      editorActions(fullInfo, interaction, openEditor)))

  /** What a line does with `interaction`, below its preview: the button opening the fullscreen editor
    * ([[openEditorButton]]) and, where the exercise opens on its own, the link to it ([[ExerciseLinkButton]], as in a
    * programming exercise's Code row).
    */
  def editorActions(fullInfo: FullInfo, interaction: WorkbookInteractionElement[? <: InteractionFormat], openEditor: () => HtmlAppElement): Element =
    div(cls := "editor-card__actions", openEditorButton(fullInfo, openEditor),
      ExerciseLinkButton(fullInfo, interaction, InteractionEditorLabel.ProgrammingEditor("CopyLink")))

  /** The button opening the fullscreen editor. The editor is created on opening (`openEditor`), so it starts from the
    * current answer and is released when fullscreen closes.
    */
  def openEditorButton(fullInfo: FullInfo, openEditor: () => HtmlAppElement, modifiers: Modifier[Button]*): Element =
    HtmlButtonElement.withTextLabel(fullInfo, InteractionEditorLabel.Editor("OpenEditor"),
      _ => fullInfo.displayControl.setFullscreen(openEditor()), modifiers = modifiers*).getDomElement()

  /** A line holding only the [[editorCard]] of `interaction`, whose editor opens beside the task's hints and checks
    * ([[TaskEditorShell]]).
    */
  def editorCardLine[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], headline: LanguageMapContentId,
      preview: DomElementCollection, openEditor: () => Editor[?]): AtomarLineRendering =
    cardLine(fullInfo, interaction, List(editorCard(fullInfo, interaction, headline, preview, () => TaskEditorShell.of(fullInfo, interaction, openEditor()))))

  def basicLine(fullInfo: FullInfo, workbookElement: WorkbookElement, content: DomElementCollection,
      additionalCssString: String = ""): AtomarLineRendering = workbookElement match {
    case d: WorkbookDisplayElement => RenderingDisplayLine(d, content, additionalCssString)
    case s: WorkbookStructureElement[?] => RenderingStructureLine(s, content, additionalCssString)
    case i: WorkbookInteractionElement[? <: InteractionFormat] => RenderingInteractionLine(fullInfo, GradedPart.whole(i), content, additionalCssString)
  }

  /** A line of `cards` reporting on `part` (an interaction, or a stage of a shared exercise), with its renderer's own
    * `extraRows` in the rail; see [[cardLine]].
    */
  def partCardLine[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], cards: Seq[ElementCard],
      extraRows: Seq[InteractionRow] = Nil): AtomarLineRendering =
    RenderingInteractionLine(fullInfo, part, cardLineContent(part.element, cards), "element-card-grid", extraRows)


}
