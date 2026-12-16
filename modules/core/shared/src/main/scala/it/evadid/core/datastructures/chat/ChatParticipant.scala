package it.evadid.core.datastructures.chat

import it.evadid.core.util.io.JsonText
import upickle.default.*
import it.evadid.core.datastructures.chat.ChatParticipant.BasicPerson
import it.evadid.workbook.interactions.programming.state.GdpDeployedData
import scala.util.Try

trait ChatParticipant {
  def name: String

  def personId: String

  def role: SenderRole

  def abbreviation: Option[String]

  def toBasic: BasicPerson = BasicPerson(name, personId, role, abbreviation)
}

object ChatParticipant {

  /** Writes a participant as its [[BasicPerson]]; reads that, or else a participant written by the version deployed for
    * the GdP course ([[it.evadid.workbook.interactions.programming.state.GdpDeployedData.chatParticipant]]).
    */
  given ReadWriter[ChatParticipant] = readwriter[ujson.Value].bimap[ChatParticipant](participant => writeJs(participant.toBasic),
    json => Try(JsonText.read[BasicPerson](json)).fold(failure =>
      GdpDeployedData.chatParticipant(json).getOrElse(throw failure), identity))

  case class BasicPerson(name: String, personId: String, role: SenderRole, abbreviation: Option[String]) extends ChatParticipant derives ReadWriter {
  }

  def apply(name: String, personId: String, role: SenderRole, abbreviation: Option[String] = None): ChatParticipant = BasicPerson(name, personId, role, abbreviation.flatMap(value => Option(value).map(_.strip()).filter(_.nonEmpty)))

}
