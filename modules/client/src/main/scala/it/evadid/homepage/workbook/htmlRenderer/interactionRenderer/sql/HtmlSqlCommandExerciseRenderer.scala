package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sql

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.sql.SqlEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.sql.SqlCommandExercise
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.abstractions.InteractionEditorLabel

case object HtmlSqlCommandExerciseRenderer extends LineBasedRenderingFactory[SqlCommandExercise] {
  override protected def createRendering(fullInfo: FullInfo, exercise: SqlCommandExercise): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(exercise, UpdateImportance.MAJOR)
    AtomarLineRendering.basicLine(fullInfo, exercise, div(
      button(typ := "button", "Open SQL editor", onClick --> (_ =>
        fullInfo.displayControl.setFullscreen(SqlEditor(state, exercise.databaseConfig, fullInfo.backendExecutor,
          fullInfo.signals.textSignal(InteractionEditorLabel.EvaEditor("Loading")))))),
      pre(child.text <-- state.signal)
    ))
  }
}
