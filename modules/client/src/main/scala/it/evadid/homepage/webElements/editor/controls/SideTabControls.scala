package it.evadid.homepage.webElements.editor.controls

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.workbook.elements.WorkbookContent

/** The controls in an editor's side tabs ([[EditorModes.sideTabs]]): the editors show only their
  * drawing area and keep every control in these tabs, grouped in titled cards. Styled in `side-tab-controls.css`.
  */
object SideTabControls {
  /** A side tab's content: its cards one below the other. */
  def panel(content: Modifier[HtmlElement]*): HtmlElement = div(cls := "side-tab-panel", content)

  /** A group of a tab's controls: a collapsible card titled with `title`, as the task's tab shows its cards
    * ([[ElementCard]]).
    */
  def card(fullInfo: FullInfo, title: LanguageMapContentId, content: Modifier[HtmlElement]*): Element =
    ElementCard(fullInfo, WorkbookContent(title), div(cls := "side-tab-card", content), collapsible = true).getDomElement()

  /** Captioned controls as a table: each caption beside its control. A field's caption is its label; a group of choice
    * buttons ([[Choices]]) is named by its caption instead, as a label would pass its clicks on to the first button.
    */
  def fields(rows: (Signal[String], HtmlElement | Choices)*): Element =
    div(cls := "side-tab-fields", rows.map {
      case (caption, choices: Choices) => choiceGroup(caption, choices)
      case (caption, control: HtmlElement @unchecked) => label(span(text <-- caption), control)
    })

  /** Choice buttons named by `caption`, which stands before them. */
  def choiceGroup(caption: Signal[String], choices: Choices): HtmlElement =
    div(role := "group", aria.label <-- caption, span(text <-- caption), div(cls := "side-tab-choices", choices.layout, choices.buttons))

  /** A row of buttons, outlined as Eva's toolbar and console buttons are (`eva-editor__segments`); a pressed one is
    * accented.
    */
  def tools(content: Modifier[HtmlElement]*): Element = div(cls := "side-tab-tools eva-editor__segments", role := "toolbar", content)

  /** Sets buttons one below the other, all equally wide: what an editor offers to load, such as its presets ([[tools]])
    * or datasets ([[Choices]]).
    */
  val stacked: Modifier[HtmlElement] = cls := "side-tab-stacked"

  /** A button of [[tools]] showing `icon` before `caption`. */
  def iconButton(icon: UiIcon, caption: Signal[String], content: Modifier[HtmlElement]*): HtmlElement =
    button(typ := "button", icon.element, span(text <-- caption), content)

  /** Choice buttons side by side or as `layout` sets them ([[stacked]]), one of them chosen, as a row of [[fields]] or a
    * [[choiceGroup]].
    */
  final case class Choices(buttons: Seq[HtmlElement], layout: Modifier[HtmlElement] = emptyMod)

  object Choices {
    /** The choice among `options`, each shown by its `name`. */
    def named[T](options: Seq[T], name: T => Signal[String], chosen: Signal[T], choose: T => Unit): Choices =
      Choices(options.map(option => LanguageSelectionLine.choice(name(option), chosen.map(_ == option), () => choose(option), text <-- name(option))))
  }
}
