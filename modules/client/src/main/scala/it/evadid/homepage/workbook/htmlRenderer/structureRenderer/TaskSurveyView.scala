package it.evadid.homepage.workbook.htmlRenderer.structureRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookLabel}

/** The study mode's questions at the foot of a task's box ([[it.evadid.workbook.elements.structure.TaskSurvey]]), there
  * while the user has the study mode on.
  */
private[structureRenderer] object TaskSurveyView {
  def apply(fullInfo: FullInfo, task: WorkbookElement): Modifier[HtmlElement] = {
    val survey = fullInfo.signals.workbook.map(_.flatMap(_.loadedWorkbook.taskSurveys.get(task.elementId)))
    child.maybe <-- survey.combineWith(fullInfo.signals.studyMode).map((survey, on) => survey.filter(_ => on)).distinct.map(_.map(shown =>
      sectionTag(cls := "task-survey",
        h3(cls := "task-survey__title", child.text <-- fullInfo.signals.textSignal(WorkbookLabel.StudyMode("Title"))),
        shown.elements.map(HtmlRenderFactory.render(fullInfo, _).getDomElement()))))
  }
}
