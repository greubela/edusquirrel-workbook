package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.clustering.{ClusterExamples, ClusterLabEditor, ClusterPlot}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{ClusteringInteractionFormat, State}
import it.evadid.workbook.content.ClusterLabMode
import it.evadid.workbook.interactions.clustering.{ClusterData, ClusteringAnswer, ClusteringInteraction}

/** A clustering: its plot as the preview, with the button opening the cluster lab beside the task, in full screen. */
case object ClusteringRenderer extends AnswerView.Factory[ClusteringInteractionFormat.type, ClusteringInteraction] {
  override def answerView(fullInfo: FullInfo, e: ClusteringInteraction, answer: AnswerBinding[State[ClusteringInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val data = state.signal.map(_.dataset).distinct.flatMapSwitch(ClusterExamples.data).map(_.getOrElse(ClusterData.empty))
    val preview = div(cls := "cluster-lab-preview",
      ClusterPlot(data, state.signal.map(_.centers), state.signal.map(_.distance), colored = true, Val(false), None),
      p(role := "status", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("Summary"),
        data.combineWith(state.signal).map((d, a) => Seq(d.points.size.toString, a.centers.size.toString)))))
    AnswerView.Card(InteractionEditorLabel.ClusterLab("Preview"), preview, () => editor(fullInfo, answer, None))
  }

  /** The cluster lab on `answer`, in the workbook's full screen and on its own page; `mode` shows only one of its modes. */
  def editor(fullInfo: FullInfo, answer: AnswerBinding[ClusteringAnswer], mode: Option[ClusterLabMode]): ClusterLabEditor =
    ClusterLabEditor(fullInfo, answer.answer, answer.reset, mode)
}
