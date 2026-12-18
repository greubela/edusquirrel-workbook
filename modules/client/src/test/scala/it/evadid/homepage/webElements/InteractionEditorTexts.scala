package it.evadid.homepage.webElements

import com.raquo.laminar.api.L.{Signal, Val}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import scala.scalajs.js

/** The English `interactionEditor` language map as the site ships it, so that specs find and check the texts users
  * see instead of writing them out. */
object InteractionEditorTexts {

  /** The map's entries by their lower-case key. */
  lazy val english: Map[String, String] = entries(English)

  private val read = scala.collection.mutable.Map.empty[HumanLanguage, Map[String, String]]

  /** The entries of the map of `human` by their lower-case key. */
  private def entries(human: HumanLanguage): Map[String, String] = read.getOrElseUpdate(human,
    ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
        .readFileSync(s"resources/languageMaps/eva/interactionEditor/map-${human.localeCode}.json", "utf8").asInstanceOf[String]).obj
      .collect { case (key, ujson.Str(value)) if value.nonEmpty => key.toLowerCase -> value }.toMap)

  /** The English text of `id`; its full id where the map has none. */
  def apply(id: LanguageMapContentId): String = english.getOrElse(id.entryKey, id.fullId)

  /** Every entry's English text, as the client's `texts` signal gives them. */
  val texts: Signal[LanguageMapContentId => String] = Val(apply)

  /** Core's texts in English words, as the client resolves them ([[MessageText.in]]). */
  val messages: Signal[MessageText => String] = Val(messagesIn(English))

  /** Core's texts in the words of `human`, English where its map has no text, as the client resolves them. */
  def messagesIn(human: HumanLanguage): MessageText => String = _.in(textIn(human))

  /** The text of `id` in `human`, English where its map has none; its full id where neither has one. */
  def textIn(human: HumanLanguage)(id: LanguageMapContentId): String =
    entries(human).get(id.entryKey).orElse(english.get(id.entryKey)).getOrElse(id.fullId)
}
