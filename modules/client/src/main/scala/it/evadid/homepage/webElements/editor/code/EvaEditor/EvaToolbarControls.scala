package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon

/** A language editor whose editing modes join Eva's language tabs in its single toolbar line. Each control group is
  * an `eva-editor__segments` group ([[segments]]), or a second row of tabs ([[tabs]]); settings belong in [[EvaConfigControls]] instead.
  */
trait EvaToolbarControls {
  /** Created once per editor; Eva shows it while the editor is selected. */
  def toolbarControls: Element
}

object EvaToolbarControls {
  /** A segmented group of `buttons` with an accessible name, styled like Eva's language tabs. */
  def segments(label: Signal[String], groupRole: String, buttons: Seq[Element]): Element =
    div(cls := "eva-editor__segments", role := groupRole, aria.label <-- label, buttons)

  /** A second row of tabs beside Eva's language tabs (an editor's modes), a tab list like theirs: `buttons` are tabs. */
  def tabs(label: Signal[String], buttons: Seq[Element]): Element =
    div(cls := "html-tabs__list", role := "tablist", aria.label <-- label, buttons)

  /** One of those [[tabs]]: `caption` beside `icon`, `selected` while its view is shown, chosen by a click while `enabled`. */
  def tab(icon: UiIcon, caption: Signal[String], selected: Signal[Boolean], enabled: Signal[Boolean], choose: () => Unit): Element =
    button(typ := "button", role := "tab", icon.element, span(cls := "html-tabs__caption", child.text <-- caption), title <-- caption,
      aria.selected <-- selected, disabled <-- enabled.map(!_), onClick --> (_ => choose()))
}
