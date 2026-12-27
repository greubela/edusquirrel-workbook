package it.evadid.workbook.interactions.gpt.chat

import it.evadid.core.datastructures.language.AppLanguage.{German, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.scaffolding.Hint
import munit.FunSuite
import scala.scalajs.js
import upickle.default.*

class MessageTimestampSpec extends FunSuite {
  test("saved feedback retains message timestamps when writing and reading cross a clock tick") {
    val date = js.Dynamic.global.Date
    val originalNow = date.selectDynamic("now")
    val instant = 1792886400000.0
    try {
      date.updateDynamic("now")((() => instant): js.Function0[Double])
      val conversation = MessengerModel(List(Message("Hint", MessengerModel.pAgent)))
      val hint = Hint(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Hinweis")), FeedbackEntity.LlmEntity, Some(conversation))
      val saved = write(hint)
      date.updateDynamic("now")((() => instant + 1000): js.Function0[Double])
      assertEquals(read[Hint[MessengerModel]](saved), hint)
    } finally date.updateDynamic("now")(originalNow)
  }
}
