package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.Loadable
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.vm.execution.{ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.ExecutionOutcome
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.ExecutionContext

/**
  * Replays the list operations of `run`, the sort function called with `example`, one recorded `ListCommand` per step,
  * as bars; two changes that exchange two values are one swap. By default only changes (set, swap) are steps; reads can
  * be included. Highlighted bars show the positions the current step read or changed. The call is a preview run of the
  * answer ([[PreviewRuns]]), started once the answer has rested.
  */
final class SortStepPanel(state: Signal[ProgrammingState], run: ProgramRunRequest, example: Seq[Int], runs: PreviewRuns,
    text: LanguageMapContentId => Signal[String]) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private val showReads = Var(false)

  private val executions: Signal[Loadable[ProgramRunRecord]] =
    runs.rendering(state, run).result.map(_.flatMap(PreviewRuns.outcome))

  private val replay: Signal[SortStepPanel.Replay] = executions.combineWith(showReads.signal).map { (execution, reads) =>
    SortStepPanel.Replay(example.toVector, execution.toOption.fold(Nil)(run => ListCommand.withSwaps(example, run.observations.listCommands)), reads)
  }.distinct

  private val navigator = new StepNavigator(replay.map(_.steps.size), text)

  private def bars(replay: SortStepPanel.Replay, step: Int): Element = {
    val values = replay.listAt(step)
    val (reads, changed) = replay.highlights(step)
    val low = (values :+ 0).min
    val range = ((values :+ 0).max - low).max(1)
    val sortedAtEnd = step == replay.steps.size && values == values.sorted
    ol(cls := s"sort-steps step-panel__frame${if sortedAtEnd then " step-panel__frame--correct" else ""}", aria.label <-- text(InteractionEditorLabel.ProgramData("List")),
      values.zipWithIndex.map { (value, index) =>
        val emphasis = if changed(index) then " sort-bar--changed" else if reads(index) then " sort-bar--read" else ""
        li(cls := s"sort-bar$emphasis",
          div(cls := "sort-bar__column", div(cls := "sort-bar__fill",
            styleAttr := s"--sort-bar-height: ${math.round(8 + 92.0 * (value - low) / range)}%")),
          span(cls := "sort-bar__value", value.toString),
          span(cls := "sort-bar__index", index.toString))
      })
  }

  private def caption(replay: SortStepPanel.Replay, step: Int): (LanguageMapContentId, Seq[String]) =
    if step == 0 then InteractionEditorLabel.SortSteps("Start") -> Nil
    else {
      val (key, values) = replay.steps(step - 1) match {
        case ListCommand.Get(index, value) => (InteractionEditorLabel.SortSteps("Get"), Seq(index, value))
        case ListCommand.Set(index, value) => (InteractionEditorLabel.SortSteps("Set"), Seq(index, value))
        case ListCommand.Swap(first, second) => (InteractionEditorLabel.SortSteps("Swap"), Seq(first, second))
        case ListCommand.Length(length) => (InteractionEditorLabel.SortSteps("Length"), Seq(length))
      }
      key -> values.map(_.toString)
    }

  override def getDomElement(): Element = div(cls := "step-panel sort-step-panel",
    child <-- replay.combineWith(navigator.step).map(bars),
    navigator.element,
    p(cls := "step-panel__caption", aria.live := "polite", child.text <-- LabelSelection.formatted(replay.combineWith(navigator.step),
      Seq(InteractionEditorLabel.SortSteps("Start"), InteractionEditorLabel.SortSteps("Get"), InteractionEditorLabel.SortSteps("Set"), InteractionEditorLabel.SortSteps("Swap"), InteractionEditorLabel.SortSteps("Length")), text)((replay, step) => Some(caption(replay, step)))),
    div(cls := "step-panel__footer",
      label(cls := "step-panel__toggle",
        input(typ := "checkbox", checked <-- showReads.signal, onChange.mapToChecked --> showReads.writer),
        span(child.text <-- text(InteractionEditorLabel.SortSteps("ShowReads")))),
      span(cls := "step-panel__stats", child.text <-- replay.combineWith(text(InteractionEditorLabel.SortSteps("Stats"))).map { (value, template) =>
        template.filledIn(Seq(value.count(_.isInstanceOf[ListCommand.Swap]).toString, value.count(_.isInstanceOf[ListCommand.Set]).toString, value.count(command => command.isInstanceOf[ListCommand.Get]).toString))
      })),
    child.maybe <-- executions.map {
      case failed: Loadable.Failed => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.ProgramData("Unavailable"), failed.message, text)))
      case Loadable.Ready(execution) => execution.outcome match {
        case ExecutionOutcome.Failed(message) => Some(p(cls := "step-panel__problem", child.text <-- PreviewRuns.problem(InteractionEditorLabel.ProgramData("Failed"), message, text)))
        case ExecutionOutcome.LimitExceeded => Some(p(cls := "step-panel__problem", child.text <-- text(InteractionEditorLabel.ProgramData("Limit"))))
        case _ => None
      }
      case Loadable.Pending => None
    })
}

object SortStepPanel {
  /** The list before and after every recorded command; `steps` are the commands shown as steps. */
  final case class Replay(initial: Vector[Int], commands: List[ListCommand], includeReads: Boolean) {
    private val lists: Vector[Vector[Int]] = commands.scanLeft(initial) { (list, command) =>
      command match {
        case ListCommand.Set(index, value) => list.updated(index, value)
        case ListCommand.Swap(first, second) => list.updated(first, list(second)).updated(second, list(first))
        case _ => list
      }
    }.toVector
    private val shown: Vector[Int] = commands.indices.filter(index => includeReads || (commands(index) match {
      case _: ListCommand.Set | _: ListCommand.Swap => true
      case _ => false
    })).toVector

    val steps: Vector[ListCommand] = shown.map(commands(_))

    def count(predicate: ListCommand => Boolean): Int = commands.count(predicate)

    /** The list after `step` shown steps; the last step shows the final list. */
    def listAt(step: Int): Vector[Int] = if step == 0 then initial else lists(shown(step - 1) + 1)

    /** Positions read and positions changed by the shown step. */
    def highlights(step: Int): (Set[Int], Set[Int]) =
      if step == 0 then (Set.empty, Set.empty)
      else steps(step - 1) match {
        case ListCommand.Get(index, _) => (Set(index), Set.empty)
        case ListCommand.Set(index, _) => (Set.empty, Set(index))
        case ListCommand.Swap(first, second) => (Set.empty, Set(first, second))
        case ListCommand.Length(_) => (Set.empty, Set.empty)
      }
  }
}
