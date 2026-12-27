package it.evadid.workbook.interactions.gpt.chat

import it.evadid.core.util.io.JsonText
import upickle.default.*
import it.evadid.workbook.interactions.gpt.chat.ChatParticipant.BasicPerson

trait ChatParticipant {
  def name: String

  def personId: String

  def role: SenderRole

  def abbreviation: Option[String]

  def toBasic: BasicPerson = BasicPerson(name, personId, role, abbreviation)
}

object ChatParticipant {

  /** Writes and reads a participant as its [[BasicPerson]]. */
  given ReadWriter[ChatParticipant] = readwriter[ujson.Value].bimap[ChatParticipant](participant => writeJs(participant.toBasic),
    json => JsonText.read[BasicPerson](json))

  case class BasicPerson(name: String, personId: String, role: SenderRole, abbreviation: Option[String]) extends ChatParticipant derives ReadWriter {
  }

  def apply(name: String, personId: String, role: SenderRole, abbreviation: Option[String] = None): ChatParticipant = BasicPerson(name, personId, role, abbreviation.flatMap(value => Option(value).map(_.strip()).filter(_.nonEmpty)))

}
