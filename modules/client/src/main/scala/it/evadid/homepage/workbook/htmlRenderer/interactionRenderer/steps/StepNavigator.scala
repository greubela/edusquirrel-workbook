package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.player.PlayerMove

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{StepPlayer, UiIcon}
import org.scalajs.dom.KeyboardEvent

/**
  * The bar of a [[StepPlayer]] over the steps of one execution: step 0 is the initial state, step k the state after k
  * operations. Arrow keys, Home and End work while the controls have focus. It mounts the player.
  */
final class StepNavigator(player: StepPlayer, label: LanguageMapContentId => Signal[String]) {
  private def playButton: Element = {
    val key = player.playing.map(if _ then InteractionEditorLabel.StepNavigator("Pause") else InteractionEditorLabel.StepNavigator("Play"))
    val name = key.flatMapSwitch(label)
    button(typ := "button", cls := "step-navigator__button step-navigator__play", title <-- name, aria.label <-- name,
      aria.pressed <-- player.playing.map(_.toString),
      child <-- player.playing.map(if _ then UiIcon.Pause.element else UiIcon.Run.element),
      disabled <-- player.last.map(_ == 0),
      onClick.mapToUnit --> player.toggle)
  }

  private def control(key: LanguageMapContentId, icon: UiIcon, move: PlayerMove, leadsNowhere: Signal[Boolean]): Element =
    button(typ := "button", cls := "step-navigator__button", title <-- label(key), aria.label <-- label(key),
      icon.element,
      disabled <-- leadsNowhere,
      onClick.mapTo(move) --> player.move)

  def element: Element = {
    val position = player.position.combineWith(player.last, label(InteractionEditorLabel.StepNavigator("Position"))).map { (current, count, template) =>
      template.filledIn(Seq(current.toString, count.toString))
    }
    div(cls := "step-navigator", role := "group", aria.label <-- label(InteractionEditorLabel.StepNavigator("Navigation")),
      player.binder,
      onKeyDown --> { (event: KeyboardEvent) =>
        StepNavigator.moveOf(event.key).foreach { move => event.preventDefault(); player.move.onNext(move) }
      },
      playButton,
      control(InteractionEditorLabel.StepNavigator("First"), UiIcon.StepFirst, PlayerMove.First, player.atStart),
      control(InteractionEditorLabel.StepNavigator("Previous"), UiIcon.StepPrevious, PlayerMove.Previous, player.atStart),
      input(typ := "range", cls := "step-navigator__range", minAttr := "0",
        maxAttr <-- player.last.map(_.toString), value <-- player.position.map(_.toString), aria.label <-- position,
        onInput.mapToValue.map(value => PlayerMove.To(value.toIntOption.getOrElse(0))) --> player.move),
      control(InteractionEditorLabel.StepNavigator("Next"), UiIcon.StepNext, PlayerMove.Next, player.atEnd),
      control(InteractionEditorLabel.StepNavigator("Last"), UiIcon.StepLast, PlayerMove.Last, player.atEnd),
      // Compact visually; the range's label carries the full "step k of n" wording.
      span(cls := "step-navigator__position", aria.hidden := true,
        child.text <-- player.position.combineWith(player.last).map((current, count) => s"$current / $count")))
  }
}

object StepNavigator {
  private def moveOf(key: String): Option[PlayerMove] = key match {
    case "ArrowLeft" => Some(PlayerMove.Previous)
    case "ArrowRight" => Some(PlayerMove.Next)
    case "Home" => Some(PlayerMove.First)
    case "End" => Some(PlayerMove.Last)
    case _ => None
  }
}
