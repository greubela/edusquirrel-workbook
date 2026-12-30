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
import it.evadid.workbook.elements.display.UnreadableElement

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
    * version deployed for the GdP course wrote it), continued in the current definition of its workbook (`workbook`,
    * by its id; [[it.evadid.workbook.interactions.programming.GdpDeployedData.session]]). A saved definition with
    * unreadable elements, such as an element type the registry does not know, continues in the current one too, where
    * there is one ([[continued]]).
    * upickle reads a JSON `null` as a null reference: a file with one where a part is expected is not readable, so that
    * no null reaches its readers.
    */
  def readFile(text: String, workbook: WorkbookId => Option[AllWorkbookInfo]): Try[SessionData] =
    Try(complete(JsonText.read[SessionData](text))).map(continued(_, workbook)).recoverWith { case failure =>
      GdpDeployedData.session(text, workbook)
        .fold[Try[SessionData]](Failure(failure))(deployed => Try(complete(deployed)))
    }

  /** `session` in the current definition of its workbook (`workbook`) where its saved copy has unreadable elements
    * ([[UnreadableElement]]), at the same open section; as saved where it has none or there is no current definition.
    */
  private def continued(session: SessionData, workbook: WorkbookId => Option[AllWorkbookInfo]): SessionData = {
    val saved = session.workbookInfo
    if UnreadableElement.in(saved.loadedWorkbook).isEmpty then session
    else workbook(saved.loadedWorkbook.workbookId).fold(session)(current => session.copy(workbookInfo = current.copy(
      config = WorkbookConfig(saved.config.activeSection.flatMap(section => current.loadedWorkbook.sections.find(_.elementId == section.elementId))),
      estimatedDurations = saved.estimatedDurations)))
  }

  private def complete(session: SessionData): SessionData = {
    require(session != null && session.userInfo != null && session.knownUsageData != null && session.workbookInfo != null &&
      session.userConfig != null && !session.knownUsageData.exists((key, history) => key == null || history == null),
      "The session file has missing parts")
    session
  }
}
