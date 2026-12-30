package it.evadid.server.account

import it.evadid.workbook.session.MailCommands.SendMailRequest

/** The bilingual notice of an account's changed mail address, sent to the previous address; the new one and, for a
  * confirmed teacher, the operator receive it in CC ([[AccountCommands.handleUpdateAccountCommand]]).
  */
object MailChangeMail {
  def apply(previousMail: String, newMail: String, operator: String): SendMailRequest =
    SendMailRequest(previousMail, "EduSquirrel: Mailadresse geändert / mail address changed",
      s"""Guten Tag,
         |
         |die Mailadresse Ihres EduSquirrel-Kontos wurde von $previousMail zu $newMail geändert. Die neue Adresse ist noch
         |nicht bestätigt; Sie bestätigen sie, indem Sie sich einmal mit einem an sie gesendeten Code anmelden.
         |Falls Sie die Änderung nicht selbst vorgenommen haben, schreiben Sie bitte an $operator.
         |
         |The mail address of your EduSquirrel account was changed from $previousMail to $newMail. The new address is
         |not yet confirmed; you confirm it by logging in once with a code sent to it. If you did not make this change,
         |please write to $operator.
         |""".stripMargin, Nil)
}
