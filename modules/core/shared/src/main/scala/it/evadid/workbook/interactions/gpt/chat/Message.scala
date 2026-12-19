package it.evadid.workbook.interactions.gpt.chat


import java.time.Instant
import it.evadid.core.util.io.serializer.DefaultSerializer.given

import upickle.default.*
import upickle.implicits.serializeDefaults

case class Message(text: String, author: ChatParticipant,
    @serializeDefaults(true) timestamp: Instant = Instant.now()) derives ReadWriter


object Message {

}
