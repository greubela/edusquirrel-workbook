package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{Playback, UiIcon}
import org.scalajs.dom.KeyboardEvent

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/**
  * Navigation over the steps of one execution: step 0 is the initial state, step k the state after k
  * operations. It opens at step 0, or `atEnd` at the last one, also for a new execution (a changed total). Arrow keys, Home and End work
  * while the controls have focus. Play advances one step per `playInterval` until the last step (from the last step,
  * it starts over); any other navigation or a new execution pauses it.
  */
final class StepNavigator(total: Signal[Int], label: LanguageMapContentId => Signal[String], playInterval: FiniteDuration = 800.millis,
    atEnd: Boolean = false) {
  /** The step an execution opens at; [[step]] keeps it within the total. */
  private val opening = if atEnd then Int.MaxValue else 0

  private val requested = Var(opening)

  val step: Signal[Int] = requested.signal.combineWith(total).map((wanted, count) => wanted.max(0).min(count)).distinct

  private val playback = Playback[(Int, Int)](step.combineWith(total), Val(playInterval), (current, count) => {
    if current < count then requested.set(current + 1)
    current + 1 < count
  })

  private def go(target: (Int, Int) => Int): Observer[(Int, Int)] = Observer { (current, count) =>
    playback.pause()
    requested.set(target(current, count).max(0).min(count))
  }

  /** From the last step, playing starts over. */
  private def togglePlaying(playing: Boolean, current: Int, count: Int): Unit =
    if playing then playback.pause()
    else {
      if current >= count then requested.set(0)
      playback.play()
    }

  private def playButton: Element = {
    val key = playback.playing.map(if _ then InteractionEditorLabel.StepNavigator("Pause") else InteractionEditorLabel.StepNavigator("Play"))
    val name = key.flatMapSwitch(label)
    button(typ := "button", cls := "step-navigator__button step-navigator__play", title <-- name, aria.label <-- name,
      aria.pressed <-- playback.playing.map(_.toString),
      child <-- playback.playing.map(if _ then UiIcon.Pause.element else UiIcon.Run.element),
      disabled <-- total.map(_ == 0),
      onClick.compose(_.sample(playback.playing.combineWith(step, total))) --> (togglePlaying(_, _, _)))
  }

  private def control(key: LanguageMapContentId, icon: UiIcon, target: (Int, Int) => Int, disabledWhen: (Int, Int) => Boolean): Element =
    button(typ := "button", cls := "step-navigator__button", title <-- label(key), aria.label <-- label(key),
      icon.element,
      disabled <-- step.combineWith(total).map(disabledWhen.tupled),
      onClick.compose(_.sample(step.combineWith(total))) --> go(target))

  def element: Element = {
    val position = step.combineWith(total, label(InteractionEditorLabel.StepNavigator("Position"))).map { (current, count, template) =>
      template.filledIn(Seq(current.toString, count.toString))
    }
    div(cls := "step-navigator", role := "group", aria.label <-- label(InteractionEditorLabel.StepNavigator("Navigation")),
      total.changes --> { _ => playback.pause(); requested.set(opening) },
      playback.binder,
      onKeyDown.compose(_.withCurrentValueOf(step, total)) --> { (event: KeyboardEvent, current: Int, count: Int) =>
        val target = event.key match {
          case "ArrowLeft" => Some(current - 1)
          case "ArrowRight" => Some(current + 1)
          case "Home" => Some(0)
          case "End" => Some(count)
          case _ => None
        }
        target.foreach { value => event.preventDefault(); playback.pause(); requested.set(value.max(0).min(count)) }
      },
      playButton,
      control(InteractionEditorLabel.StepNavigator("First"), UiIcon.StepFirst, (_, _) => 0, (current, _) => current == 0),
      control(InteractionEditorLabel.StepNavigator("Previous"), UiIcon.StepPrevious, (current, _) => current - 1, (current, _) => current == 0),
      input(typ := "range", cls := "step-navigator__range", minAttr := "0",
        maxAttr <-- total.map(_.toString), value <-- step.map(_.toString), aria.label <-- position,
        onInput.mapToValue.map(_.toIntOption.getOrElse(0)) --> { value => playback.pause(); requested.set(value) }),
      control(InteractionEditorLabel.StepNavigator("Next"), UiIcon.StepNext, (current, _) => current + 1, (current, count) => current >= count),
      control(InteractionEditorLabel.StepNavigator("Last"), UiIcon.StepLast, (_, count) => count, (current, count) => current >= count),
      // Compact visually; the range's label carries the full "step k of n" wording.
      span(cls := "step-navigator__position", aria.hidden := true,
        child.text <-- step.combineWith(total).map((current, count) => s"$current / $count")))
  }
}
