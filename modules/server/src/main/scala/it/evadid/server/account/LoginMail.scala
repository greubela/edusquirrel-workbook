package it.evadid.server.account

import it.evadid.workbook.session.user.User.SingleAccessToken
import it.evadid.workbook.session.MailCommands.SendMailRequest
import it.evadid.core.util.time.InfoUtil

/** The bilingual mail carrying a login code; the code appears only in the body, never in the subject. */
object LoginMail {
  def apply(recipient: String, token: SingleAccessToken): SendMailRequest = {
    val expires = InfoUtil.datetimeFormattedInFull(token.expires)
    SendMailRequest(recipient, "EduSquirrel: Ihr Login-Code / your login code",
      s"""Guten Tag,
         |
         |Ihr Login-Code lautet:
         |
         |${token.token}
         |
         |Der Code ist gültig bis $expires. Bitte geben Sie ihn nicht weiter!
         |
         |Your login code is shown above. It is valid until $expires; please do not share it.
         |""".stripMargin, Nil)
  }
}
