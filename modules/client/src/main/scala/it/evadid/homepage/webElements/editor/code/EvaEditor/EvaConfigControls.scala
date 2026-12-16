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
  /** One labelled setting as radio buttons that look like a single choice task (`choice-interaction`). `name` groups
    * the buttons within the configuration tab's form; an option whose `enabled` signal is false cannot be chosen.
    */
  def choice[A](name: String, caption: Signal[String], selected: Signal[A], options: Seq[(A, Signal[String])],
      choose: A => Unit, enabled: A => Signal[Boolean] = (_: A) => Val(true)): Element =
    fieldSet(cls := "choice-interaction", legend(child.text <-- caption),
      options.map { (option, text) =>
        label(
          input(typ := "radio", nameAttr := name, checked <-- selected.map(_ == option),
            disabled <-- enabled(option).map(!_),
            onChange.mapToChecked.filter(identity) --> (_ => choose(option))),
          span(child.text <-- text))
      })

  /** A labelled On/Off choice that sets `value`. */
  def switch(name: String, caption: Signal[String], value: Var[Boolean], on: Signal[String], off: Signal[String]): Element =
    choice(name, caption, value.signal, Seq(true -> on, false -> off), value.set)
}
