package it.evadid.server.account

import it.evadid.workbook.session.MailCommands.SendMailRequest
import it.evadid.workbook.session.user.User
import it.evadid.workbook.session.user.UserCommands.TeacherVerificationRequest

/** An account's request to be confirmed as a teacher, for the operator, who confirms it by setting
  * `user.teacherVerified` in the backend database; the account's address receives it in CC
  * ([[AccountCommands.requestTeacherVerification]]).
  */
object TeacherVerificationMail {
  def apply(recipient: String, account: User, request: TeacherVerificationRequest): SendMailRequest =
    SendMailRequest(recipient, s"EduSquirrel: Lehrkraft-Verifizierung / teacher verification (${account.mail})",
      s"""Name: ${account.name}
         |Mail: ${account.mail}
         |ID: ${account.id.text}
         |
         |${request.description}
         |""".stripMargin, request.attachments)
}
