package it.evadid.workbook.session

import it.evadid.workbook.abstractions.{ElementId, WorkbookId}

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.session.user.{User, UserConfig}
import it.evadid.core.util.time.InfoUtil
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.sync.SyncContext
import it.evadid.workbook.sync.model.InteractionHistoryJson
import upickle.default.*

import java.time.Instant
import scala.util.{Failure, Try}
import it.evadid.workbook.interactions.programming.GdpDeployedData

/** A learner's saved session: identity, public configuration, workbook definition and format-coded histories. */
case class SessionData(
    timestampStorage: Instant,
    knownUsageData: Map[SyncContext, InteractionHistoryJson],
    userInfo: User,
    userConfig: Option[UserConfig],
    workbookInfo: AllWorkbookInfo) derives ReadWriter {
  /** The workbook to continue: the open one when it is this session's workbook, else the copy stored in the file. */
  def workbookToContinue(open: Option[AllWorkbookInfo]): AllWorkbookInfo =
    open.filter(_.loadedWorkbook.workbookId == workbookInfo.loadedWorkbook.workbookId).getOrElse(workbookInfo)

  /** Sessions leave the browser only without destination credentials. */
  def withoutCredentials: SessionData = copy(userConfig = userConfig.map(_.withoutCredentials))

  /** Download name; workbook ids may contain path separators. */
  def fileName: String =
    InfoUtil.downloadName(s"eva ${userInfo.id} ${workbookInfo.loadedWorkbook.elementId}", timestampStorage) + ".eva"
}

object SessionData {
  /** A session file's `text`: the current format, else a file whose stored workbook definition does not read (the
    * version deployed for the GdP course wrote it, or it holds an element type the registry does not know), continued in the current
    * definition of its workbook (`workbook`, by its id; [[it.evadid.workbook.interactions.programming.GdpDeployedData.session]]).
    * upickle reads a JSON `null` as a null reference: a file with one where a part is expected is not readable, so that
    * no null reaches its readers.
    */
  def readFile(text: String, workbook: WorkbookId => Option[AllWorkbookInfo]): Try[SessionData] =
    Try(complete(JsonText.read[SessionData](text))).recoverWith { case failure =>
      GdpDeployedData.session(text, workbook)
        .fold[Try[SessionData]](Failure(failure))(deployed => Try(complete(deployed)))
    }

  private def complete(session: SessionData): SessionData = {
    require(session != null && session.userInfo != null && session.knownUsageData != null && session.workbookInfo != null &&
      session.userConfig != null && !session.knownUsageData.exists((key, history) => key == null || history == null),
      "The session file has missing parts")
    session
  }
}
