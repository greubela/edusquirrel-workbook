package it.evadid.homepage.webElements

import com.raquo.laminar.api.L.{Signal, Val}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, MessageText}
import scala.scalajs.js

/** The English `interactionEditor` language map as the site ships it, so that specs find and check the texts users
  * see instead of writing them out. */
object InteractionEditorTexts {

  /** The map's texts by their lower-case key. */
  lazy val english: Map[String, String] = contents(English).view.mapValues(_.asString).toMap

  private val read = scala.collection.mutable.Map.empty[HumanLanguage, Map[String, LanguageMapContent.Text]]

  /** The texts of the map of `human` by their lower-case key. */
  private def contents(human: HumanLanguage): Map[String, LanguageMapContent.Text] = read.getOrElseUpdate(human,
    ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
        .readFileSync(s"resources/languageMaps/eva/interactionEditor/map-${human.localeCode}.json", "utf8").asInstanceOf[String]).obj
      .toMap.flatMap((key, value) => LanguageMapContent.readAuthored(value).map(_.content).collect {
        case text: LanguageMapContent.Text if text.text.nonEmpty => key.toLowerCase -> text
      }))

  /** The English text of `id`; its full id where the map has none. */
  def apply(id: LanguageMapContentId): String = english.getOrElse(id.entryKey, id.fullId)

  /** Core's texts in English words, as the client resolves them ([[MessageText.in]]). */
  val messages: Signal[MessageText => String] = Val(messagesIn(English))

  /** Core's texts in the words of `human`, English where its map has no text, as the client resolves them. */
  def messagesIn(human: HumanLanguage): MessageText => String = _.in(textIn(human))

  /** The content of `id` in `human`, English where its map has none; its full id where neither has one. */
  def textIn(human: HumanLanguage)(id: LanguageMapContentId): LanguageMapContent =
    contents(human).get(id.entryKey).orElse(contents(English).get(id.entryKey)).getOrElse(LanguageMapContent.plain(id.fullId))
}
