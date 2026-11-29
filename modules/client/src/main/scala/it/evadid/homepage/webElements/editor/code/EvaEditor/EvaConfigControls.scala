package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*

/** A language editor with settings (such as the class diagram's private members), shown by [[EditorConfigSideTab]] while
  * the editor is selected. The settings' state belongs to the editor, so it outlives switching side tabs.
  */
trait EvaConfigControls {
  /** Creates the settings' controls; called each time the configuration tab shows them. */
  def configControls: Element
}

object EvaConfigControls {
  /** One labelled setting of the configuration tab. */
  def setting(label: Signal[String], control: Element): Element =
    fieldSet(legend(child.text <-- label), control)

  /** A labelled On/Off pair that sets `value`. */
  def switch(label: Signal[String], value: Var[Boolean], on: Signal[String], off: Signal[String]): Element =
    setting(label, EvaToolbarControls.segments(label, "group", Seq(true -> on, false -> off).map { (choice, caption) =>
      button(typ := "button", aria.pressed <-- value.signal.map(current => (current == choice).toString),
        child.text <-- caption, onClick --> (_ => value.set(choice)))
    }))
}
