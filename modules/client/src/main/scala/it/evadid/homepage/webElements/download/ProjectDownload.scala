package it.evadid.homepage.webElements.download


import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.time.InfoUtil
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{Messages, PipelineResult}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.browser.DownloadToDisc

import java.time.Instant

/**
  * Saves programs from the editors in a form the student can open elsewhere, written by the Layer 0 API
  * ([[ProgrammingStateConverter.toBytes]]): a BlueJ project for Java, the program's file for Python and Snap, the shared
  * tree's JSON for Eva. The download is injectable so the flow can be tested without a real download.
  */
object ProjectDownload {
  /** The project format of a download in `language` named `title`, if `language` has one. */
  def format(language: ProgrammingLanguage, title: String): Option[ProgrammingProjectFormat] = {
    def file(kind: SourceKind) = ProgrammingProjectFormat.SingleFile(ModuleFormat(kind, ModuleEncoding.Source))

    language match {
      case Java => Some(ProgrammingProjectFormat.BlueJ(title))
      case Python => Some(file(SourceKind.PythonModule))
      case SnapLanguage => Some(file(SourceKind.SnapProject))
      case EvaLanguage => Some(file(SourceKind.EvaExpression))
      case ArduinoC => Some(file(SourceKind.ArduinoSketch))
      case _ => None
    }
  }

  def supports(language: ProgrammingLanguage): Boolean = format(language, "").isDefined

  private val mimeTypes = Map("zip" -> "application/zip", Python.fileEnding -> "text/x-python", SnapLanguage.fileEnding -> "application/xml",
    EvaLanguage.fileEnding -> "application/json", ArduinoC.fileEnding -> "text/x-arduino")

  /** Writes `state` in the format of `language` and saves it as `title` with the format's extension, an archive's
    * entries modified `now`. Right is the saved file's name; Left why nothing was saved: the failed step's message
    * (a [[it.evadid.vm.conversion.project.ProjectError]] fails the packing step).
    */
  def download(state: ProgrammingState, language: ProgrammingLanguage, title: String,
      downloader: DownloadTo = DownloadToDisc.instance, now: () => Instant = () => Instant.now()): Either[MessageText, String] =
    format(language, title).toRight(Messages("DownloadUnsupported", Messages.code(language.name)))
      .flatMap { format =>
        ProgrammingStateConverter.toBytes(state, format, modified = now()) match {
          case PipelineResult.Succeeded(bytes, _) =>
            val fileName = s"${InfoUtil.fileNameSafe(title)}.${format.fileExtension}"
            downloader.downloadFile(fileName, bytes, mimeTypes.getOrElse(format.fileExtension, "text/plain"))
            Right(fileName)
          case failed: PipelineResult.Failed => Left(failed.error.message)
        }
      }
}
