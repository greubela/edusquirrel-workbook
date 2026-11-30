package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.homepage.webElements.basic.PageScrollLock
import org.scalajs.dom

/** The modal frame of every class diagram dialog: title, fields, error, extra actions, Cancel and the confirming
  * button. Escape and Cancel call `close`; the page does not scroll while it is open.
  */
object UmlStructureDialog {
  def apply(caption: Signal[String], fields: Modifier[HtmlElement], error: Signal[String], confirm: Signal[String],
            cancel: Signal[String], submit: Observer[Unit], close: () => Unit,
            extraActions: Modifier[HtmlElement] = emptyMod, confirmDisabled: Signal[Boolean] = Val(false)): Element =
    dialogTag(role := "dialog", aria.label <-- caption, cls := "java-function-editor__dialog",
      new EventProp[dom.Event]("cancel") --> { event =>
        event.preventDefault()
        event.stopPropagation()
        close()
      },
      onMountCallback(context => context.thisNode.ref.asInstanceOf[dom.html.Dialog].showModal()),
      onUnmountCallback(node => node.ref.asInstanceOf[dom.html.Dialog].close()),
      PageScrollLock.whileMounted,
      h2(cls := "java-function-editor__dialog-title", child.text <-- caption),
      fields,
      p(cls := "java-function-editor__dialog-error", role := "alert", child.text <-- error),
      div(cls := "java-function-editor__dialog-actions",
        extraActions,
        button(typ := "button", cls := "java-function-editor__button java-function-editor__button--secondary",
          child.text <-- cancel, onClick --> (_ => close())),
        button(typ := "button", cls := "java-function-editor__button java-function-editor__button--primary uml-dialog__confirm",
          disabled <-- confirmDisabled, child.text <-- confirm, onClick.mapToUnit --> submit)))

  /** A labelled text input editing `value`. */
  def field(caption: Signal[String], value: Var[String], modifiers: Modifier[Input]*): Element =
    labelTag(cls := "java-function-editor__field", span(child.text <-- caption),
      input(typ := "text", L.value <-- value.signal, onInput.mapToValue --> value.writer, modifiers))

  /** A labelled checkbox editing `checked`. */
  def checkbox(caption: Signal[String], checked: Var[Boolean], modifiers: Modifier[HtmlElement]*): Element =
    labelTag(input(typ := "checkbox", L.checked <-- checked.signal, onChange.mapToChecked --> checked.writer),
      span(child.text <-- caption), modifiers)
}
