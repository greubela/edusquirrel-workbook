package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*

/** One of several things in turn, centred on its own line: ‹ `name` (2/5) ›. The arrows step to the previous and next
  * thing and stop at the ends; with a single thing only its `name` shows, without arrows or position. The owner keeps
  * which one is shown (`at`, counted from 0, of `count`) and changes it on `select`. Looks like the answer's history
  * stepper ([[it.evadid.homepage.webElements.editor.AnswerHistory.stepper]]).
  */
object Stepper {
  /** The arrows' titles. */
  final case class Labels(previous: Signal[String], next: Signal[String])

  def apply(count: Signal[Int], at: Signal[Int], select: Int => Unit, name: Signal[String], labels: Labels,
      modifiers: Modifier[HtmlElement]*): Element = {
    val place = count.combineWith(at).map((total, index) => (total, index.max(0).min((total - 1).max(0)))).distinct
    val several = count.map(_ > 1).distinct

    def arrow(icon: UiIcon, label: Signal[String], to: (Int, Int) => Option[Int]) = {
      val target = place.map(to.tupled)
      button(typ := "button", cls := "answer-stepper__button", icon.element, title <-- label, aria.label <-- label,
        hidden <-- several.map(!_), disabled <-- target.map(_.isEmpty),
        onClick.compose(_.sample(target)) --> (_.foreach(select)))
    }

    div(cls := "answer-stepper stepper", role := "group", modifiers,
      arrow(UiIcon.HistoryBack, labels.previous, (_, index) => Option.when(index > 0)(index - 1)),
      span(cls := "answer-stepper__position", aria.live := "polite",
        child.text <-- name.combineWith(place).map { (text, total, index) =>
          if total > 1 then s"$text (${index + 1}/$total)" else text
        }),
      arrow(UiIcon.HistoryForward, labels.next, (total, index) => Option.when(index + 1 < total)(index + 1)))
  }
}
