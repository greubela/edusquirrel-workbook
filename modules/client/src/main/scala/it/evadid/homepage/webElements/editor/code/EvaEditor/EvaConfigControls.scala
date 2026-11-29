package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{Collapsible, MediaQuery}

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
    fieldSet(legend(child.text <-- label), control)

  /** A labelled On/Off pair that sets `value`. */
  def switch(label: Signal[String], value: Var[Boolean], on: Signal[String], off: Signal[String]): Element =
    setting(label, EvaToolbarControls.segments(label, "group", Seq(true -> on, false -> off).map { (choice, caption) =>
      button(typ := "button", aria.pressed <-- value.signal.map(current => (current == choice).toString),
        child.text <-- caption, onClick --> (_ => value.set(choice)))
    }))

  /** Whether an editor's class diagram is expanded (`shown`, a view of the editor's configuration): its section's
    * header and the Show/Hide setting switch the same [[Collapsible]]. On a small screen (narrow, or low like a
    * laptop) it starts collapsed and collapses again after each entry chosen in it, so the source keeps the space;
    * elsewhere it stays as set.
    */
  final class DiagramDisplay(shown: Var[Boolean], compactScreen: Signal[Boolean] = MediaQuery.matches(DiagramDisplay.smallScreen)) {
    val section: Collapsible = new Collapsible(shown.signal, shown.set)

    /** Collapses the diagram on a small screen now and whenever `choices` emits there. */
    def binders(choices: EventStream[Any]): Seq[Binder[HtmlElement]] = Seq(
      compactScreen --> (compact => if compact then shown.set(false)),
      choices.withCurrentValueOf(compactScreen) --> ((_, compact) => if compact then shown.set(false)))

    /** The labelled Show/Hide pair of the configuration tab. */
    def setting(label: Signal[String], show: Signal[String], hide: Signal[String]): Element =
      EvaConfigControls.setting(label, EvaToolbarControls.segments(label, "group", Seq(true -> show, false -> hide).map { (visible, caption) =>
        button(typ := "button", aria.controls := section.bodyId, aria.pressed <-- shown.signal.map(open => (open == visible).toString),
          child.text <-- caption, onClick --> (_ => shown.set(visible)))
      }))
  }

  object DiagramDisplay {
    val smallScreen: String = "(max-width: 760px), (max-height: 720px)"
  }
}
