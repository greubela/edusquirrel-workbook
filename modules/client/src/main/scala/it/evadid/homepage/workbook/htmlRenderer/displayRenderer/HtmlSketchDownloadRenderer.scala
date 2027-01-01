package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.AvailabilityMarks
import it.evadid.homepage.webElements.download.ProjectDownload
import it.evadid.homepage.webElements.editor.code.eva.{EvaConversionTexts, EvaProjectControls}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.vm.conversion.ProgramDownload
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage

import java.time.Instant

/** A [[SketchDownload]]: a button enabled once the part it names is solved, which saves the sketch as `.ino` (the
  * learner's own program as Arduino C, marked with what downloading it changes like every program's download, or the
  * reference sketch as its author typed it).
  */
object HtmlSketchDownloadRenderer extends LineBasedRenderingFactory[SketchDownload] {
  override protected def createRendering(fullInfo: FullInfo, download: SketchDownload): AtomarLineRendering = {
    val part = fullInfo.signals.workbook.map(_.flatMap(_.loadedWorkbook.partEnabling(download)))
    val solved = part.flatMapSwitch {
      case Some(found) => fullInfo.reporters.gradingFor(found).summary.map(_.status.passed)
      case None => Val(false)
    }

    def title = InfoUtil.downloadName(download.name)

    def save(content: Modifier[HtmlElement]*): Element = button(cls := "btn-primary", disabled <-- solved.map(!_),
      span(child.text <-- fullInfo.signals.textSignal(download.label)), content)

    def ownProgram(answer: Signal[ProgrammingState]): Element = {
      val availability = EvaProjectControls.downloadable(answer, Seq(ArduinoC),
        EvaConversionTexts.fromContent(fullInfo.signals.textSignal, fullInfo.signals.messages))(ArduinoC)
      save(aria.disabled <-- availability.map(_.disabled), AvailabilityMarks(s"sketch-${download.elementId}", availability),
        onClick.compose(_.sample(answer)) --> (program => ProjectDownload.download(program, ArduinoC, title)))
    }

    val dom = div(cls := "download-btn-wrapper", download.source match {
      case SketchDownload.Source.Reference(sketch, _) => save(onClick --> { _ =>
        val reference = ProgrammingStateTextBased.single(ArduinoC, sketch, Set.empty)
        ProjectDownload.save(ProgramDownload.asTyped(reference, ArduinoC, download.name, Instant.now()), ArduinoC, title)
      })
      case SketchDownload.Source.OwnProgram(_) => child.maybe <-- part.map(_.map(_.element).collect {
        case stage: ProgrammingExerciseStage => ownProgram(fullInfo.interactions.answerSignal(stage.exercise))
      })
    })

    AtomarLineRendering.basicLine(fullInfo, download, dom, "sketch-download")
  }
}
