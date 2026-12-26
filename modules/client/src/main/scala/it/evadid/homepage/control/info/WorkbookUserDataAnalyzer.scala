package it.evadid.homepage.control.info

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.model.InteractionInfo

import it.evadid.homepage.control.model.*
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.logging.Logger

object WorkbookUserDataAnalyzer {


}

case class WorkbookUserDataAnalyzer() {

  /** Downloads the session once every answer is loaded ([[it.evadid.workbook.control.InteractionSync.loadEverything]]). */
  def downloadAllData(fullInfo: FullInfo): Unit =
    fullInfo.interactions.sync.loadEverything().foreach(_ => downloadAllData(fullInfo.loggerSystemInfo.contentControlLogger,
      fullInfo.contentControl.downloadToDisc, fullInfo.homepageInfoNow(), fullInfo.interactions.info))(using scala.concurrent.ExecutionContext.global)

  def downloadAllData(logger: Logger, downloadToDisc: DownloadTo, homepageInfo: HomepageInfo, answers: InteractionInfo): Unit = {
    logger.logInfo("WorkbookUserDataAnalyzer: now downloading all session data!")
    val dataOp = homepageInfo.toSessionData(answers)
    if (dataOp.nonEmpty) {
      val data = dataOp.get
      downloadToDisc.downloadFile(data.fileName, JsonText.write(data))
    }
  }

  /*
    private def upload(file: FileDescription): Unit = {
      logger.logInfo(s"WorkbookUserDataAnalyzer: Trying to load prior session data based on file ${file.asUrlString}!")
      file.loadData().foreach(loadedFile => {
        val str = loadedFile.fileDataAsUtf8String
        val data: SessionData = JsonText.read(str)

        tryToLoad(data)
      })(using ExecutionContext.global)
    }
  */

}
