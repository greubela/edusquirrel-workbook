package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.homepage.webElements.basic.UiIcon
import com.raquo.laminar.api.L.Var
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.CompareShapePreview
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{EditorWithSidePanel, ProgrammingExerciseLine}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingExerciseFullJava
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance

/** A Java-only exercise: the shared programming line; beside the editor, the program's data and the comparison with
  * a target drawing, where the exercise has them.
  */
case object HtmlProgrammingExerciseFullJavaRenderer extends LineBasedRenderingFactory[ProgrammingExerciseFullJava] {
  private val config = EvaEditorConfig(enabledLanguages = List(AppLanguage.Java))

  private def sideCards(fullInfo: FullInfo, element: ProgrammingExerciseFullJava, answer: Var[ProgrammingState]): Seq[ElementCard] =
    element.dataView.toSeq.map { view =>
      ElementCard(fullInfo, InteractionEditorLabel.ProgramData("Title"),
        new ProgramDataPreview(answer, view, id => fullInfo.signals.textSignal(id)).getDomElement(), icon = Some(UiIcon.Data))
    } ++ element.gradingElements.collect { case grader: RecreateShapeGrader =>
      ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("GradingPanel"),
        CompareShapePreview(fullInfo, answer.signal, grader.desiredResult, grader.comparisonPolicy, element.environment).getDomElement(),
        icon = Some(UiIcon.Compare))
    }

  private[homepage] def editor(fullInfo: FullInfo, element: ProgrammingExerciseFullJava, answer: Var[ProgrammingState]): EditorWithSidePanel =
    ProgrammingExerciseLine.editor(fullInfo, element, answer, config, element.instructionText, sideCards(fullInfo, element, answer))

  override protected def createRendering(fullInfo: FullInfo, element: ProgrammingExerciseFullJava): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    ProgrammingExerciseLine(fullInfo, element, answer, config, element.instructionText,
      sideCards = () => sideCards(fullInfo, element, answer))
  }
}
