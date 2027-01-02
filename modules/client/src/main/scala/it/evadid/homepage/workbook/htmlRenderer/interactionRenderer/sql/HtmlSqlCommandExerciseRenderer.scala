package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sql

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.sql.SqlEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{SqlCommandExerciseFormat, State}
import it.evadid.workbook.interactions.sql.SqlCommandExercise
import it.evadid.workbook.abstractions.InteractionEditorLabel

case object HtmlSqlCommandExerciseRenderer extends AnswerView.Factory[SqlCommandExerciseFormat.type, SqlCommandExercise] {
  override def answerView(fullInfo: FullInfo, exercise: SqlCommandExercise, answer: AnswerBinding[State[SqlCommandExerciseFormat.type]]): AnswerView = {
    val state = answer.answer
    AnswerView.Card(InteractionEditorLabel.SqlEditor("Title"), AnswerView.Preview.Shown(pre(child.text <-- state.signal)),
      () => SqlEditor(state, exercise.databaseConfig, fullInfo.backendExecutor, fullInfo.signals.textSignal(InteractionEditorLabel.EvaEditor("Loading")),
        fullInfo.signals.flowchartShown))
  }
}
