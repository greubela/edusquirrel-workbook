package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

object HtmlTurtleStitchRendererHelper {
  private val logger = ConsoleLogger("HtmlTurtleStitchRendererHelper")

  /*
  * Reusable Card Elements
   */
  def renderDownloadButton(fullInfo: FullInfo, label: LanguageMapContentId, projectRelativeToResources: String): Element = {
    val projectFromFile: file.FileDescription = fullInfo.contentControl.fileFactory.relativeToTechnicalResources(projectRelativeToResources)
    val desiredFilename: String = InfoUtil.downloadName("TurtleStitch " + projectFromFile.structure.filenameWithoutExtension) + projectFromFile.structure.extensionWithPointOrEmpty
    HtmlButtonElement.withTextLabel(fullInfo, label, event =>
      projectFromFile.loadData().onComplete {
        case Success(projectData) => fullInfo.contentControl.downloadToDisc.downloadFile(desiredFilename, projectData.data)
        case Failure(err) => logger.logExceptionWarn(s"download of $desiredFilename skipped", err)
      }(using ExecutionContext.global)).getDomElement()
  }
}
