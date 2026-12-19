package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability

/** How a control shows its [[Availability]], alike on Eva's language tabs and the download buttons: a warned, waiting or
  * blocked control carries a sign at its upper right corner (warning, turning hourglass, blocked warning) and explains
  * itself in a [[HoverBox]] below it, in the colors of its sign.
  */
object AvailabilityMarks {
  /** The sign and the explanation box of a control in `state`; `id` names the box (the control's description). */
  def apply(id: String, state: Signal[Availability]): Seq[Modifier[HtmlElement]] =
    // The control's own classes say that it carries a sign, so styles need no `:has()` on it.
    (cls <-- state.map {
      case Availability.Available => ""
      case Availability.Warned(_) => "availability-marked"
      case Availability.Pending(_) => "availability-marked availability-marked--pending"
      case Availability.Disabled(_) => "availability-marked availability-marked--blocked"
    }) +:
      (child.maybe <-- state.map(sign).distinct.map(_.map((icon, css) => span(cls := s"availability-sign $css", icon.element)))) +:
      HoverBox(id, span(cls := "availability-explanation",
        cls <-- state.map {
          case Availability.Pending(_) => "availability-explanation--pending"
          case Availability.Disabled(_) => "availability-explanation--blocked"
          case _ => ""
        },
        child.text <-- state.map(_.explanation.getOrElse(""))), state.map(_.explanation.nonEmpty))

  /** The sign of a control that is warned about, waits or cannot be used: it shows that the control explains itself,
    * not only a greyed caption.
    */
  private def sign(state: Availability): Option[(UiIcon, String)] = state match {
    case Availability.Available => None
    case Availability.Warned(_) => Some(UiIcon.Warning -> "availability-sign--warning")
    case Availability.Pending(_) => Some(UiIcon.Analysing -> "availability-sign--pending")
    case Availability.Disabled(_) => Some(UiIcon.Warning -> "availability-sign--blocked")
  }
}
