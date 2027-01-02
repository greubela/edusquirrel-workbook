package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.download.ProjectDownloadButton
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage

/** A [[SketchDownload]]: a button enabled once the part it names is solved, which saves the sketch as `.ino` (the
  * learner's own program as Arduino C, or the reference sketch). A program runs up to a syntax error, so a stage can be
  * solved with one in it; why such a sketch is not saved stands beside the button.
  */
object HtmlSketchDownloadRenderer extends LineBasedRenderingFactory[SketchDownload] {
  override protected def createRendering(fullInfo: FullInfo, download: SketchDownload): AtomarLineRendering = {
    val part = fullInfo.signals.workbook.map(_.flatMap(_.loadedWorkbook.partEnabling(download)))
    val solved = part.flatMapSwitch {
      case Some(found) => fullInfo.reporters.gradingFor(found).summary.map(_.status.passed)
      case None => Val(false)
    }

    val sketch: Signal[Option[ProgrammingState]] = download.source match {
      case SketchDownload.Source.Reference(text, _) => Val(Some(ProgrammingState.fromRaw(text, ArduinoC)))
      case SketchDownload.Source.OwnProgram(_) => part.flatMapSwitch(_.map(_.element) match {
        case Some(stage: ProgrammingExerciseStage) => fullInfo.interactions.answerSignal(stage.exercise).map(Some(_))
        case _ => Val(None)
      })
    }
    val failure = Var(Option.empty[MessageText])

    val dom = div(cls := "download-btn-wrapper",
      sketch.changes --> (_ => failure.set(None)),
      button(cls := "btn-primary",
        disabled <-- solved.map(!_),
        text <-- fullInfo.signals.textSignal(download.label),
        onClick.compose(_.sample(sketch)) --> (current => failure.set(current.flatMap(ProjectDownloadButton.save(_, ArduinoC, download.name))))),
      ProjectDownloadButton.failureNote(failure.signal, fullInfo.signals.messages))

    AtomarLineRendering.basicLine(fullInfo, download, dom, "sketch-download")
  }
}
