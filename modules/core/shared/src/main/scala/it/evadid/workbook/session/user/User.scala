package it.evadid.workbook.session.user


import it.evadid.workbook.interactions.gpt.chat.{ChatParticipant, SenderRole}
import upickle.default.*

import it.evadid.core.util.io.serializer.DefaultSerializer.given

import it.evadid.core.util.text.Hex

import java.security.SecureRandom
import java.time.{Duration, Instant}
import java.util.UUID

object User {

  val Anonymous: User = User("Anonymous", UserId("user-unknown"), "info@eva-did.it")

  val AndreGreubel = User(
    "André Greubel",
    UserId("user-andre"),
    "andre.greubel@hu-berlin.de"
  )

  val YanneckDimitrov = User(
    "Yanneck Dimitrov",
    UserId("user-yanneck"),
    "dimitrya@hu-berlin.de"
  )

  case class SingleAccessToken(token: String, expires: Instant) derives ReadWriter {
  }

  object SingleAccessToken {
    def generateSecureToken(): SingleAccessToken = {
      val secureRandom = SecureRandom()
      val bytes = new Array[Byte](20)
      secureRandom.nextBytes(bytes)
      val tokenStr = Hex.lower(bytes)
      val expiresAt = Instant.now().plus(Duration.ofMinutes(30))
      SingleAccessToken(tokenStr, expiresAt)
    }

    def apply(token: String): SingleAccessToken = SingleAccessToken(token, Instant.now())
  }

  /** An account as the backend database stores it: identity, settings and whether it proved access to its mail
    * address (`mailVerified`) and was confirmed as a teacher (`teacherVerified`, set by hand).
    */
  case class UserInDatabase(user: User, config: UserConfig, mailVerified: Boolean = false,
      teacherVerified: Boolean = false) derives ReadWriter

  def deriveNameFromMail(mail: String): Option[String] = {
    val parts = mail.split("@")
    if (parts.size < 2) None else {
      val subSplitted = parts.head.split("[._-]").filter(_.nonEmpty)
      if (subSplitted.size < 2) None
      else Some(subSplitted.map(_.toLowerCase.capitalize).mkString(" "))
    }
  }

  def deriveHuMail(name: String): Option[String] = {
    val cleaned = cleanUserName(name).toLowerCase
    if (cleaned.split(" ").length < 2) None else {
      Some(cleaned.replaceAll(" ", ".") + "@student.hu-berlin.de")
    }
  }

  def cleanUserName(name: String): String = {
    name.trim.replaceAll("\\s+", " ").split(" ").map(_.trim.toLowerCase.capitalize).mkString(" ")
  }

  def createNewUser(firstName: String, lastName: String, mail: String): User = {
    createNewUser(firstName + " " + lastName, mail)
  }

  /** Default name and mail of a local session started without a name. Whether an account is local is recorded
    * only in `UserConfig.isOnlineAccount`, never derived from these values.
    */
  def createAnonymous(): User = createNewUser("Anonymous", "anonymous@evadid.it")

  def createNewUser(name: String, mail: String): User = {
    val id = UserId(UUID.randomUUID().toString)
    val user: User = User(cleanUserName(name), id, mail)
    user
  }

  private val emailRegex = """^[a-zA-Z0-9\.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$""".r

  /** A mail address as accounts store and compare it: trimmed and in lower case. */
  def normalizedMail(mail: String): String = mail.trim.toLowerCase

  /** `mail` normalized ([[normalizedMail]]) if it is a mail address. */
  def validMail(mail: String): Option[String] = Option(mail).map(normalizedMail).filter(isEmail)

  def isEmail(mail: String): Boolean = mail match {
    case null => false
    case e if e.trim.isEmpty => false
    case e if emailRegex.findFirstMatchIn(e.trim).isDefined => true
    case _ => false
  }

}

case class User(name: String, id: UserId, mail: String) extends ChatParticipant derives ReadWriter {

  def initials: String = {
    val parts = name.trim.split("\\s+").filter(_.nonEmpty).toList
    val initials = parts.take(2).flatMap(_.headOption).mkString.toUpperCase
    if (initials.nonEmpty) initials else "?"
  }

  override def personId: String = id.text

  override def role: SenderRole = SenderRole.USER

  override def abbreviation: Option[String] = Some(initials)

  override def toString: String = {
    s"${name} (${mail}@${id}"
  }

}


