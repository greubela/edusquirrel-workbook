package it.evadid.workbook.abstractions.scaffolding

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import upickle.default.*

case class AdditionalInfoLlmScaffolding(
    completeHistory: MessengerModel
) derives ReadWriter {

}
