package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.compression


import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.compression.{CompressionEditor, CompressionActivitiesEditor, CompressionExperimentView}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{CompressionExperimentInteractionFormat, State}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskEditorShell
import it.evadid.workbook.interactions.compression.*

/** Where an experiment is worked on: written answers and most experiments in the line;
  * the run-length and image-block experiments in the line and, with more room, in the fullscreen editor; the storage
  * simulators only in the fullscreen editor, behind a card. Line and fullscreen are one view ([[CompressionEditor]])
  * built anew for each place, on the same answer.
  */
case object CompressionExperimentRenderer extends AnswerView.Factory[CompressionExperimentInteractionFormat.type, CompressionExperimentInteraction] {
  override def answerView(fullInfo: FullInfo, e: CompressionExperimentInteraction, answer: AnswerBinding[State[CompressionExperimentInteractionFormat.type]]): AnswerView = {
    val state = answer.answer

    def editor(): CompressionEditor = CompressionEditor(fullInfo, state, e.initial, answer.reset)

    e.initial match {
      case _: WrittenAnswer | _: EthicalReflection | _: PreviousAnswer =>
        AnswerView.Inline(CompressionActivitiesEditor(fullInfo, state, e.initial).getDomElement(), "compression-inline")
      case _: FileSimulation =>
        AnswerView.Card(e.title,
          AnswerView.Preview.Shown(div(cls := "compression-preview", p(role := "status", text <-- CompressionExperimentView.summary(fullInfo, state.signal)),
            child.maybe <-- state.signal.map {
              case files: FileSimulation => Some(CompressionActivitiesEditor.treemap(fullInfo, state, files, editable = false))
              case _ => None
            })),
          () => editor())
      case _: RunLengthText | _: ImageBlocks =>
        AnswerView.Inline(div(editor().getDomElement(),
          AtomarLineRendering.editorActions(fullInfo, e, () => TaskEditorShell.of(fullInfo, e, editor()))), "compression-inline")
      case _ =>
        AnswerView.Inline(editor().getDomElement(), "compression-inline")
    }
  }
}
