package it.evadid.workbook.session

import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.workbook.session.user.User
import it.evadid.distribution.command.ExecutionCommandFactory

import upickle.default.*

object MailCommands {

  /** Why attachment `position` (from 1) of a mail cannot be sent. */
  enum AttachmentProblem(val position: Int) {
    /** A nameless file, e.g. one located by a `data:` URL: attachments are sent under their file name. */
    case NoFileName(override val position: Int) extends AttachmentProblem(position)
    /** A file name with control characters, which could inject headers. */
    case ControlCharacters(override val position: Int) extends AttachmentProblem(position)
    /** A declared media type that is not one (RFC 2045); it is never replaced by a guess. */
    case InvalidMediaType(override val position: Int) extends AttachmentProblem(position)

    def describe: String = this match {
      case NoFileName(at) => s"attachment $at has no file name"
      case ControlCharacters(at) => s"the file name of attachment $at contains control characters"
      case InvalidMediaType(at) => s"attachment $at declares an invalid media type"
    }
  }

  /** A mail request whose attachments cannot be sent, for `problem`. */
  final class InvalidMailRequest(val problem: AttachmentProblem) extends IllegalArgumentException(s"Invalid mail request: ${problem.describe}.")

  /** A mail; its attachments are checked when it is built or read ([[SendMailRequest.problemOf]]). */
  case class SendMailRequest(
      recipientMail: String,
      subject: String,
      content: String,
      attachments: List[LoadedFile]
  ) derives ReadWriter {
    SendMailRequest.problemOf(attachments).foreach(problem => throw InvalidMailRequest(problem))
  }

  object SendMailRequest {
    private val token = """[!#$%&'*+\-.^_`{|}~0-9A-Za-z]+"""
    private val quoted = "\"(?:[^\"\\\\\\r\\n]|\\\\[^\\r\\n])*\""
    private val mediaType = s"$token/$token(?:\\s*;\\s*$token=(?:$token|$quoted))*\\s*".r

    /** The first attachment of `attachments` that cannot be sent, and why; none when all can. */
    def problemOf(attachments: Seq[LoadedFile]): Option[AttachmentProblem] =
      attachments.zipWithIndex.view.flatMap { (file, index) =>
        val position = index + 1
        val name = file.description.filenameWithExtension
        if name.trim.isEmpty then Some(AttachmentProblem.NoFileName(position))
        else if name.exists(_.isControl) then Some(AttachmentProblem.ControlCharacters(position))
        else if file.description.mediaType.exists(declared => !mediaType.matches(declared)) then Some(AttachmentProblem.InvalidMediaType(position))
        else None
      }.headOption
  }

  case class SendMailResponse(associatedUser: Option[User], sent: Boolean) derives ReadWriter

  lazy val sendMailCommand: ExecutionCommandFactory[SendMailRequest, SendMailResponse] = ExecutionCommandFactory(
    "send-mail-request", requiresLogin = true
  )


}
