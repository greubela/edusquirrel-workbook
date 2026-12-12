package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement

/** What a button offers at one moment; a signal of it drives a [[StatefulButton]].
  *
  * @param icon    the button's sign before its label, as a key the button renders
  * @param enabled whether the button accepts a click, apart from loading
  * @param loading whether the button's action runs: it then shows its loading icon, is busy and accepts no click
  */
final case class ButtonState[+I](icon: Option[I] = None, enabled: Boolean = true, loading: Boolean = false) {
  def clickable: Boolean = enabled && !loading
}

/** A button whose clickability, busy state and icon follow `state`; label, tooltip and styling come as `modifiers`
  * after the icon. A click runs `onPress` only while the state is clickable.
  */
final class StatefulButton[I](state: Signal[ButtonState[I]], renderIcon: I => Element, loadingIcon: () => Element,
    onPress: () => Unit, modifiers: Modifier[Button]*) extends HtmlAppElement {

  private val current = state.distinct
  /** The loading icon while loading, else the state's icon; an unchanged sign is not drawn again. */
  private val sign: Signal[Option[Element]] = current.map(s => (s.loading, Option.unless(s.loading)(s.icon).flatten)).distinct
    .map((loading, icon) => if loading then Some(loadingIcon()) else icon.map(renderIcon))

  private val element: Button = button(typ := "button",
    aria.busy <-- current.map(_.loading),
    disabled <-- current.map(!_.clickable),
    child.maybe <-- sign,
    onClick.compose(_.sample(current).filter(_.clickable)) --> (_ => onPress()),
    modifiers)

  override def getDomElement(): Element = element
}
