package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.MediaQuery

/** A language editor with settings (such as the class diagram's display), shown by [[EditorConfigSideTab]] while
  * the editor is selected. The settings' state belongs to the editor, so it outlives switching side tabs.
  */
trait EvaConfigControls {
  /** Creates the settings' controls; called each time the configuration tab shows them. */
  def configControls: Element
}

object EvaConfigControls {
  /** One labelled setting of the configuration tab. */
  def setting(label: Signal[String], control: Element): Element =
    div(cls := "eva-config__setting", span(cls := "eva-config__label", child.text <-- label), control)

  /** Whether an editor's class diagram is shown. On a small screen (narrow, or low like a laptop) it starts hidden
    * and hides again after each entry chosen in it, so the source keeps the space; elsewhere it stays as set.
    */
  final class DiagramDisplay(compactScreen: Signal[Boolean] = MediaQuery.matches(DiagramDisplay.smallScreen)) {
    private val shown = Var(true)
    val open: Signal[Boolean] = shown.signal

    /** Hides the diagram on a small screen now and whenever `choices` emits there. */
    def binders(choices: EventStream[Any]): Seq[Binder[HtmlElement]] = Seq(
      compactScreen --> (compact => if compact then shown.set(false)),
      choices.withCurrentValueOf(compactScreen) --> ((_, compact) => if compact then shown.set(false)))

    /** The labelled Show/Hide pair for the diagram element `controls`. */
    def setting(label: Signal[String], show: Signal[String], hide: Signal[String], controls: String): Element =
      EvaConfigControls.setting(label, EvaToolbarControls.segments(label, "group", Seq(true -> show, false -> hide).map { (visible, caption) =>
        button(typ := "button", aria.controls := controls, aria.pressed <-- shown.signal.map(open => (open == visible).toString),
          child.text <-- caption, onClick --> (_ => shown.set(visible)))
      }))
  }

  object DiagramDisplay {
    val smallScreen: String = "(max-width: 760px), (max-height: 720px)"
  }
}
