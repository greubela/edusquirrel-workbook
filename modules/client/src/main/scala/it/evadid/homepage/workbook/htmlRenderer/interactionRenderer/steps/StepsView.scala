package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.LatestResult
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{LatestResultStatus, StepPlayer}
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentView
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.elements.StepSequence

/** Shows `steps`, which the `latest` run of a program leads to, one at a time: the step's content, the shared bar
  * ([[StepNavigator]]) and its caption. They open at the start, or `atEnd` at the last step. While the run is computed or
  * cannot start, the earlier one stays, marked as outdated; why a run is incomplete stands below, worded as `failed` and
  * `limit` say ([[PreviewRuns.incomplete]]). `options` is what the
  * steps' source lets the person choose. Whether the run is right is for a test to say, not for its steps.
  */
final class StepsView(fullInfo: FullInfo, latest: Signal[LatestResult[?, ProgramRunRecord]], steps: Signal[StepSequence], status: LatestResultStatus.Labels,
    atEnd: Boolean = false, options: Option[Element] = None,
    failed: LanguageMapContentId = InteractionEditorLabel.ProgramData("Failed"), limit: LanguageMapContentId = InteractionEditorLabel.ProgramData("Limit")) extends HtmlAppElement {
  private val shown = latest.map(Some(_))

  // Another run with the same steps keeps the position.
  private val sequence = steps.distinct

  private val player = StepPlayer.keepingPosition(sequence.map(_.last), atEnd = atEnd)

  private val current: Signal[(StepSequence, Int)] = sequence.combineWith(player.position)

  override def getDomElement(): Element = div(cls := "step-panel",
    LatestResultStatus.line(shown, status),
    div(LatestResultStatus.dimmed(shown), child <-- current.map(_.contentAt(_)).distinct.map(WorkbookContentView.step(fullInfo, _))),
    StepNavigator(player, id => fullInfo.signals.textSignal(id)).element,
    p(cls := "step-panel__caption", aria.live := "polite",
      child.text <-- current.combineWith(status.messages).map((sequence, position, message) => message(sequence.captionAt(position)))),
    options,
    PreviewRuns.problemLine(latest, id => fullInfo.signals.textSignal(id), failed, limit))
}
