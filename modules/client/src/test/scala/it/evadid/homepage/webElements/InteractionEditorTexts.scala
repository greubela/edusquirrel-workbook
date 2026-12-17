package it.evadid.homepage.webElements

import it.evadid.core.datastructures.language.LanguageMapContentId
import scala.scalajs.js

/** The English `interactionEditor` language map as the site ships it, so that specs find and check the texts users
  * see instead of writing them out. */
object InteractionEditorTexts {

  /** The map's entries by their lower-case key. */
  lazy val english: Map[String, String] = ujson.read(js.Dynamic.global.selectDynamic("require")("fs")
      .readFileSync("resources/languageMaps/eva/interactionEditor/map-en.json", "utf8").asInstanceOf[String]).obj
    .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap

  /** The English text of `id`; its full id where the map has none. */
  def apply(id: LanguageMapContentId): String = english.getOrElse(id.entryKey, id.fullId)
}
