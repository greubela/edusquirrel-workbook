package it.evadid.homepage.webElements.download


import it.evadid.vm.execution.ModuleInputs
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.time.InfoUtil
import it.evadid.vm.conversion.ProgramDownload
import it.evadid.vm.conversion.layer.{Messages, PipelineResult}
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.browser.DownloadToDisc

import java.time.Instant

/**
  * Saves programs from the editors in a form the student can open elsewhere ([[ProgramDownload]]). The download is injectable so the flow can be tested without a real download.
  */
object ProjectDownload {
  /** Saves `state` in the format of `language` reading `inputs`, as `title` with the format's extension, an archive's
    * entries modified `now`. Right is the saved file's name; Left why nothing was saved: the failed step's message (a
    * [[it.evadid.vm.conversion.project.ProjectError]] fails the packing step).
    */
  def download(state: ProgrammingState, language: ProgrammingLanguage, title: String,
      downloader: DownloadTo = DownloadToDisc.instance, now: () => Instant = () => Instant.now(), inputs: ModuleInputs = ModuleInputs.none): Either[MessageText, String] =
    save(ProgramDownload.file(state, language, title, now(), inputs), language, title, downloader)

  /** Saves `file`, a program in `language`, as `title`, as [[download]] does. */
  def save(file: Option[PipelineResult[ProgramDownload.File]], language: ProgrammingLanguage, title: String,
      downloader: DownloadTo = DownloadToDisc.instance): Either[MessageText, String] =
    file.toRight(Messages("DownloadUnsupported", Messages.code(language.name))).flatMap {
      case PipelineResult.Succeeded(file, _) =>
        val fileName = s"${InfoUtil.fileNameSafe(title)}.${file.format.fileExtension}"
        downloader.downloadFile(fileName, file.bytes, file.format.mediaType)
        Right(fileName)
      case failed: PipelineResult.Failed => Left(failed.error.message)
    }
}
