package it.evadid.homepage.webElements.download


import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.time.InfoUtil
import it.evadid.vm.conversion.{LanguageProfile, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.{Messages, PipelineResult}
import it.evadid.vm.conversion.project.ProgrammingProjectFormat
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.browser.DownloadToDisc

import java.time.Instant

/**
  * Saves programs from the editors in a form the student can open elsewhere, written by the Layer 0 API
  * ([[ProgrammingStateConverter.downloaded]]) in the language's format ([[LanguageProfile.download]]). The download is injectable so the flow can be tested without a real download.
  */
object ProjectDownload {
  /** The project format of a download in `language` named `title`, if `language` has one. */
  def format(language: ProgrammingLanguage, title: String): Option[ProgrammingProjectFormat] =
    LanguageProfile.of(language).flatMap(_.download(title))

  def supports(language: ProgrammingLanguage): Boolean = format(language, "").isDefined

  /** Writes `state` in the format of `language` and saves it as `title` with the format's extension, an archive's
    * entries modified `now`. Right is the saved file's name; Left why nothing was saved: the failed step's message
    * (a [[it.evadid.vm.conversion.project.ProjectError]] fails the packing step).
    */
  def download(state: ProgrammingState, language: ProgrammingLanguage, title: String,
      downloader: DownloadTo = DownloadToDisc.instance, now: () => Instant = () => Instant.now()): Either[MessageText, String] =
    format(language, title).toRight(Messages("DownloadUnsupported", Messages.code(language.name)))
      .flatMap { format =>
        ProgrammingStateConverter.downloaded(state, language, format, now()) match {
          case PipelineResult.Succeeded(bytes, _) =>
            val fileName = s"${InfoUtil.fileNameSafe(title)}.${format.fileExtension}"
            downloader.downloadFile(fileName, bytes, format.mediaType)
            Right(fileName)
          case failed: PipelineResult.Failed => Left(failed.error.message)
        }
      }
}
