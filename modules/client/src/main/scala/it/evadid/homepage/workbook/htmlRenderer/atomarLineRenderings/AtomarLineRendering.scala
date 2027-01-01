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

  /** The class of a line of cards ([[cardLineContent]]). */
  val CardLineClass = "element-card-grid"

  /** The name of the button opening an interaction's fullscreen editor, unless the interaction names its own. */
  val OpenEditorLabel: LanguageMapContentId = InteractionEditorLabel.Editor("OpenEditor")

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
    basicLine(fullInfo, workbookElement, cardLineContent(workbookElement, cards), CardLineClass)

  /** A card with `preview`, shown large while `enlargeable`, on top of `interaction`'s [[editorActions]]. With
    * `clickToEdit`, a click on the preview opens the editor too ([[ClickToEdit]]).
    */
  def editorCard(fullInfo: FullInfo, interaction: WorkbookInteractionElement[? <: InteractionFormat], headline: LanguageMapContentId,
      preview: DomElementCollection, openEditor: () => HtmlAppElement, clickToEdit: Boolean,
      enlargeable: Signal[Boolean] = Val(true)): ElementCard = {
    val frame = ContentFrame(fullInfo, fullInfo.signals.textSignal(headline), preview, enlargeable)
    ElementCard(fullInfo, WorkbookContent(headline), div(cls := "editor-card",
      if clickToEdit then ClickToEdit(fullInfo, frame, openEditor) else frame,
      editorActions(fullInfo, interaction, openEditor)))
  }

  /** What a line does with `interaction`, below its preview: the button opening the fullscreen editor
    * ([[openEditorButton]]) and, where the exercise opens on its own, the link to it ([[ExerciseLinkButton]], as in a
    * programming exercise's Code row).
    */
  def editorActions(fullInfo: FullInfo, interaction: WorkbookInteractionElement[? <: InteractionFormat], openEditor: () => HtmlAppElement,
      label: LanguageMapContentId = OpenEditorLabel): Element =
    div(cls := "editor-card__actions", openEditorButton(fullInfo, openEditor, label),
      ExerciseLinkButton(fullInfo, interaction, InteractionEditorLabel.ProgrammingEditor("CopyLink")))

  /** The button opening the fullscreen editor. The editor is created on opening (`openEditor`), so it starts from the
    * current answer and is released when fullscreen closes.
    */
  def openEditorButton(fullInfo: FullInfo, openEditor: () => HtmlAppElement, label: LanguageMapContentId, modifiers: Modifier[Button]*): Element =
    HtmlButtonElement.withTextLabel(fullInfo, label,
      _ => fullInfo.displayControl.setFullscreen(openEditor()), modifiers = modifiers *).getDomElement()

  def basicLine(fullInfo: FullInfo, workbookElement: WorkbookElement, content: DomElementCollection,
      additionalCssString: String = ""): AtomarLineRendering = workbookElement match {
    case d: WorkbookDisplayElement => RenderingDisplayLine(d, content, additionalCssString)
    case s: WorkbookStructureElement[?] => RenderingStructureLine(s, content, additionalCssString)
    case i: WorkbookInteractionElement[? <: InteractionFormat] => RenderingInteractionLine(fullInfo, GradedPart.whole(i), content, additionalCssString)
  }

  /** A line of `cards` reporting on `part` (an interaction, or a stage of a shared exercise), with its renderer's own
    * `extraRows` and those of an `embedded` interaction in the rail ([[InteractionRows]]); see [[cardLine]].
    */
  def partCardLine[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], cards: Seq[ElementCard],
      extraRows: Seq[InteractionRow] = Nil, embedded: Option[WorkbookInteractionElement[? <: InteractionFormat]] = None): AtomarLineRendering =
    RenderingInteractionLine(fullInfo, part, cardLineContent(part.element, cards), CardLineClass, extraRows, embedded)


}
