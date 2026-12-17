package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveSvgElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import org.scalajs.dom
import org.scalajs.dom.{MouseEvent, SVGSVGElement}

/** What a button offers at one moment; a signal of it drives an [[HtmlButtonElement]].
  *
  * @param content what the button shows first (an icon or its label), as a value the button renders
  * @param enabled whether the button accepts a click, apart from loading
  * @param loading whether the button's action runs: it then shows its loading icon, if it has one, is busy and accepts
  *                no click
  * @param visible whether the button is shown; a hidden button keeps its place
  */
final case class ButtonState[+C](content: Option[C] = None, enabled: Boolean = true, loading: Boolean = false,
    visible: Boolean = true) {
  def clickable: Boolean = enabled && !loading
}

/** A button whose content, clickability, busy state and visibility follow a signal of [[ButtonState]]: the one DOM
  * construction of every button made by the factories in the companion. A click runs `onPress` only while the state is
  * clickable (the button is not `disabled`); further label, tooltip and styling come as `modifiers` after the content.
  */
final class HtmlButtonElement private(state: Signal[ButtonState[Any]], sign: Signal[Option[Element]],
    onPress: MouseEvent => Any, modifiers: Seq[Modifier[Button]]) extends HtmlAppElement {

  private val current = state.distinct

  private val element: Button = button(typ := "button",
    aria.busy <-- current.map(_.loading),
    disabled <-- current.map(!_.clickable),
    visibility <-- current.map(s => if s.visible then "" else "hidden"),
    child.maybe <-- sign,
    // The action runs right in the DOM listener, gated by the button's own `disabled`: routed through an Airstream
    // stream it would run inside a transaction, which defers the state changes it makes until after it returns.
    onClick.filter(event => !event.currentTarget.asInstanceOf[dom.html.Button].disabled) --> (event => onPress(event)),
    modifiers)

  override def getDomElement(): Element = element
}

object HtmlButtonElement {

  /** A button following `state`, whose content `renderContent` draws; while loading it shows `loadingIcon` instead,
    * if given. An unchanged sign is not drawn again.
    */
  def apply[C](state: Signal[ButtonState[C]], renderContent: C => Element, loadingIcon: Option[() => Element],
      onPress: MouseEvent => Any, modifiers: Modifier[Button]*): HtmlButtonElement = {
    val sign = state.map { s =>
      val showsLoading = s.loading && loadingIcon.isDefined
      (showsLoading, Option.unless(showsLoading)(s.content).flatten)
    }.distinct.map((showsLoading, content) => if showsLoading then loadingIcon.map(_()) else content.map(renderContent))
    new HtmlButtonElement(state, sign, onPress, modifiers)
  }

  /** A round button showing `svg`. */
  def withSvgContent(svg: ReactiveSvgElement[SVGSVGElement], onAction: MouseEvent => Any = _ => ()): HtmlButtonElement =
    apply[Element](Val(ButtonState(Some(svg))), identity, None, onAction, cls := "button-svg")

  /** A button showing `label`; `state` gives its clickability, busy state and visibility. */
  def withLabel(label: Signal[String], onAction: MouseEvent => Any, state: Signal[ButtonState[Nothing]],
      modifiers: Modifier[Button]*): HtmlButtonElement =
    apply[String](label.combineWith(state).map((text, s) => s.copy(content = Some(text))), span(_), None, onAction, modifiers *)

  /** A rounded button labelled with the text of `contentId`. */
  def withTextLabel(fullInfo: FullInfo, contentId: LanguageMapContentId, onAction: MouseEvent => Any = _ => (),
      state: Signal[ButtonState[Nothing]] = Val(ButtonState()), modifiers: Modifier[Button]*): HtmlButtonElement =
    withLabel(fullInfo.signals.textSignal(contentId), onAction, state, (cls := "button-labeled") +: modifiers *)
}
