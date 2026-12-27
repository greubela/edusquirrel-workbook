package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.download.ProjectDownload
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.reports.GradedPart

/** A [[SketchDownload]]: a button enabled once the part it names is solved, which saves the sketch as `.ino` (the
  * learner's own program as Arduino C, or the reference sketch).
  */
object HtmlSketchDownloadRenderer extends LineBasedRenderingFactory[SketchDownload] {
  override protected def createRendering(fullInfo: FullInfo, download: SketchDownload): AtomarLineRendering = {
    val part = fullInfo.signals.workbook.map(_.flatMap(_.loadedWorkbook.partEnabling(download)))
    val solved = part.flatMapSwitch {
      case Some(found) => fullInfo.reporters.gradingFor(found).summary.map(_.status.isCorrect)
      case None => Val(false)
    }

    def sketch(found: Option[GradedPart[? <: InteractionFormat]]): Option[ProgrammingState] = download.source match {
      case SketchDownload.Source.Reference(text, _) => Some(ProgrammingState.fromRaw(text, ArduinoC))
      case SketchDownload.Source.OwnProgram(_) => found.map(_.element).collect {
        case stage: ProgrammingExerciseStage => fullInfo.interactions.currentValue(stage.exercise)
      }
    }

    val dom = div(cls := "download-btn-wrapper",
      button(cls := "btn-primary",
        disabled <-- solved.map(!_),
        text <-- fullInfo.signals.textSignal(download.label),
        onClick.compose(_.sample(part)) --> { found =>
          sketch(found).foreach(state => ProjectDownload.download(state, ArduinoC, InfoUtil.downloadName(download.name)))
        }))

    AtomarLineRendering.basicLine(fullInfo, download, dom, "sketch-download")
  }
}
