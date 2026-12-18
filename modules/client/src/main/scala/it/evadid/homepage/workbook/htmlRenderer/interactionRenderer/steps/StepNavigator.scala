package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import org.scalajs.dom.KeyboardEvent

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/**
  * Navigation over the steps of one execution: step 0 is the initial state, step k the state after k
  * operations. It starts at step 0, also for a new execution (a changed total). Arrow keys, Home and End work
  * while the controls have focus. Play advances one step per `playInterval` until the last step (from the last step,
  * it starts over); any other navigation or a new execution pauses it.
  */
final class StepNavigator(total: Signal[Int], label: LanguageMapContentId => Signal[String], playInterval: FiniteDuration = 800.millis) {
  private val requested = Var(0)
  private val playing = Var(false)

  val step: Signal[Int] = requested.signal.combineWith(total).map((wanted, count) => wanted.max(0).min(count)).distinct

  private def go(target: (Int, Int) => Int): Observer[(Int, Int)] = Observer { (current, count) =>
    playing.set(false)
    requested.set(target(current, count).max(0).min(count))
  }

  private def togglePlaying(current: Int, count: Int): Unit =
    if playing.now() then playing.set(false)
    else {
      if current >= count then requested.set(0)
      playing.set(true)
    }

  private def advance(current: Int, count: Int): Unit = {
    if current < count then requested.set(current + 1)
    if current + 1 >= count then playing.set(false)
  }

  private def playButton: Element = {
    val key = playing.signal.map(if _ then InteractionEditorLabel.StepNavigator("Pause") else InteractionEditorLabel.StepNavigator("Play"))
    val name = key.flatMapSwitch(label)
    button(typ := "button", cls := "step-navigator__button step-navigator__play", title <-- name, aria.label <-- name,
      aria.pressed <-- playing.signal.map(_.toString),
      child <-- playing.signal.map(if _ then UiIcon.Pause.element else UiIcon.Run.element),
      disabled <-- total.map(_ == 0),
      onClick.compose(_.sample(step.combineWith(total))) --> (togglePlaying(_, _)))
  }

  private def control(key: LanguageMapContentId, symbol: String, target: (Int, Int) => Int, disabledWhen: (Int, Int) => Boolean): Element =
    button(typ := "button", cls := "step-navigator__button", title <-- label(key), aria.label <-- label(key),
      span(aria.hidden := true, symbol),
      disabled <-- step.combineWith(total).map(disabledWhen.tupled),
      onClick.compose(_.sample(step.combineWith(total))) --> go(target))

  def element: Element = {
    val position = step.combineWith(total, label(InteractionEditorLabel.StepNavigator("Position"))).map { (current, count, template) =>
      template.filledIn(Seq(current.toString, count.toString))
    }
    div(cls := "step-navigator", role := "group", aria.label <-- label(InteractionEditorLabel.StepNavigator("Navigation")),
      total.changes --> { _ => playing.set(false); requested.set(0) },
      onUnmountCallback(_ => playing.set(false)),
      playing.signal.flatMapSwitch(on => if on then EventStream.periodic(playInterval.toMillis.toInt, resetOnStop = true).drop(1) else EventStream.empty)
        .withCurrentValueOf(step, total) --> { (_, current, count) => advance(current, count) },
      onKeyDown.compose(_.withCurrentValueOf(step, total)) --> { (event: KeyboardEvent, current: Int, count: Int) =>
        val target = event.key match {
          case "ArrowLeft" => Some(current - 1)
          case "ArrowRight" => Some(current + 1)
          case "Home" => Some(0)
          case "End" => Some(count)
          case _ => None
        }
        target.foreach { value => event.preventDefault(); playing.set(false); requested.set(value.max(0).min(count)) }
      },
      playButton,
      control(InteractionEditorLabel.StepNavigator("First"), "⏮", (_, _) => 0, (current, _) => current == 0),
      control(InteractionEditorLabel.StepNavigator("Previous"), "◀", (current, _) => current - 1, (current, _) => current == 0),
      input(typ := "range", cls := "step-navigator__range", minAttr := "0",
        maxAttr <-- total.map(_.toString), value <-- step.map(_.toString), aria.label <-- position,
        onInput.mapToValue.map(_.toIntOption.getOrElse(0)) --> { value => playing.set(false); requested.set(value) }),
      control(InteractionEditorLabel.StepNavigator("Next"), "▶", (current, _) => current + 1, (current, count) => current >= count),
      control(InteractionEditorLabel.StepNavigator("Last"), "⏭", (_, count) => count, (current, count) => current >= count),
      // Compact visually; the range's label carries the full "step k of n" wording.
      span(cls := "step-navigator__position", aria.hidden := true,
        child.text <-- step.combineWith(total).map((current, count) => s"$current / $count")))
  }
}
