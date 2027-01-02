package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.AvailabilityMarks
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.download.ProjectDownloadButton
import it.evadid.homepage.webElements.editor.code.eva.{EvaConversionTexts, EvaProjectControls}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage

/** A [[SketchDownload]]: a button enabled once the part it names is solved, which saves the sketch as `.ino` (the
  * learner's own program as Arduino C, marked with what downloading it changes like every program's download, or the
  * reference sketch); why nothing was saved stands beside the button.
  */
object HtmlSketchDownloadRenderer extends LineBasedRenderingFactory[SketchDownload] {
  override protected def createRendering(fullInfo: FullInfo, download: SketchDownload): AtomarLineRendering = {
    val part = fullInfo.signals.workbook.map(_.flatMap(_.loadedWorkbook.partEnabling(download)))
    val solved = part.flatMapSwitch {
      case Some(found) => fullInfo.reporters.gradingFor(found).summary.map(_.status.passed)
      case None => Val(false)
    }

    val failure = Var(Option.empty[MessageText])

    def save(program: Signal[ProgrammingState], availability: Signal[Availability] = Val(Availability.Available)): Element =
      button(cls := "btn-primary", aria.label <-- fullInfo.signals.textSignal(download.label), disabled <-- solved.map(!_), aria.disabled <-- availability.map(_.disabled),
        program.changes --> (_ => failure.set(None)),
        onClick.compose(_.sample(program, availability).filterNot(_._2.disabled)) --> ((current, _) =>
          failure.set(ProjectDownloadButton.save(current, ArduinoC, download.name))),
        span(child.text <-- fullInfo.signals.textSignal(download.label)), AvailabilityMarks(s"sketch-${download.elementId}", availability))

    def ownProgram(answer: Signal[ProgrammingState]): Element =
      save(answer, EvaProjectControls.downloadable(answer, Seq(ArduinoC),
        EvaConversionTexts.fromContent(fullInfo.signals.textSignal, fullInfo.signals.messages))(ArduinoC))

    val dom = div(cls := "download-btn-wrapper", download.source match {
      case SketchDownload.Source.Reference(sketch, _) => save(Val(ProgrammingStateTextBased.single(ArduinoC, sketch, Set.empty)))
      case SketchDownload.Source.OwnProgram(_) => child.maybe <-- part.map(_.map(_.element).collect {
        case stage: ProgrammingExerciseStage => ownProgram(fullInfo.interactions.answerSignal(stage.exercise))
      })
    }, ProjectDownloadButton.failureNote(failure.signal, fullInfo.signals.messages))

    AtomarLineRendering.basicLine(fullInfo, download, dom, "sketch-download")
  }
}
