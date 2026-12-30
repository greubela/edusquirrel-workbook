package it.evadid.workbook.session.share

import it.evadid.core.util.io.serializer.DefaultSerializer.instantReadWriter
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.workbook.sync.model.HistoryInformation
import upickle.default.*

import java.time.Instant

/** A learner's permission for a confirmed teacher to read the answers of one workbook, granted at `since`; the backend
  * stores it (`workbookShare`) and reads the learner's answers for the teacher only while it exists.
  */
final case class WorkbookShare(workbookId: WorkbookId, student: User, teacher: User, since: Instant) derives ReadWriter

/** The backend commands of [[WorkbookShare]]s (docs/architecture/workbook-shares.md). Every one needs an account: a
  * learner grants, lists and revokes their own shares, a teacher reads the answers shared with them.
  */
object WorkbookShareCommands {

  /** Shares `workbookId` with the account whose mail address or user ID is `teacher`. */
  final case class ShareRequest(workbookId: WorkbookId, teacher: String) derives ReadWriter

  /** What became of a [[ShareRequest]]: the stored share (also when it existed already), or why there is none. */
  enum ShareOutcome derives ReadWriter {
    case Shared(share: WorkbookShare)
    /** No account has that mail address or user ID. */
    case UnknownAccount
    /** The account is not confirmed as a teacher. */
    case NotATeacher
    /** The account is the learner's own. */
    case OwnAccount
  }

  /** The shares the signed-in learner granted, of every workbook. */
  final case class ListRequest() derives ReadWriter

  /** Withdraws the signed-in learner's share of `workbookId` with `teacher`; answers whether one was removed. */
  final case class RevokeRequest(workbookId: WorkbookId, teacher: UserId) derives ReadWriter

  /** The latest answers of every learner who shared `workbookId` with the signed-in teacher, for the interactions
    * `keys`.
    */
  final case class ClassRequest(workbookId: WorkbookId, keys: Set[String]) derives ReadWriter

  /** The shares of the workbook with the teacher, ordered by learner name, and their latest answers with feedback
    * ([[it.evadid.workbook.sync.remote.HistoryQuery.Latest]]) as stored in the backend's relational layout.
    */
  final case class ClassAnswers(shares: Seq[WorkbookShare], latest: HistoryInformation) derives ReadWriter

  private val noLog: ujson.Value => ujson.Value = _ => ujson.Obj("redacted" -> true)

  lazy val shareCommand: ExecutionCommandFactory[ShareRequest, ShareOutcome] = ExecutionCommandFactory(
    "share-workbook-request", privacyFilter = Some(noLog), requiresLogin = true)

  lazy val listCommand: ExecutionCommandFactory[ListRequest, Seq[WorkbookShare]] = ExecutionCommandFactory(
    "list-workbook-shares-request", requiresLogin = true)

  lazy val revokeCommand: ExecutionCommandFactory[RevokeRequest, Boolean] = ExecutionCommandFactory(
    "revoke-workbook-share-request", requiresLogin = true)

  lazy val classCommand: ExecutionCommandFactory[ClassRequest, ClassAnswers] = ExecutionCommandFactory(
    "class-answers-request", requiresLogin = true)

  lazy val all: Seq[ExecutionCommandFactory[?, ?]] = Seq(shareCommand, listCommand, revokeCommand, classCommand)
}
